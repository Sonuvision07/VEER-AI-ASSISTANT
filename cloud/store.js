'use strict';
// JSON-file store for one person's devices. Everything the server holds about content is ciphertext (the clients encrypt).
const fs = require('node:fs');
const path = require('node:path');

const MAX_BACKUPS = 5;
const MAX_TASKS = 500;

/** The one merge rule all three platforms share: the higher timestamp wins, then the higher device name. Identical = keep what is stored. */
function wins(a, b) {
  if (!b) return true;
  if (a.ts !== b.ts) return a.ts > b.ts;
  return a.dev > b.dev;
}

class Store {
  constructor(file) {
    this.file = file;
    this.data = { seq: 0, items: {}, tasks: {}, backups: [], devices: {} };
    if (file && fs.existsSync(file)) {
      try { this.data = Object.assign(this.data, JSON.parse(fs.readFileSync(file, 'utf8'))); } catch (e) { throw new Error('store file is damaged: ' + file); }
    }
  }

  save() {
    if (!this.file) return;
    fs.mkdirSync(path.dirname(this.file), { recursive: true });
    const tmp = this.file + '.tmp';
    fs.writeFileSync(tmp, JSON.stringify(this.data), { mode: 0o600 });
    fs.renameSync(tmp, this.file);
  }

  /** Applies incoming items. Returns { accepted: [ids], rejected: [winning stored items] } and bumps the cursor. */
  push(items) {
    const accepted = [];
    const rejected = [];
    for (const it of items) {
      const cur = this.data.items[it.id];
      if (cur && cur.ts === it.ts && cur.dev === it.dev) { accepted.push(it.id); continue; } // same version again
      if (wins(it, cur)) {
        this.data.items[it.id] = { id: it.id, kind: it.kind, ts: it.ts, dev: it.dev, del: !!it.del, blob: it.del ? '' : it.blob, seq: ++this.data.seq };
        accepted.push(it.id);
      } else {
        rejected.push(cur);
      }
    }
    if (accepted.length) this.save();
    return { accepted, rejected };
  }

  since(cursor, limit) {
    return Object.values(this.data.items).filter((i) => i.seq > cursor).sort((a, b) => a.seq - b.seq).slice(0, limit);
  }

  get cursor() { return this.data.seq; }

  createTask(from, to, kind, blob) {
    const open = Object.values(this.data.tasks);
    if (open.length >= MAX_TASKS) {
      // Oldest finished tasks go first.
      open.filter((t) => t.state !== 'pending').sort((a, b) => a.at - b.at).slice(0, 50).forEach((t) => delete this.data.tasks[t.id]);
      if (Object.keys(this.data.tasks).length >= MAX_TASKS) return null;
    }
    const id = require('node:crypto').randomBytes(12).toString('hex');
    this.data.tasks[id] = { id, from, to, kind, blob, state: 'pending', at: Date.now(), result: null, ok: null };
    this.save();
    return this.data.tasks[id];
  }

  task(id) { return this.data.tasks[id] || null; }

  pendingFor(device) { return Object.values(this.data.tasks).filter((t) => t.to === device && t.state === 'pending').sort((a, b) => a.at - b.at).slice(0, 20); }

  finishTask(id, device, ok, blob) {
    const t = this.data.tasks[id];
    if (!t || t.to !== device || t.state !== 'pending') return null;
    t.state = 'done'; t.ok = !!ok; t.result = blob; t.doneAt = Date.now();
    this.save();
    return t;
  }

  addBackup(device, blob) {
    this.data.backups.push({ at: Date.now(), device, blob });
    this.data.backups = this.data.backups.slice(-MAX_BACKUPS);
    this.save();
    return this.data.backups.length;
  }

  latestBackup() { return this.data.backups[this.data.backups.length - 1] || null; }

  touchDevice(device) { this.data.devices[device] = Date.now(); }
}

module.exports = { Store, wins, MAX_BACKUPS };
