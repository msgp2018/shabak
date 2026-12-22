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
const MAX_PAYLOAD_BYTES = 16384; // Comfortable for 20-120ms PCM16 16kHz frames
const MAX_AUDIO_CHUNK_BYTES = 8192;
const MAX_USER_BUFFERED_BYTES = 49152; // Drop stale audio frames on slow links (low latency)
const AUTH_TIMEOUT_MS = 8000;
const HEARTBEAT_INTERVAL_MS = 8000; // Fast dead-connection cleanup for accurate online count
const TX_TIMEOUT_MS = 600; // Clear active speaker state if a client stalls mid-burst
const MAX_FAILED_ATTEMPTS = 8;
const FAILED_WINDOW_MS = 60_000;
const CODE_REGEX = /^\d{4,12}$/;

// Close codes
const CLOSE_AUTH_TIMEOUT = 4001;
const CLOSE_INVALID_CODE = 4003;
const CLOSE_CODE_CHANGED = 4004;
const CLOSE_REPLACED_SESSION = 4005;
const CLOSE_RATE_LIMITED = 4029;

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

try {
  if (!fs.existsSync(DATA_FILE)) {
    persistUserCode(currentUserCode);
  }
} catch (err) {
  console.warn('[config] Could not initialize config file (in-memory only):', err.message);
}

// ---------------------------------------------------------------------------
// Per-IP failed authentication rate limiter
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
// Room State (deduplicated by deviceId for 100% accurate online count)
// ---------------------------------------------------------------------------
let nextClientId = 1;
const userClients = new Set(); // Only authenticated live 'user' sockets
const userByDevice = new Map(); // deviceId -> ws
const allClients = new Set(); // Users + Admins
const activeSpeakers = new Map(); // clientId -> lastAudioTimestampMs

function allocateClientId() {
  const id = nextClientId;
  nextClientId = nextClientId >= 0xfffffffe ? 1 : nextClientId + 1;
  return id;
}

function pruneClosedClients() {
  for (const ws of Array.from(userClients)) {
    if (ws.readyState !== WebSocket.OPEN) {
      userClients.delete(ws);
      activeSpeakers.delete(ws.clientId);
      if (ws.deviceId && userByDevice.get(ws.deviceId) === ws) {
        userByDevice.delete(ws.deviceId);
      }
    }
  }
  for (const ws of Array.from(allClients)) {
    if (ws.readyState !== WebSocket.OPEN) {
      allClients.delete(ws);
    }
  }
}

function sendJson(ws, obj) {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(obj), { binary: false });
  }
}

function broadcastRoomState() {
  pruneClosedClients();
  const now = Date.now();
  for (const [id, ts] of activeSpeakers.entries()) {
    if (now - ts > TX_TIMEOUT_MS) {
      activeSpeakers.delete(id);
    }
  }

  const msg = JSON.stringify({
    type: 'room_state',
    onlineCount: userClients.size,
    talkingCount: activeSpeakers.size,
  });

  for (const client of allClients) {
    if (client.readyState === WebSocket.OPEN && client.authenticated) {
      client.send(msg, { binary: false });
    }
  }
}

function broadcastTxEvent(type, senderId) {
  const msg = JSON.stringify({ type, senderId });
  for (const client of userClients) {
    if (client.clientId !== senderId && client.readyState === WebSocket.OPEN) {
      client.send(msg, { binary: false });
    }
  }
}

function removeAuthenticatedClient(ws) {
  if (!ws.authenticated) return;
  ws.authenticated = false;
  allClients.delete(ws);

  if (ws.role === 'user') {
    userClients.delete(ws);
    if (ws.deviceId && userByDevice.get(ws.deviceId) === ws) {
      userByDevice.delete(ws.deviceId);
    }
    if (activeSpeakers.delete(ws.clientId)) {
      broadcastTxEvent('tx_stop', ws.clientId);
    }
    broadcastRoomState();
    console.log(`[room] User disconnected (id=${ws.clientId}, online=${userClients.size})`);
  } else {
    console.log(`[auth] Admin disconnected (id=${ws.clientId})`);
  }
}

function kickAllUsersForCodeChange() {
  const targets = Array.from(userClients);
  const kickPayload = JSON.stringify({
    type: 'force_logout',
    reason: 'code_changed',
    message: 'کد ورود تغییر کرد. لطفاً کد جدید را وارد کنید.',
  });

  for (const client of targets) {
    client.authenticated = false;
    userClients.delete(client);
    allClients.delete(client);
    activeSpeakers.delete(client.clientId);
    if (client.deviceId && userByDevice.get(client.deviceId) === client) {
      userByDevice.delete(client.deviceId);
    }
    try {
      if (client.readyState === WebSocket.OPEN) {
        client.send(kickPayload, { binary: false });
      }
      client.close(CLOSE_CODE_CHANGED, 'Passcode changed');
    } catch {
      try {
        client.terminate();
      } catch {
        // ignore
      }
    }
  }

  broadcastRoomState();
  return targets.length;
}

function broadcastAudioFrame(sender, pcmBuffer) {
  if (
    pcmBuffer.length === 0 ||
    pcmBuffer.length > MAX_AUDIO_CHUNK_BYTES ||
    pcmBuffer.length % 2 !== 0
  ) {
    return;
  }

  const now = Date.now();
  const isNewBurst = !activeSpeakers.has(sender.clientId);
  activeSpeakers.set(sender.clientId, now);

  if (isNewBurst) {
    broadcastTxEvent('tx_start', sender.clientId);
    broadcastRoomState();
  }

  // Wire format: [4-byte uint32BE senderId][PCM16 LE mono samples]
  const packet = Buffer.allocUnsafe(4 + pcmBuffer.length);
  packet.writeUInt32BE(sender.clientId, 0);
  pcmBuffer.copy(packet, 4);

  for (const client of userClients) {
    if (client === sender) continue;
    if (client.readyState !== WebSocket.OPEN) continue;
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
    pruneClosedClients();
    res.writeHead(200, {
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
    });
    res.end(
      JSON.stringify({
        status: 'ok',
        service: 'tactical-ptt-server',
        onlineUsers: userClients.size,
        activeSpeakers: activeSpeakers.size,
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
  ws.deviceId = null;

  if (isRateLimited(ip)) {
    sendJson(ws, {
      type: 'auth_error',
      message: 'تعداد تلاش‌های ناموفق زیاد است. یک دقیقه صبر کنید.',
    });
    ws.close(CLOSE_RATE_LIMITED, 'Too many attempts');
    return;
  }

  const authTimer = setTimeout(() => {
    if (!ws.authenticated) {
      sendJson(ws, { type: 'auth_error', message: 'زمان احراز هویت به پایان رسید' });
      ws.close(CLOSE_AUTH_TIMEOUT, 'Auth timeout');
    }
  }, AUTH_TIMEOUT_MS);

  ws.on('pong', () => {
    ws.isAlive = true;
  });

  ws.on('message', (data, isBinary) => {
    ws.isAlive = true;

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

    // Handle authentication
    if (!ws.authenticated) {
      if (msg.type !== 'auth' || typeof msg.code !== 'string') {
        sendJson(ws, { type: 'auth_error', message: 'کد نامعتبر' });
        ws.close(CLOSE_INVALID_CODE, 'Invalid auth message');
        return;
      }

      const code = msg.code.trim();
      const rawDeviceId = typeof msg.deviceId === 'string' ? msg.deviceId.trim() : '';
      const deviceId = /^[a-zA-Z0-9_-]{8,64}$/.test(rawDeviceId) ? rawDeviceId : null;
      clearTimeout(authTimer);

      if (code.length > 0 && safeCodeEquals(code, ADMIN_CODE)) {
        clearFailedAttempts(ip);
        ws.authenticated = true;
        ws.role = 'admin';
        ws.clientId = allocateClientId();
        ws.deviceId = deviceId;
        allClients.add(ws);
        pruneClosedClients();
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

        // Replace stale connection from the exact same device so online count stays 100% accurate
        if (deviceId && userByDevice.has(deviceId)) {
          const oldWs = userByDevice.get(deviceId);
          userByDevice.delete(deviceId);
          if (oldWs && oldWs !== ws) {
            oldWs.authenticated = false;
            userClients.delete(oldWs);
            allClients.delete(oldWs);
            activeSpeakers.delete(oldWs.clientId);
            try {
              oldWs.close(CLOSE_REPLACED_SESSION, 'Replaced by new session');
            } catch {
              try {
                oldWs.terminate();
              } catch {
                // ignore
              }
            }
          }
        }

        ws.authenticated = true;
        ws.role = 'user';
        ws.clientId = allocateClientId();
        ws.deviceId = deviceId;
        allClients.add(ws);
        userClients.add(ws);
        if (deviceId) {
          userByDevice.set(deviceId, ws);
        }
        pruneClosedClients();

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
      ws.close(CLOSE_INVALID_CODE, 'Invalid code');
      return;
    }

    // Authenticated control messages
    if (msg.type === 'ping') {
      sendJson(ws, { type: 'pong', ts: Date.now() });
      return;
    }

    if (msg.type === 'logout') {
      removeAuthenticatedClient(ws);
      ws.close(1000, 'Logout');
      return;
    }

    if (msg.type === 'tx_start' && ws.role === 'user') {
      activeSpeakers.set(ws.clientId, Date.now());
      broadcastTxEvent('tx_start', ws.clientId);
      broadcastRoomState();
      return;
    }

    if (msg.type === 'tx_stop' && ws.role === 'user') {
      activeSpeakers.delete(ws.clientId);
      broadcastTxEvent('tx_stop', ws.clientId);
      broadcastRoomState();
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

      const kickedCount = kickAllUsersForCodeChange();

      sendJson(ws, {
        type: 'update_user_code_result',
        ok: true,
        kickedCount,
        message:
          kickedCount > 0
            ? `کد جدید ذخیره شد و ${kickedCount} کاربر قبلی خارج شدند`
            : 'کد عادی جدید با موفقیت ذخیره شد',
      });
      console.log(`[admin] User passcode updated (kicked=${kickedCount})`);
    }
  });

  ws.on('close', () => {
    clearTimeout(authTimer);
    removeAuthenticatedClient(ws);
  });

  ws.on('error', (err) => {
    console.warn(`[ws] Client error (id=${ws.clientId}):`, err.message);
    clearTimeout(authTimer);
    removeAuthenticatedClient(ws);
  });
});

// Fast heartbeat & stale speaker cleanup
const heartbeatTimer = setInterval(() => {
  const now = Date.now();
  let stateChanged = false;

  for (const ws of Array.from(wss.clients)) {
    if (!ws.isAlive) {
      removeAuthenticatedClient(ws);
      try {
        ws.terminate();
      } catch {
        // ignore
      }
      stateChanged = true;
      continue;
    }
    ws.isAlive = false;
    try {
      ws.ping();
    } catch {
      removeAuthenticatedClient(ws);
      stateChanged = true;
    }
  }

  for (const [id, ts] of activeSpeakers.entries()) {
    if (now - ts > TX_TIMEOUT_MS) {
      activeSpeakers.delete(id);
      broadcastTxEvent('tx_stop', id);
      stateChanged = true;
    }
  }

  if (stateChanged) {
    broadcastRoomState();
  }
}, HEARTBEAT_INTERVAL_MS);

wss.on('close', () => {
  clearInterval(heartbeatTimer);
});

server.listen(PORT, HOST, () => {
  console.log(`Tactical PTT WebSocket server listening on ${HOST}:${PORT}`);
  console.log(`Health endpoint: http://localhost:${PORT}/health`);
});
