'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { WebSocketServer, WebSocket } = require('ws');

// ---------------------------------------------------------------------------
// Configuration (environment variables take precedence)
// ---------------------------------------------------------------------------
const PORT = parseInt(process.env.PORT || '8080', 10);
const HOST = '0.0.0.0';

// Fixed master/admin code (cannot be modified via the API/app)
const ADMIN_CODE = String(process.env.ADMIN_CODE || '090174').trim();
const DEFAULT_USER_CODE = String(process.env.USER_CODE || '88858885').trim();

// Confine persisted config file strictly inside the server directory
const BASE_DIR = path.resolve(__dirname);
const RAW_DATA_FILE = process.env.DATA_FILE || './data/config.json';
const DATA_FILE = path.resolve(BASE_DIR, RAW_DATA_FILE);
if (!DATA_FILE.startsWith(BASE_DIR + path.sep)) {
  throw new Error('DATA_FILE must stay inside the server directory.');
}

// Limits & timings
const MAX_PAYLOAD_BYTES = 8192; // Comfortable for 20-120ms PCM16 16kHz frames
const MAX_AUDIO_CHUNK_BYTES = 4096; // Prevent oversized audio frames
const MAX_USER_BUFFERED_BYTES = 32768; // Drop stale audio frames for slow clients (low latency)
const AUTH_TIMEOUT_MS = 5000;
const HEARTBEAT_INTERVAL_MS = 20000;
const MAX_FAILED_ATTEMPTS = 6;
const FAILED_WINDOW_MS = 60_000;
const CODE_REGEX = /^\d{4,12}$/;

// ---------------------------------------------------------------------------
// Helpers: constant-time code comparison & atomic config persistence
// ---------------------------------------------------------------------------
function hashValue(value) {
  return crypto.createHash('sha256').update(String(value), 'utf8').digest();
}

function safeCodeEquals(a, b) {
  const bufA = hashValue(a);
  const bufB = hashValue(b);
  return crypto.timingSafeEqual(bufA, bufB);
}

function ensureParentDir(filePath) {
  const dir = path.dirname(filePath);
  if (!fs.existsSync(dir)) {
    fs.mkdirSync(dir, { recursive: true });
  }
}

function loadUserCode() {
  try {
    if (fs.existsSync(DATA_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'));
      if (parsed && typeof parsed.userCode === 'string' && CODE_REGEX.test(parsed.userCode)) {
        console.log('[config] Loaded persisted user code from disk.');
        return parsed.userCode;
      }
    }
  } catch (err) {
    console.warn('[config] Failed to read config file, falling back to default:', err.message);
  }
  return DEFAULT_USER_CODE;
}

function persistUserCode(newCode) {
  ensureParentDir(DATA_FILE);
  const tmpFile = `${DATA_FILE}.tmp`;
  const payload = JSON.stringify(
    {
      userCode: newCode,
      updatedAt: new Date().toISOString(),
    },
    null,
    2
  );
  fs.writeFileSync(tmpFile, payload, { encoding: 'utf8', mode: 0o600 });
  fs.renameSync(tmpFile, DATA_FILE);
}

let currentUserCode = loadUserCode();

// Ensure initial config file exists if writable (no error if FS is read-only)
try {
  if (!fs.existsSync(DATA_FILE)) {
    persistUserCode(currentUserCode);
  }
} catch (err) {
  console.warn('[config] Could not initialize config file (in-memory only):', err.message);
}

// ---------------------------------------------------------------------------
// Simple per-IP failed authentication rate limiter
// ---------------------------------------------------------------------------
const failedAttempts = new Map();

function getClientIp(req) {
  const forwarded = req.headers['x-forwarded-for'];
  if (typeof forwarded === 'string' && forwarded.length > 0) {
    return forwarded.split(',')[0].trim();
  }
  return req.socket.remoteAddress || 'unknown';
}

function isRateLimited(ip) {
  const entry = failedAttempts.get(ip);
  if (!entry) return false;
  if (Date.now() - entry.firstTs > FAILED_WINDOW_MS) {
    failedAttempts.delete(ip);
    return false;
  }
  return entry.count >= MAX_FAILED_ATTEMPTS;
}

function recordFailedAttempt(ip) {
  const now = Date.now();
  const entry = failedAttempts.get(ip);
  if (!entry || now - entry.firstTs > FAILED_WINDOW_MS) {
    failedAttempts.set(ip, { count: 1, firstTs: now });
  } else {
    entry.count += 1;
  }
}

function clearFailedAttempts(ip) {
  failedAttempts.delete(ip);
}

// Periodically prune expired rate-limit entries
const pruneTimer = setInterval(() => {
  const now = Date.now();
  for (const [ip, entry] of failedAttempts.entries()) {
    if (now - entry.firstTs > FAILED_WINDOW_MS) {
      failedAttempts.delete(ip);
    }
  }
}, FAILED_WINDOW_MS);
pruneTimer.unref();

// ---------------------------------------------------------------------------
// Room State
// ---------------------------------------------------------------------------
let nextClientId = 1;
const userClients = new Set();
const allClients = new Set();

function allocateClientId() {
  const id = nextClientId;
  nextClientId = nextClientId >= 0xfffffffe ? 1 : nextClientId + 1;
  return id;
}

function sendJson(ws, obj) {
  if (ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(obj), { binary: false });
  }
}

function broadcastRoomState() {
  const msg = JSON.stringify({
    type: 'room_state',
    onlineCount: userClients.size,
  });
  for (const client of allClients) {
    if (client.readyState === WebSocket.OPEN && client.authenticated) {
      client.send(msg, { binary: false });
    }
  }
}

function broadcastTxStop(senderId) {
  const msg = JSON.stringify({
    type: 'tx_stop',
    senderId,
  });
  for (const client of userClients) {
    if (client.clientId !== senderId && client.readyState === WebSocket.OPEN) {
      client.send(msg, { binary: false });
    }
  }
}

function broadcastAudioFrame(sender, pcmBuffer) {
  if (
    pcmBuffer.length === 0 ||
    pcmBuffer.length > MAX_AUDIO_CHUNK_BYTES ||
    pcmBuffer.length % 2 !== 0
  ) {
    return;
  }

  // Wire format: [4-byte uint32BE senderId][PCM16 LE mono samples]
  const packet = Buffer.allocUnsafe(4 + pcmBuffer.length);
  packet.writeUInt32BE(sender.clientId, 0);
  pcmBuffer.copy(packet, 4);

  for (const client of userClients) {
    if (client === sender) continue;
    if (client.readyState !== WebSocket.OPEN) continue;
    // Drop stale frames for lagging recipients to keep latency < 300ms
    if (client.bufferedAmount > MAX_USER_BUFFERED_BYTES) continue;
    client.send(packet, { binary: true });
  }
}

// ---------------------------------------------------------------------------
// HTTP Server (Health check for Render.com / Railway)
// ---------------------------------------------------------------------------
const server = http.createServer((req, res) => {
  const reqUrl = (req.url || '/').split('?')[0];
  if (reqUrl === '/' || reqUrl === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(
      JSON.stringify({
        status: 'ok',
        service: 'tactical-ptt-server',
        onlineUsers: userClients.size,
      })
    );
    return;
  }
  res.writeHead(404, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify({ error: 'Not found' }));
});

// ---------------------------------------------------------------------------
// WebSocket Server (perMessageDeflate disabled for lowest audio latency)
// ---------------------------------------------------------------------------
const wss = new WebSocketServer({
  server,
  maxPayload: MAX_PAYLOAD_BYTES,
  perMessageDeflate: false,
});

wss.on('connection', (ws, req) => {
  const ip = getClientIp(req);
  ws.isAlive = true;
  ws.authenticated = false;
  ws.role = null;
  ws.clientId = 0;

  if (isRateLimited(ip)) {
    sendJson(ws, {
      type: 'auth_error',
      message: 'تعداد تلاش‌های ناموفق زیاد است. یک دقیقه صبر کنید.',
    });
    ws.close(4029, 'Too many attempts');
    return;
  }

  // Require authentication immediately after connecting
  const authTimer = setTimeout(() => {
    if (!ws.authenticated) {
      sendJson(ws, { type: 'auth_error', message: 'زمان احراز هویت به پایان رسید' });
      ws.close(4001, 'Auth timeout');
    }
  }, AUTH_TIMEOUT_MS);

  ws.on('pong', () => {
    ws.isAlive = true;
  });

  ws.on('message', (data, isBinary) => {
    if (isBinary) {
      if (!ws.authenticated || ws.role !== 'user') {
        return;
      }
      const pcm = Buffer.isBuffer(data) ? data : Buffer.from(data);
      broadcastAudioFrame(ws, pcm);
      return;
    }

    let msg;
    try {
      const text = Buffer.isBuffer(data) ? data.toString('utf8') : String(data);
      msg = JSON.parse(text);
    } catch {
      return;
    }

    if (!msg || typeof msg !== 'object' || typeof msg.type !== 'string') {
      return;
    }

    // Handle authentication message
    if (!ws.authenticated) {
      if (msg.type !== 'auth' || typeof msg.code !== 'string') {
        sendJson(ws, { type: 'auth_error', message: 'کد نامعتبر' });
        ws.close(4003, 'Invalid auth message');
        return;
      }

      const code = msg.code.trim();
      clearTimeout(authTimer);

      if (code.length > 0 && safeCodeEquals(code, ADMIN_CODE)) {
        clearFailedAttempts(ip);
        ws.authenticated = true;
        ws.role = 'admin';
        ws.clientId = allocateClientId();
        allClients.add(ws);
        sendJson(ws, {
          type: 'auth_ok',
          role: 'admin',
          clientId: ws.clientId,
          onlineCount: userClients.size,
        });
        console.log(`[auth] Admin connected (id=${ws.clientId})`);
        return;
      }

      if (code.length > 0 && safeCodeEquals(code, currentUserCode)) {
        clearFailedAttempts(ip);
        ws.authenticated = true;
        ws.role = 'user';
        ws.clientId = allocateClientId();
        allClients.add(ws);
        userClients.add(ws);
        sendJson(ws, {
          type: 'auth_ok',
          role: 'user',
          clientId: ws.clientId,
          onlineCount: userClients.size,
        });
        broadcastRoomState();
        console.log(`[auth] User connected (id=${ws.clientId}, online=${userClients.size})`);
        return;
      }

      recordFailedAttempt(ip);
      sendJson(ws, { type: 'auth_error', message: 'کد نامعتبر' });
      ws.close(4003, 'Invalid code');
      return;
    }

    // Authenticated control messages
    if (msg.type === 'ping') {
      sendJson(ws, { type: 'pong', ts: Date.now() });
      return;
    }

    if (msg.type === 'tx_stop' && ws.role === 'user') {
      broadcastTxStop(ws.clientId);
      return;
    }

    if (msg.type === 'update_user_code') {
      if (ws.role !== 'admin') {
        sendJson(ws, {
          type: 'update_user_code_result',
          ok: false,
          message: 'دسترسی غیرمجاز',
        });
        return;
      }

      const newCode = typeof msg.newCode === 'string' ? msg.newCode.trim() : '';
      if (!CODE_REGEX.test(newCode)) {
        sendJson(ws, {
          type: 'update_user_code_result',
          ok: false,
          message: 'کد باید بین ۴ تا ۱۲ رقم عددی باشد',
        });
        return;
      }

      if (safeCodeEquals(newCode, ADMIN_CODE)) {
        sendJson(ws, {
          type: 'update_user_code_result',
          ok: false,
          message: 'کد عادی نمی‌تواند با کد مادر یکسان باشد',
        });
        return;
      }

      currentUserCode = newCode;
      try {
        persistUserCode(newCode);
      } catch (err) {
        console.warn('[config] Failed to persist updated user code:', err.message);
      }

      sendJson(ws, {
        type: 'update_user_code_result',
        ok: true,
        message: 'کد عادی با موفقیت ذخیره شد',
      });
      console.log(`[admin] User passcode updated by admin (id=${ws.clientId})`);
    }
  });

  ws.on('close', () => {
    clearTimeout(authTimer);
    if (ws.authenticated) {
      allClients.delete(ws);
      if (ws.role === 'user') {
        userClients.delete(ws);
        broadcastTxStop(ws.clientId);
        broadcastRoomState();
        console.log(`[room] User disconnected (id=${ws.clientId}, online=${userClients.size})`);
      } else {
        console.log(`[auth] Admin disconnected (id=${ws.clientId})`);
      }
    }
  });

  ws.on('error', (err) => {
    console.warn(`[ws] Client error (id=${ws.clientId}):`, err.message);
  });
});

// Keep connections healthy and prune dead sockets
const heartbeatTimer = setInterval(() => {
  for (const ws of wss.clients) {
    if (!ws.isAlive) {
      ws.terminate();
      continue;
    }
    ws.isAlive = false;
    ws.ping();
  }
}, HEARTBEAT_INTERVAL_MS);

wss.on('close', () => {
  clearInterval(heartbeatTimer);
});

server.listen(PORT, HOST, () => {
  console.log(`Tactical PTT WebSocket server listening on ${HOST}:${PORT}`);
  console.log(`Health endpoint: http://localhost:${PORT}/health`);
});
