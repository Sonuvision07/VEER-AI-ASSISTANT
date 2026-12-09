#!/usr/bin/env node
'use strict';
// VEER sync server. Zero dependencies. Run it behind HTTPS (Caddy / Tailscale) unless it is only on your home network.
const http = require('node:http');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { Store } = require('./store');

const MAX_BODY = 2 * 1024 * 1024;
const MAX_BLOB = 96 * 1024;
const MAX_ITEMS_PER_PUSH = 500;
const PAGE = 500;
const ID = /^[A-Za-z0-9_-]{8,64}$/;
const KIND = /^[a-z][a-z0-9_]{1,30}$/;
const DEVICE = /^[A-Za-z0-9_-]{2,32}$/;
const FAIL_LIMIT = 8;
const FAIL_WINDOW_MS = 60_000;

const sha = (s) => crypto.createHash('sha256').update(s).digest('hex');

function readDevices(file) {
  try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch { return {}; }
}

/** Adds a device and returns its token (shown once; only its hash is kept). */
function addDevice(file, name) {
  if (!DEVICE.test(name)) throw new Error('device name: 2-32 letters, digits, - or _');
  const devices = readDevices(file);
  const token = crypto.randomBytes(32).toString('hex');
  devices[name] = sha(token);
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, JSON.stringify(devices, null, 1), { mode: 0o600 });
  return token;
}

function createApp({ store, devicesFile, clock = Date.now }) {
  const failures = new Map(); // ip -> [timestamps]

  function locked(ip) {
    const now = clock();
    const recent = (failures.get(ip) || []).filter((t) => now - t < FAIL_WINDOW_MS);
    failures.set(ip, recent);
    return recent.length >= FAIL_LIMIT;
  }

  function authenticate(req, ip) {
    if (locked(ip)) return { error: 429 };
    const header = req.headers.authorization || '';
    const token = header.startsWith('Bearer ') ? header.slice(7) : '';
    const hash = sha(token);
    const devices = readDevices(devicesFile);
    for (const [name, stored] of Object.entries(devices)) {
      const a = Buffer.from(stored, 'hex'); const b = Buffer.from(hash, 'hex');
      if (a.length === b.length && crypto.timingSafeEqual(a, b)) return { device: name };
    }
    failures.set(ip, [...(failures.get(ip) || []), clock()]);
    return { error: 401 };
  }

  const validBlob = (b) => typeof b === 'string' && b.length <= MAX_BLOB && /^[A-Za-z0-9+/=_-]*$/.test(b);

  function validItem(i) {
    return i && typeof i === 'object' && ID.test(i.id || '') && KIND.test(i.kind || '') && Number.isSafeInteger(i.ts) && i.ts > 0 &&
      DEVICE.test(i.dev || '') && (i.del === true || (validBlob(i.blob) && i.blob.length > 0));
  }

  function route(method, url, device, body) {
    const u = new URL(url, 'http://x');
    const p = u.pathname;
    if (method === 'POST' && p === '/sync') {
      const items = Array.isArray(body.changes) ? body.changes : [];
      if (items.length > MAX_ITEMS_PER_PUSH) return [413, { error: 'too many changes in one request' }];
      if (!items.every(validItem)) return [400, { error: 'a change is malformed' }];
      // A device may only send changes under its own name.
      if (items.some((i) => i.dev !== device)) return [403, { error: 'changes must carry your own device name' }];
      const since = Number.isSafeInteger(body.since) && body.since >= 0 ? body.since : 0;
      const { accepted, rejected } = store.push(items);
      const pulled = store.since(since, PAGE);
      store.touchDevice(device);
      return [200, { accepted, rejected, changes: pulled, cursor: pulled.length ? pulled[pulled.length - 1].seq : since, more: pulled.length === PAGE, head: store.cursor }];
    }
    if (method === 'POST' && p === '/tasks') {
      const to = body.to; const kind = body.kind;
      if (!DEVICE.test(to || '') || !KIND.test(kind || '') || !validBlob(body.blob) || !body.blob) return [400, { error: 'bad task' }];
      if (!readDevices(devicesFile)[to]) return [404, { error: 'no such device' }];
      const t = store.createTask(device, to, kind, body.blob);
      return t ? [201, { id: t.id }] : [429, { error: 'too many tasks' }];
    }
    if (method === 'GET' && p === '/tasks/pending') {
      return [200, { tasks: store.pendingFor(device).map((t) => ({ id: t.id, from: t.from, kind: t.kind, blob: t.blob, at: t.at })) }];
    }
    let m = p.match(/^\/tasks\/([a-f0-9]{24})\/result$/);
    if (method === 'POST' && m) {
      if (!validBlob(body.blob)) return [400, { error: 'bad result' }];
      const t = store.finishTask(m[1], device, body.ok, body.blob);
      return t ? [200, { ok: true }] : [404, { error: 'no such pending task for you' }];
    }
    m = p.match(/^\/tasks\/([a-f0-9]{24})$/);
    if (method === 'GET' && m) {
      const t = store.task(m[1]);
      if (!t || (t.from !== device && t.to !== device)) return [404, { error: 'no such task' }];
      return [200, { id: t.id, state: t.state, kind: t.kind, to: t.to, ok: t.ok, result: t.result }];
    }
    if (method === 'PUT' && p === '/backup') {
      if (!validBlob(body.blob) || !body.blob || body.blob.length > MAX_BODY) return [400, { error: 'bad backup' }];
      return [200, { versions: store.addBackup(device, body.blob) }];
    }
    if (method === 'GET' && p === '/backup/latest') {
      const b = store.latestBackup();
      return b ? [200, b] : [404, { error: 'no backup yet' }];
    }
    return [404, { error: 'not found' }];
  }

  return http.createServer((req, res) => {
    const send = (code, obj) => { const s = JSON.stringify(obj); res.writeHead(code, { 'content-type': 'application/json', 'cache-control': 'no-store', 'content-length': Buffer.byteLength(s) }); res.end(s); };
    if (req.method === 'GET' && req.url === '/health') return send(200, { ok: true, name: 'veer-sync' }); // no data, no auth
    const ip = req.socket.remoteAddress || '?';
    const auth = authenticate(req, ip);
    if (auth.error) return send(auth.error, { error: auth.error === 429 ? 'too many wrong tokens, wait a minute' : 'unauthorized' });
    const chunks = []; let size = 0; let dead = false;
    req.on('data', (c) => { size += c.length; if (size > MAX_BODY) { dead = true; send(413, { error: 'body too large' }); req.destroy(); } else chunks.push(c); });
    req.on('end', () => {
      if (dead) return;
      let body = {};
      if (chunks.length) { try { body = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch { return send(400, { error: 'invalid JSON' }); } }
      if (!body || typeof body !== 'object') return send(400, { error: 'invalid JSON' });
      try { const [code, obj] = route(req.method, req.url, auth.device, body); send(code, obj); } catch (e) { send(500, { error: 'server error' }); }
    });
  });
}

module.exports = { createApp, addDevice, readDevices };

if (require.main === module) {
  const dataDir = process.env.VEER_DATA || path.join(__dirname, 'data');
  const devicesFile = path.join(dataDir, 'devices.json');
  const [cmd, name] = process.argv.slice(2);
  if (cmd === 'add-device') {
    console.log(`Device "${name}" added. Token (shown once, put it in that device's VEER settings):\n${addDevice(devicesFile, name)}`);
  } else {
    const store = new Store(path.join(dataDir, 'store.json'));
    const port = Number(process.env.PORT || 8787);
    const host = process.env.HOST || '127.0.0.1';
    createApp({ store, devicesFile }).listen(port, host, () => console.log(`VEER sync listening on ${host}:${port} (data in ${dataDir})`));
  }
}
