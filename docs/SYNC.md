# VEER sync: Android, Windows, Cloud

Three parts, each with its own job, kept in step by one small protocol.

| Platform | Job | Needs the internet? |
|---|---|---|
| Android (Kotlin) | voice, camera, notifications, phone automation | No |
| Windows (VEER Agent, Python) | coding, files, desktop automation, local compute | No |
| Cloud (Node.js, `cloud/`) | shared memory, orchestration, remote tasks, backups | It *is* the internet part |

**Offline rule.** The phone and the PC never wait for the cloud. Sync is a side job that runs on app start, from Settings, by the `sync_now` tool, and (PC) every 60 s. If the server cannot be reached the job says "offline" and stops; nothing local changes, and what changed meanwhile is sent next time. Only the cloud-only things (sync itself, tasks sent to the PC, cloud backup) wait.

## What is shared
Notes, knowledge items, profile facts and routines (phone). The PC shares its notes file (`notes.txt`). Money, health, chat history, API keys and tokens are never synced.

## Protocol (`cloud/server.js`)
All calls need `Authorization: Bearer <device token>`; each device has its own token (`node server.js add-device phone`). `GET /health` is open.

- `POST /sync {since, changes}` returns `{rejected, changes, cursor, more}`. Items are `{id, kind, ts, dev, del, blob}`.
- `POST /tasks {to, kind, blob}`, `GET /tasks/pending`, `POST /tasks/:id/result`, `GET /tasks/:id`: small jobs for another device. The PC runs only `note`, `notes`, `find`, `status`.
- `PUT /backup {blob}`, `GET /backup/latest`: the last 5 encrypted backups.

## Encryption
The key is made on each device from the sync passphrase and the account name (PBKDF2-HMAC-SHA256, 200 000 rounds, AES-256-GCM). The item id and kind are authenticated, so the server cannot move a blob to another item. The server holds only ids, kinds, times, device names and ciphertext. It cannot read your data and cannot tell a note from a routine except by the kind label. Test vectors in `cloud/vectors.json` are checked by the Node, Python and Kotlin tests.

## Conflicts
One rule on all three: the newer time wins, then the higher device name. A delete is an item too (`del: true`), so deletes sync. Clocks that are far apart can make an older edit win; keep device clocks on automatic time.

## Setup
1. Run `cloud/server.js` on a machine you control (see `cloud/README.md`); put it behind HTTPS (or use a private network such as Tailscale).
2. `node server.js add-device phone` and `add-device pc`; keep each token.
3. Phone: Settings, Sync (URL, token, device name, account, passphrase). PC: the `cloud` section in `telegram.json` (see `windows/README.md`). The passphrase and account must match on every device.

## Honest limits
- No hosted cloud (Vercel/Neon) adapter yet: the server is Node with a JSON file. Fine for one person.
- Plain `http` is accepted only on a home or Tailscale address. A public server needs HTTPS.
- The phone syncs when the app starts, from Settings or by tool, not on a background timer.
- Forget the passphrase and the cloud copy cannot be opened. There is no recovery.
- Tested here with unit tests and a real local server; not tested on your own phone or PC.
