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

const FACTORY_ADMIN_CODE = '090174';
const FACTORY_USER_CODE = '88858885';
const ENV_ADMIN_CODE = process.env.ADMIN_CODE ? String(process.env.ADMIN_CODE).trim() : '';
const ENV_USER_CODE = process.env.USER_CODE ? String(process.env.USER_CODE).trim() : '';
const DEFAULT_ADMIN_CODE = ENV_ADMIN_CODE || FACTORY_ADMIN_CODE;
const DEFAULT_USER_CODE = ENV_USER_CODE || FACTORY_USER_CODE;

// Optional permanent cloud persistence backends (zero extra npm packages; uses Node 18 fetch)
const UPSTASH_URL = String(process.env.UPSTASH_REDIS_REST_URL || '').trim().replace(/\/+$/, '');
const UPSTASH_TOKEN = String(process.env.UPSTASH_REDIS_REST_TOKEN || '').trim();
const UPSTASH_CONFIG_KEY = 'daftarche:ptt:config';

const RENDER_API_KEY = String(process.env.RENDER_API_KEY || '').trim();
const RENDER_SERVICE_ID = String(process.env.RENDER_SERVICE_ID || '').trim();

function detectPersistenceMode() {
  if (UPSTASH_URL && UPSTASH_TOKEN) return 'upstash';
  if (RENDER_API_KEY && RENDER_SERVICE_ID) return 'render_env';
  if (ENV_ADMIN_CODE || ENV_USER_CODE) return 'env_vars';
  return 'ephemeral_disk';
}

const PERSISTENCE_MODE = detectPersistenceMode();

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
const MAX_USER_BUFFERED_BYTES = 24576; // Tight buffer drops stale audio immediately for low latency
const AUTH_TIMEOUT_MS = 15000;
const HEARTBEAT_INTERVAL_MS = 8000; // Fast dead-connection cleanup for accurate online count
const TX_TIMEOUT_MS = 650; // Hold floor cleanly across minor mobile jitter before auto-release
const RECONNECT_GRACE_MS = 45_000; // Show 'reconnecting' briefly after unexpected drop
const OFFLINE_RETENTION_MS = 5 * 60_000; // Keep recently disconnected entries briefly
const MAX_MEMBERS_LIST = 40;
const MAX_FAILED_ATTEMPTS = 20;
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

function hashHex(value) {
  return crypto.createHash('sha256').update(String(value), 'utf8').digest('hex');
}

function parseRevokedEnv() {
  const raw = process.env.REVOKED_CODES_JSON;
  if (!raw) return { user: [], admin: [] };
  try {
    const parsed = JSON.parse(raw);
    return {
      user: Array.isArray(parsed?.user) ? parsed.user.filter((h) => typeof h === 'string') : [],
      admin: Array.isArray(parsed?.admin) ? parsed.admin.filter((h) => typeof h === 'string') : [],
    };
  } catch {
    return { user: [], admin: [] };
  }
}

function loadConfig() {
  let userCode = DEFAULT_USER_CODE;
  let adminCode = DEFAULT_ADMIN_CODE;
  const revokedEnv = parseRevokedEnv();
  let revokedUserCodeHashes = [...revokedEnv.user];
  let revokedAdminCodeHashes = [...revokedEnv.admin];

  try {
    if (fs.existsSync(DATA_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'));
      // Explicit env vars win over stale local disk files unless disk matches remote updates
      if (!ENV_USER_CODE && parsed && typeof parsed.userCode === 'string' && CODE_REGEX.test(parsed.userCode)) {
        userCode = parsed.userCode;
      }
      if (!ENV_ADMIN_CODE && parsed && typeof parsed.adminCode === 'string' && CODE_REGEX.test(parsed.adminCode)) {
        adminCode = parsed.adminCode;
      }
      if (parsed && Array.isArray(parsed.revokedUserCodeHashes)) {
        revokedUserCodeHashes.push(...parsed.revokedUserCodeHashes.filter((h) => typeof h === 'string'));
      }
      if (parsed && Array.isArray(parsed.revokedAdminCodeHashes)) {
        revokedAdminCodeHashes.push(...parsed.revokedAdminCodeHashes.filter((h) => typeof h === 'string'));
      }
      console.log('[config] Loaded persisted codes and revocation lists from disk.');
    }
  } catch (err) {
    console.warn('[config] Failed to read config file, falling back to defaults:', err.message);
  }

  const userSet = new Set(revokedUserCodeHashes);
  const adminSet = new Set(revokedAdminCodeHashes);

  // If the owner replaced the factory defaults, keep the old defaults banned permanently
  if (userCode !== FACTORY_USER_CODE) {
    userSet.add(hashHex(FACTORY_USER_CODE));
  }
  if (adminCode !== FACTORY_ADMIN_CODE) {
    adminSet.add(hashHex(FACTORY_ADMIN_CODE));
  }

  return {
    userCode,
    adminCode,
    revokedUserCodeHashes: userSet,
    revokedAdminCodeHashes: adminSet,
  };
}

function serializeConfigObject(userCode, adminCode) {
  return {
    userCode,
    adminCode,
    revokedUserCodeHashes: Array.from(revokedUserCodeHashes),
    revokedAdminCodeHashes: Array.from(revokedAdminCodeHashes),
    updatedAt: new Date().toISOString(),
  };
}

function persistConfigLocal(userCode, adminCode) {
  ensureParentDir(DATA_FILE);
  const tmpFile = `${DATA_FILE}.tmp`;
  const payload = JSON.stringify(serializeConfigObject(userCode, adminCode), null, 2);
  fs.writeFileSync(tmpFile, payload, { encoding: 'utf8', mode: 0o600 });
  fs.renameSync(tmpFile, DATA_FILE);
}

async function loadFromUpstash() {
  if (!(UPSTASH_URL && UPSTASH_TOKEN)) return false;
  try {
    const res = await fetch(`${UPSTASH_URL}/get/${encodeURIComponent(UPSTASH_CONFIG_KEY)}`, {
      headers: { Authorization: `Bearer ${UPSTASH_TOKEN}` },
      signal: AbortSignal.timeout(8000),
    });
    if (!res.ok) {
      console.warn(`[config] Upstash read returned HTTP ${res.status}`);
      return false;
    }
    const body = await res.json();
    if (!body || typeof body.result !== 'string' || !body.result) {
      return false;
    }
    const parsed = JSON.parse(body.result);
    if (parsed && typeof parsed.userCode === 'string' && CODE_REGEX.test(parsed.userCode)) {
      currentUserCode = parsed.userCode;
    }
    if (parsed && typeof parsed.adminCode === 'string' && CODE_REGEX.test(parsed.adminCode)) {
      currentAdminCode = parsed.adminCode;
    }
    if (parsed && Array.isArray(parsed.revokedUserCodeHashes)) {
      for (const h of parsed.revokedUserCodeHashes) {
        if (typeof h === 'string') revokedUserCodeHashes.add(h);
      }
    }
    if (parsed && Array.isArray(parsed.revokedAdminCodeHashes)) {
      for (const h of parsed.revokedAdminCodeHashes) {
        if (typeof h === 'string') revokedAdminCodeHashes.add(h);
      }
    }
    if (currentUserCode !== FACTORY_USER_CODE) revokedUserCodeHashes.add(hashHex(FACTORY_USER_CODE));
    if (currentAdminCode !== FACTORY_ADMIN_CODE) revokedAdminCodeHashes.add(hashHex(FACTORY_ADMIN_CODE));
    try {
      persistConfigLocal(currentUserCode, currentAdminCode);
    } catch {
      // ignore local mirror errors
    }
    console.log('[config] Loaded permanent config from Upstash Redis.');
    return true;
  } catch (err) {
    console.warn('[config] Failed to load config from Upstash:', err.message);
    return false;
  }
}

async function saveToUpstash(userCode, adminCode) {
  const payload = JSON.stringify(serializeConfigObject(userCode, adminCode));
  const res = await fetch(`${UPSTASH_URL}/set/${encodeURIComponent(UPSTASH_CONFIG_KEY)}`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${UPSTASH_TOKEN}`,
      'Content-Type': 'text/plain; charset=utf-8',
    },
    body: payload,
    signal: AbortSignal.timeout(8000),
  });
  if (!res.ok) {
    throw new Error(`Upstash HTTP ${res.status}`);
  }
}

async function putRenderEnvVar(key, value) {
  const url = `https://api.render.com/v1/services/${encodeURIComponent(RENDER_SERVICE_ID)}/env-vars/${encodeURIComponent(key)}`;
  const res = await fetch(url, {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${RENDER_API_KEY}`,
      'Content-Type': 'application/json',
      Accept: 'application/json',
    },
    body: JSON.stringify({ value: String(value) }),
    signal: AbortSignal.timeout(8000),
  });
  if (!res.ok) {
    const errText = await res.text().catch(() => '');
    throw new Error(`Render API ${key} HTTP ${res.status}: ${errText.slice(0, 120)}`);
  }
}

async function saveToRenderEnv(userCode, adminCode) {
  const revokedJson = JSON.stringify({
    user: Array.from(revokedUserCodeHashes),
    admin: Array.from(revokedAdminCodeHashes),
  });
  await putRenderEnvVar('USER_CODE', userCode);
  await putRenderEnvVar('ADMIN_CODE', adminCode);
  await putRenderEnvVar('REVOKED_CODES_JSON', revokedJson);
}

/**
 * Persists codes locally and (when configured) to permanent cloud storage so
 * Render 24h container restarts NEVER reset codes back to defaults.
 */
async function persistConfig(userCode, adminCode) {
  try {
    persistConfigLocal(userCode, adminCode);
  } catch (err) {
    console.warn('[config] Failed to write local config mirror:', err.message);
  }

  if (PERSISTENCE_MODE === 'upstash') {
    try {
      await saveToUpstash(userCode, adminCode);
      console.log('[config] Saved config permanently to Upstash Redis.');
      return { permanent: true, mode: 'upstash' };
    } catch (err) {
      console.error('[config] Failed to save config to Upstash:', err.message);
      return { permanent: false, mode: 'upstash', error: err.message };
    }
  }

  if (PERSISTENCE_MODE === 'render_env') {
    try {
      await saveToRenderEnv(userCode, adminCode);
      console.log('[config] Saved config permanently to Render environment variables.');
      return { permanent: true, mode: 'render_env' };
    } catch (err) {
      console.error('[config] Failed to save config to Render API:', err.message);
      return { permanent: false, mode: 'render_env', error: err.message };
    }
  }

  return { permanent: false, mode: PERSISTENCE_MODE };
}

const initialConfig = loadConfig();
let currentUserCode = initialConfig.userCode;
let currentAdminCode = initialConfig.adminCode;
const revokedUserCodeHashes = initialConfig.revokedUserCodeHashes;
const revokedAdminCodeHashes = initialConfig.revokedAdminCodeHashes;

try {
  if (!fs.existsSync(DATA_FILE)) {
    persistConfigLocal(currentUserCode, currentAdminCode);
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
let nextUserNumber = 1;
const userClients = new Set(); // Only authenticated live 'user' sockets
const userByDevice = new Map(); // deviceId -> ws
const memberRecords = new Map(); // memberKey -> { key, id, number, label, status, lastChangedMs }
const allClients = new Set(); // Users + Admins
const activeSpeakers = new Map(); // clientId -> lastAudioTimestampMs
let floorSpeakerId = null; // Single-speaker half-duplex floor lock
let floorSpeakerLabel = null;
const busyNotifyCooldown = new Map(); // clientId -> lastTxBusySentMs

function getMemberLabelByClientId(clientId) {
  if (!clientId) return null;
  for (const rec of memberRecords.values()) {
    if (rec.id === clientId) return rec.label;
  }
  return null;
}

function releaseFloor(clientId) {
  if (floorSpeakerId === clientId) {
    floorSpeakerId = null;
    floorSpeakerLabel = null;
    return true;
  }
  return false;
}

function getValidFloorHolder() {
  if (floorSpeakerId == null) return null;
  const lastTs = activeSpeakers.get(floorSpeakerId);
  if (lastTs == null || Date.now() - lastTs > TX_TIMEOUT_MS) {
    activeSpeakers.delete(floorSpeakerId);
    setMemberStatusByClientId(floorSpeakerId, 'online');
    const expiredId = floorSpeakerId;
    floorSpeakerId = null;
    floorSpeakerLabel = null;
    broadcastTxEvent('tx_stop', expiredId);
    return null;
  }
  return { id: floorSpeakerId, label: floorSpeakerLabel || getMemberLabelByClientId(floorSpeakerId) };
}

function sendTxBusy(ws, holder) {
  if (!ws || ws.readyState !== WebSocket.OPEN) return;
  const now = Date.now();
  const prev = busyNotifyCooldown.get(ws.clientId) || 0;
  if (now - prev < 350) return;
  busyNotifyCooldown.set(ws.clientId, now);
  sendJson(ws, {
    type: 'tx_busy',
    speakerId: holder.id,
    speakerLabel: holder.label || undefined,
    message: 'شبکه مشغول است',
  });
}

function allocateClientId() {
  const id = nextClientId;
  nextClientId = nextClientId >= 0xfffffffe ? 1 : nextClientId + 1;
  return id;
}

function getMemberKey(deviceId, clientId) {
  return deviceId ? `dev:${deviceId}` : `cid:${clientId}`;
}

function upsertMemberOnline(ws) {
  const key = getMemberKey(ws.deviceId, ws.clientId);
  ws.memberKey = key;
  const existing = memberRecords.get(key);
  if (existing) {
    existing.id = ws.clientId;
    existing.status = 'online';
    existing.lastChangedMs = Date.now();
  } else {
    const number = nextUserNumber++;
    memberRecords.set(key, {
      key,
      id: ws.clientId,
      number,
      label: `کاربر ${number}`,
      status: 'online',
      lastChangedMs: Date.now(),
    });
  }
}

function setMemberStatusByKey(key, status) {
  if (!key) return;
  const rec = memberRecords.get(key);
  if (!rec) return;
  if (rec.status !== status) {
    rec.status = status;
    rec.lastChangedMs = Date.now();
  }
}

function setMemberStatusByClientId(clientId, status) {
  for (const rec of memberRecords.values()) {
    if (rec.id === clientId) {
      if (rec.status !== status) {
        rec.status = status;
        rec.lastChangedMs = Date.now();
      }
      return;
    }
  }
}

function pruneMemberRecords() {
  const now = Date.now();
  let changed = false;
  for (const [key, rec] of memberRecords.entries()) {
    if (rec.status === 'reconnecting' && now - rec.lastChangedMs > RECONNECT_GRACE_MS) {
      rec.status = 'offline';
      rec.lastChangedMs = now;
      changed = true;
    } else if (rec.status === 'offline' && now - rec.lastChangedMs > OFFLINE_RETENTION_MS) {
      memberRecords.delete(key);
      changed = true;
    }
  }
  return changed;
}

function buildMembersList() {
  pruneMemberRecords();
  const statusRank = { talking: 0, online: 1, reconnecting: 2, offline: 3 };
  return Array.from(memberRecords.values())
    .sort((a, b) => {
      const ra = statusRank[a.status] ?? 4;
      const rb = statusRank[b.status] ?? 4;
      if (ra !== rb) return ra - rb;
      return a.number - b.number;
    })
    .slice(0, MAX_MEMBERS_LIST)
    .map((rec) => ({
      id: rec.id,
      label: rec.label,
      status: activeSpeakers.has(rec.id) && rec.status === 'online' ? 'talking' : rec.status,
    }));
}

function pruneClosedClients() {
  for (const ws of Array.from(userClients)) {
    if (ws.readyState !== WebSocket.OPEN) {
      userClients.delete(ws);
      activeSpeakers.delete(ws.clientId);
      setMemberStatusByKey(ws.memberKey, 'reconnecting');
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
  pruneMemberRecords();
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
      setMemberStatusByClientId(id, 'online');
    }
  }

  const holder = getValidFloorHolder();
  const msg = JSON.stringify({
    type: 'room_state',
    onlineCount: userClients.size,
    talkingCount: activeSpeakers.size,
    floorSpeakerId: holder ? holder.id : null,
    floorSpeakerLabel: holder ? holder.label : null,
    members: buildMembersList(),
  });

  for (const client of allClients) {
    if (client.readyState === WebSocket.OPEN && client.authenticated) {
      client.send(msg, { binary: false });
    }
  }
}

function broadcastTxEvent(type, senderId, speakerLabel = null) {
  const payload = { type, senderId };
  if (speakerLabel) {
    payload.speakerLabel = speakerLabel;
  }
  const msg = JSON.stringify(payload);
  for (const client of userClients) {
    if (client.clientId !== senderId && client.readyState === WebSocket.OPEN) {
      client.send(msg, { binary: false });
    }
  }
}

function removeAuthenticatedClient(ws, reason = 'unexpected') {
  if (!ws.authenticated) return;
  ws.authenticated = false;
  allClients.delete(ws);

  if (ws.role === 'user') {
    userClients.delete(ws);
    if (ws.deviceId && userByDevice.get(ws.deviceId) === ws) {
      userByDevice.delete(ws.deviceId);
    }
    busyNotifyCooldown.delete(ws.clientId);
    if (activeSpeakers.delete(ws.clientId) | releaseFloor(ws.clientId)) {
      broadcastTxEvent('tx_stop', ws.clientId);
    }
    if (reason === 'logout') {
      setMemberStatusByKey(ws.memberKey, 'offline');
    } else if (reason === 'unexpected') {
      setMemberStatusByKey(ws.memberKey, 'reconnecting');
    }
    if (reason !== 'replaced') {
      broadcastRoomState();
    }
    console.log(`[room] User disconnected (id=${ws.clientId}, reason=${reason}, online=${userClients.size})`);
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

  floorSpeakerId = null;
  floorSpeakerLabel = null;
  busyNotifyCooldown.clear();
  memberRecords.clear();
  nextUserNumber = 1;
  broadcastRoomState();
  return targets.length;
}

function kickOtherAdminsForMasterCodeChange(exceptWs) {
  const kickPayload = JSON.stringify({
    type: 'force_logout',
    reason: 'admin_code_changed',
    message: 'کد مادر تغییر کرد. لطفاً با کد جدید وارد شوید.',
  });
  let kicked = 0;
  for (const client of Array.from(allClients)) {
    if (client.role === 'admin' && client !== exceptWs) {
      client.authenticated = false;
      allClients.delete(client);
      try {
        if (client.readyState === WebSocket.OPEN) {
          client.send(kickPayload, { binary: false });
        }
        client.close(CLOSE_CODE_CHANGED, 'Admin passcode changed');
      } catch {
        try {
          client.terminate();
        } catch {
          // ignore
        }
      }
      kicked++;
    }
  }
  return kicked;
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
  const holder = getValidFloorHolder();
  if (holder && holder.id !== sender.clientId) {
    // Half-duplex lock: reject concurrent speaker so the channel never collides
    sendTxBusy(sender, holder);
    return;
  }

  const isNewBurst = floorSpeakerId !== sender.clientId;
  floorSpeakerId = sender.clientId;
  floorSpeakerLabel = getMemberLabelByClientId(sender.clientId);
  activeSpeakers.set(sender.clientId, now);

  // Wire format: [4-byte uint32BE senderId][encrypted ADPCM/PCM16 payload]
  // Forward the raw packet FIRST so the very first syllable never waits behind JSON updates
  const packet = Buffer.allocUnsafe(4 + pcmBuffer.length);
  packet.writeUInt32BE(sender.clientId, 0);
  pcmBuffer.copy(packet, 4);

  for (const client of userClients) {
    if (client === sender) continue;
    if (client.readyState !== WebSocket.OPEN) continue;
    if (client.bufferedAmount > MAX_USER_BUFFERED_BYTES) continue;
    client.send(packet, { binary: true });
  }

  if (isNewBurst) {
    setMemberStatusByKey(sender.memberKey, 'talking');
    broadcastTxEvent('tx_start', sender.clientId, floorSpeakerLabel);
    broadcastRoomState();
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
        persistenceMode: PERSISTENCE_MODE,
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
  // Disable Nagle's algorithm so every 20ms voice packet flushes immediately worldwide
  if (req.socket && typeof req.socket.setNoDelay === 'function') {
    req.socket.setNoDelay(true);
  }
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
      const attemptHash = hashHex(code);
      clearTimeout(authTimer);

      if (code.length > 0 && safeCodeEquals(code, currentAdminCode) && !revokedAdminCodeHashes.has(attemptHash)) {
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
          members: buildMembersList(),
        });
        console.log(`[auth] Admin connected (id=${ws.clientId})`);
        return;
      }

      if (code.length > 0 && safeCodeEquals(code, currentUserCode) && !revokedUserCodeHashes.has(attemptHash)) {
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
        upsertMemberOnline(ws);
        pruneClosedClients();

        const holder = getValidFloorHolder();
        sendJson(ws, {
          type: 'auth_ok',
          role: 'user',
          clientId: ws.clientId,
          onlineCount: userClients.size,
          floorSpeakerId: holder ? holder.id : null,
          floorSpeakerLabel: holder ? holder.label : null,
          members: buildMembersList(),
        });
        broadcastRoomState();
        console.log(`[auth] User connected (id=${ws.clientId}, label=${memberRecords.get(ws.memberKey)?.label}, online=${userClients.size})`);
        return;
      }

      recordFailedAttempt(ip);
      const isRevoked =
        revokedAdminCodeHashes.has(attemptHash) || revokedUserCodeHashes.has(attemptHash);
      sendJson(ws, {
        type: 'auth_error',
        message: isRevoked ? 'کد قبلی باطل شده است. کد جدید را وارد کنید.' : 'کد نامعتبر',
      });
      ws.close(CLOSE_INVALID_CODE, isRevoked ? 'Revoked code' : 'Invalid code');
      return;
    }

    // Authenticated control messages
    if (msg.type === 'ping') {
      sendJson(ws, {
        type: 'pong',
        ts: Date.now(),
        clientTs: typeof msg.clientTs === 'number' ? msg.clientTs : undefined,
      });
      return;
    }

    if (msg.type === 'logout') {
      removeAuthenticatedClient(ws, 'logout');
      ws.close(1000, 'Logout');
      return;
    }

    if (msg.type === 'tx_start' && ws.role === 'user') {
      const holder = getValidFloorHolder();
      if (holder && holder.id !== ws.clientId) {
        sendTxBusy(ws, holder);
        return;
      }
      floorSpeakerId = ws.clientId;
      floorSpeakerLabel = getMemberLabelByClientId(ws.clientId);
      activeSpeakers.set(ws.clientId, Date.now());
      setMemberStatusByKey(ws.memberKey, 'talking');
      broadcastTxEvent('tx_start', ws.clientId, floorSpeakerLabel);
      broadcastRoomState();
      return;
    }

    if (msg.type === 'tx_stop' && ws.role === 'user') {
      activeSpeakers.delete(ws.clientId);
      releaseFloor(ws.clientId);
      setMemberStatusByKey(ws.memberKey, 'online');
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

      if (safeCodeEquals(newCode, currentAdminCode)) {
        sendJson(ws, {
          type: 'update_user_code_result',
          ok: false,
          message: 'کد عادی نمی‌تواند با کد مادر یکسان باشد',
        });
        return;
      }

      const newHash = hashHex(newCode);
      if (revokedUserCodeHashes.has(newHash)) {
        sendJson(ws, {
          type: 'update_user_code_result',
          ok: false,
          message: 'این کد قبلاً استفاده و باطل شده است. کد جدیدتری انتخاب کنید.',
        });
        return;
      }

      revokedUserCodeHashes.add(hashHex(currentUserCode));
      currentUserCode = newCode;
      const kickedCount = kickAllUsersForCodeChange();

      persistConfig(currentUserCode, currentAdminCode).then((saveResult) => {
        const baseMsg =
          kickedCount > 0
            ? `کد جدید ذخیره شد، کد قبلی باطل و ${kickedCount} کاربر قبلی خارج شدند`
            : 'کد عادی جدید ذخیره و کد قبلی باطل شد';
        const suffix = saveResult.permanent
          ? ' (ذخیره دائمی فعال است).'
          : ' — هشدار: برای جلوگیری از برگشت پس از ریست شدن سرور، USER_CODE یا RENDER_API_KEY را در تنظیمات Render وارد کنید.';
        sendJson(ws, {
          type: 'update_user_code_result',
          ok: true,
          kickedCount,
          permanent: saveResult.permanent,
          message: baseMsg + suffix,
        });
      });
      console.log(`[admin] User passcode updated (kicked=${kickedCount}, mode=${PERSISTENCE_MODE})`);
      return;
    }

    if (msg.type === 'update_admin_code') {
      if (ws.role !== 'admin') {
        sendJson(ws, {
          type: 'update_admin_code_result',
          ok: false,
          message: 'دسترسی غیرمجاز',
        });
        return;
      }

      const newCode = typeof msg.newCode === 'string' ? msg.newCode.trim() : '';
      if (!CODE_REGEX.test(newCode)) {
        sendJson(ws, {
          type: 'update_admin_code_result',
          ok: false,
          message: 'کد مادر باید بین ۴ تا ۱۲ رقم عددی باشد',
        });
        return;
      }

      if (safeCodeEquals(newCode, currentUserCode)) {
        sendJson(ws, {
          type: 'update_admin_code_result',
          ok: false,
          message: 'کد مادر نمی‌تواند با کد عادی یکسان باشد',
        });
        return;
      }

      const newAdminHash = hashHex(newCode);
      if (revokedAdminCodeHashes.has(newAdminHash)) {
        sendJson(ws, {
          type: 'update_admin_code_result',
          ok: false,
          message: 'این رمز مادر قبلاً باطل شده است. رمز جدیدتری انتخاب کنید.',
        });
        return;
      }

      revokedAdminCodeHashes.add(hashHex(currentAdminCode));
      currentAdminCode = newCode;
      const kickedAdmins = kickOtherAdminsForMasterCodeChange(ws);

      persistConfig(currentUserCode, currentAdminCode).then((saveResult) => {
        const baseMsg =
          kickedAdmins > 0
            ? `کد مادر ذخیره شد، رمز قبلی باطل و ${kickedAdmins} نشست قبلی بسته شد`
            : 'کد مادر جدید ذخیره و رمز قبلی برای همیشه باطل شد';
        const suffix = saveResult.permanent
          ? ' (ذخیره دائمی فعال است).'
          : ' — هشدار: برای جلوگیری از برگشت پس از ریست شدن سرور، ADMIN_CODE یا RENDER_API_KEY را در تنظیمات Render وارد کنید.';
        sendJson(ws, {
          type: 'update_admin_code_result',
          ok: true,
          newCode,
          kickedAdmins,
          permanent: saveResult.permanent,
          message: baseMsg + suffix,
        });
      });
      console.log(`[admin] Master passcode updated (kickedAdmins=${kickedAdmins}, mode=${PERSISTENCE_MODE}).`);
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
      releaseFloor(id);
      setMemberStatusByClientId(id, 'online');
      broadcastTxEvent('tx_stop', id);
      stateChanged = true;
    }
  }

  if (pruneMemberRecords()) {
    stateChanged = true;
  }

  if (stateChanged) {
    broadcastRoomState();
  }
}, HEARTBEAT_INTERVAL_MS);

wss.on('close', () => {
  clearInterval(heartbeatTimer);
});

async function startServer() {
  if (PERSISTENCE_MODE === 'upstash') {
    const loaded = await loadFromUpstash();
    if (!loaded) {
      await persistConfig(currentUserCode, currentAdminCode);
    }
  } else if (PERSISTENCE_MODE === 'ephemeral_disk') {
    console.warn(
      '[config] WARNING: Running on ephemeral disk only! Codes will reset to defaults when Render restarts. ' +
        'Set ADMIN_CODE + USER_CODE (and optionally RENDER_API_KEY + RENDER_SERVICE_ID or UPSTASH_REDIS_REST_URL + UPSTASH_REDIS_REST_TOKEN) in Render Environment.'
    );
  }

  server.listen(PORT, HOST, () => {
    console.log(`Tactical PTT WebSocket server listening on ${HOST}:${PORT} (persistence=${PERSISTENCE_MODE})`);
    console.log(`Health endpoint: http://localhost:${PORT}/health`);
  });
}

startServer();
