'use strict';
const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { Store, wins } = require('../store');
const { createApp, addDevice } = require('../server');
const vectors = require('../vectors.json');

function setup() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'veer-sync-'));
  const devicesFile = path.join(dir, 'devices.json');
  const tokens = { phone: addDevice(devicesFile, 'phone'), pc: addDevice(devicesFile, 'pc') };
  const store = new Store(path.join(dir, 'store.json'));
  const server = createApp({ store, devicesFile });
  return new Promise((resolve) => server.listen(0, '127.0.0.1', () => {
    const base = `http://127.0.0.1:${server.address().port}`;
    const call = async (method, p, token, body) => {
      const r = await fetch(base + p, { method, headers: { 'content-type': 'application/json', ...(token ? { authorization: 'Bearer ' + token } : {}) }, body: body ? JSON.stringify(body) : undefined });
      return { status: r.status, body: await r.json() };
    };
    resolve({ call, tokens, store, dir, devicesFile, close: () => server.close() });
  }));
}
const put = (id, ts, dev, blob = 'QUJD') => ({ id, kind: 'note', ts, dev, del: false, blob });
const tomb = (id, ts, dev) => ({ id, kind: 'note', ts, dev, del: true });

test('the shared merge vectors', () => {
  for (const c of vectors.merge) assert.strictEqual(wins(c.a, c.b), c.aWins, c.name);
});

test('health is open, everything else needs a device token', async () => {
  const s = await setup();
  assert.strictEqual((await s.call('GET', '/health')).status, 200);
  assert.strictEqual((await s.call('POST', '/sync', null, { changes: [] })).status, 401);
  assert.strictEqual((await s.call('POST', '/sync', 'wrong', { changes: [] })).status, 401);
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: [] })).status, 200);
  assert.ok(!fs.readFileSync(s.devicesFile, 'utf8').includes(s.tokens.phone), 'tokens are stored only as hashes');
  s.close();
});

test('too many wrong tokens locks the address for a while', async () => {
  const s = await setup();
  for (let i = 0; i < 8; i++) await s.call('POST', '/sync', 'bad' + i, {});
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: [] })).status, 429);
  s.close();
});

test('a change from one device reaches the other, and the cursor moves on', async () => {
  const s = await setup();
  const a = await s.call('POST', '/sync', s.tokens.phone, { since: 0, changes: [put('note0001', 100, 'phone')] });
  assert.deepStrictEqual(a.body.accepted, ['note0001']);
  const b = await s.call('POST', '/sync', s.tokens.pc, { since: 0, changes: [] });
  assert.strictEqual(b.body.changes.length, 1);
  assert.strictEqual(b.body.changes[0].dev, 'phone');
  const again = await s.call('POST', '/sync', s.tokens.pc, { since: b.body.cursor, changes: [] });
  assert.strictEqual(again.body.changes.length, 0);
  s.close();
});

test('the newer edit wins in either order and the loser is told', async () => {
  const s = await setup();
  await s.call('POST', '/sync', s.tokens.pc, { changes: [put('note0002', 200, 'pc', 'TkVX')] });
  const late = await s.call('POST', '/sync', s.tokens.phone, { since: 0, changes: [put('note0002', 100, 'phone', 'T0xE')] });
  assert.deepStrictEqual(late.body.accepted, []);
  assert.strictEqual(late.body.rejected[0].blob, 'TkVX');
  assert.strictEqual(s.store.data.items.note0002.blob, 'TkVX');
  s.close();
});

test('deletes travel as tombstones and a stale put cannot bring the item back', async () => {
  const s = await setup();
  await s.call('POST', '/sync', s.tokens.phone, { changes: [put('note0003', 100, 'phone')] });
  await s.call('POST', '/sync', s.tokens.pc, { changes: [tomb('note0003', 300, 'pc')] });
  const stale = await s.call('POST', '/sync', s.tokens.phone, { changes: [put('note0003', 200, 'phone')] });
  assert.strictEqual(stale.body.rejected[0].del, true);
  assert.strictEqual(s.store.data.items.note0003.blob, '');
  s.close();
});

test('sending the same change twice is harmless', async () => {
  const s = await setup();
  const c = put('note0004', 100, 'phone');
  await s.call('POST', '/sync', s.tokens.phone, { changes: [c] });
  const second = await s.call('POST', '/sync', s.tokens.phone, { changes: [c] });
  assert.deepStrictEqual(second.body.accepted, ['note0004']);
  assert.strictEqual(s.store.cursor, 1);
  s.close();
});

test('bad input is refused: foreign device name, bad ids, oversize, no blob', async () => {
  const s = await setup();
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: [put('note0005', 1, 'pc')] })).status, 403);
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: [put('x', 1, 'phone')] })).status, 400);
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: [put('note0006', 1, 'phone', 'a'.repeat(100000))] })).status, 400);
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: [{ id: 'note0007', kind: 'note', ts: 1, dev: 'phone', del: false }] })).status, 400);
  assert.strictEqual((await s.call('POST', '/sync', s.tokens.phone, { changes: Array.from({ length: 501 }, (_, i) => put('note' + String(i).padStart(6, '0'), 1, 'phone')) })).status, 413);
  s.close();
});

test('a task goes to one device and its result comes back', async () => {
  const s = await setup();
  assert.strictEqual((await s.call('POST', '/tasks', s.tokens.phone, { to: 'nobody', kind: 'note', blob: 'QUJD' })).status, 404);
  const made = await s.call('POST', '/tasks', s.tokens.phone, { to: 'pc', kind: 'note', blob: 'QUJD' });
  assert.strictEqual(made.status, 201);
  assert.strictEqual((await s.call('GET', '/tasks/pending', s.tokens.phone)).body.tasks.length, 0);
  const pending = await s.call('GET', '/tasks/pending', s.tokens.pc);
  assert.strictEqual(pending.body.tasks.length, 1);
  assert.strictEqual((await s.call('POST', `/tasks/${made.body.id}/result`, s.tokens.phone, { ok: true, blob: 'REVG' })).status, 404);
  assert.strictEqual((await s.call('POST', `/tasks/${made.body.id}/result`, s.tokens.pc, { ok: true, blob: 'REVG' })).status, 200);
  assert.strictEqual((await s.call('POST', `/tasks/${made.body.id}/result`, s.tokens.pc, { ok: true, blob: 'REVG' })).status, 404);
  const done = await s.call('GET', `/tasks/${made.body.id}`, s.tokens.phone);
  assert.strictEqual(done.body.state, 'done');
  assert.strictEqual(done.body.result, 'REVG');
  s.close();
});

test('backups keep the last five versions and hand back the newest', async () => {
  const s = await setup();
  assert.strictEqual((await s.call('GET', '/backup/latest', s.tokens.phone)).status, 404);
  for (let i = 0; i < 7; i++) await s.call('PUT', '/backup', s.tokens.phone, { blob: Buffer.from('v' + i).toString('base64') });
  assert.strictEqual(s.store.data.backups.length, 5);
  const latest = await s.call('GET', '/backup/latest', s.tokens.pc);
  assert.strictEqual(Buffer.from(latest.body.blob, 'base64').toString(), 'v6');
  s.close();
});

test('the data survives a restart and the file is private', async () => {
  const s = await setup();
  await s.call('POST', '/sync', s.tokens.phone, { changes: [put('note0008', 100, 'phone')] });
  const again = new Store(path.join(s.dir, 'store.json'));
  assert.strictEqual(again.data.items.note0008.ts, 100);
  if (process.platform !== 'win32') assert.strictEqual(fs.statSync(path.join(s.dir, 'store.json')).mode & 0o077, 0);
  s.close();
});
