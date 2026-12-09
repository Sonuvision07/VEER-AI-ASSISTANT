"""VEER sync for the Windows PC: keeps this PC's notes in step with the phone through your own VEER sync server.

Everything is encrypted on this PC before it leaves (AES-256-GCM, key from your passphrase); the server only sees ciphertext.
Offline-first: nothing here is needed for the PC agent to work. If the server can't be reached the sync just waits.
Needs the 'cryptography' package only for this feature:  pip install cryptography
"""
from __future__ import annotations

import base64
import hashlib
import json
import os
import re
import time
import urllib.error
import urllib.request
from pathlib import Path

ITERATIONS = 200_000
MAX_PAGES = 6
TASK_KINDS = ("note", "notes", "find", "status")
TASK_AAD = "task"      # tasks and results are sealed under fixed labels, because the server makes the task id
RESULT_AAD = "result"


class Offline(Exception):
    """The sync server could not be reached (no internet, server down). Never a reason to stop anything else."""


class ServerRefused(Exception):
    """The server answered with an error (wrong token, bad request)."""


# --- the shared rules (same as the phone and the server; checked against sync_vectors.json) -------------------------
def wins(a: dict, b: dict | None) -> bool:
    if not b:
        return True
    if a["ts"] != b["ts"]:
        return a["ts"] > b["ts"]
    return a["dev"] > b["dev"]


def item_id(kind: str, *parts: str) -> str:
    return hashlib.sha256("\n".join([kind, *parts]).encode("utf-8")).hexdigest()[:32]


def derive_key(passphrase: str, account: str) -> bytes:
    salt = hashlib.sha256(("veer-sync-v1|" + account).encode("utf-8")).digest()
    return hashlib.pbkdf2_hmac("sha256", passphrase.encode("utf-8"), salt, ITERATIONS, 32)


def _aes(key: bytes):
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    return AESGCM(key)


def seal(key: bytes, id_: str, kind: str, payload: dict, nonce: bytes | None = None) -> str:
    nonce = nonce or os.urandom(12)
    plain = json.dumps(payload, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    return base64.b64encode(nonce + _aes(key).encrypt(nonce, plain, f"{id_}|{kind}".encode("utf-8"))).decode("ascii")


def open_blob(key: bytes, id_: str, kind: str, blob: str) -> dict | None:
    """None when the key is wrong or the data was changed or moved to another id."""
    try:
        raw = base64.b64decode(blob)
        plain = _aes(key).decrypt(raw[:12], raw[12:], f"{id_}|{kind}".encode("utf-8"))
        data = json.loads(plain.decode("utf-8"))
        return data if isinstance(data, dict) else None
    except Exception:
        return None


# --- talking to the server ---------------------------------------------------------------------------------------------
class CloudClient:
    def __init__(self, url: str, token: str, device: str, opener=urllib.request.urlopen, timeout: float = 20):
        self.url, self.token, self.device, self.opener, self.timeout = url.rstrip("/"), token, device, opener, timeout

    def call(self, method: str, path: str, body: dict | None = None) -> dict:
        data = json.dumps(body).encode("utf-8") if body is not None else None
        req = urllib.request.Request(self.url + path, data=data, method=method,
                                     headers={"Authorization": "Bearer " + self.token, "Content-Type": "application/json"})
        try:
            with self.opener(req, timeout=self.timeout) as r:
                return json.loads(r.read().decode("utf-8") or "{}")
        except urllib.error.HTTPError as e:
            raise ServerRefused(f"server said {e.code}") from e
        except (urllib.error.URLError, OSError, TimeoutError, ValueError) as e:
            raise Offline(str(e)) from e


# --- what this PC shares: its notes ---------------------------------------------------------------------------------------
class NotesAdapter:
    """notes.txt lines look like '09 Dec 15:04 | text'. Only the text is shared."""
    kinds = ("note",)

    def __init__(self, workspace: Path, clock=time.time):
        self.path = Path(workspace) / "notes.txt"
        self.clock = clock

    def _lines(self) -> list[str]:
        return self.path.read_text(encoding="utf-8").splitlines() if self.path.exists() else []

    @staticmethod
    def _text(line: str) -> str:
        return line.split(" | ", 1)[1].strip() if " | " in line else line.strip()

    def snapshot(self) -> dict[str, tuple[str, dict]]:
        out = {}
        for line in self._lines():
            text = self._text(line)
            if text:
                out[item_id("note", "", text)] = ("note", {"text": text, "project": ""})
        return out

    def put(self, id_: str, kind: str, payload: dict) -> None:
        text = str(payload.get("text", "")).replace("\n", " ").strip()[:2000]
        if text and id_ not in self.snapshot():
            with open(self.path, "a", encoding="utf-8") as f:
                f.write(time.strftime("%d %b %H:%M", time.localtime(self.clock())) + " | " + text + "\n")

    def delete(self, id_: str, kind: str) -> None:
        kept = [l for l in self._lines() if item_id("note", "", self._text(l)) != id_]
        self.path.write_text("".join(l + "\n" for l in kept), encoding="utf-8")


def _hash(payload: dict) -> str:
    return hashlib.sha256(json.dumps(payload, sort_keys=True, ensure_ascii=False).encode("utf-8")).hexdigest()[:16]


class SyncEngine:
    def __init__(self, adapter, client: CloudClient, key: bytes, state_file: Path, clock=time.time):
        self.adapter, self.client, self.key, self.state_file, self.clock = adapter, client, key, Path(state_file), clock

    def _load(self) -> dict:
        try:
            s = json.loads(self.state_file.read_text(encoding="utf-8"))
            return {"cursor": int(s.get("cursor", 0)), "items": dict(s.get("items", {}))}
        except (OSError, ValueError):
            return {"cursor": 0, "items": {}}

    def _save(self, state: dict) -> None:
        self.state_file.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.state_file.with_suffix(".tmp")
        tmp.write_text(json.dumps(state), encoding="utf-8")
        os.replace(tmp, self.state_file)

    def _local_changes(self, state: dict) -> list[dict]:
        """Compares what is here now with what was last synced. Needs no network, so it can run offline and wait."""
        now = int(self.clock() * 1000)
        dev = self.client.device
        snap = self.adapter.snapshot()
        changes = []
        for id_, (kind, payload) in snap.items():
            st = state["items"].get(id_)
            h = _hash(payload)
            if st is None or st["del"] or st["hash"] != h:
                ts = max(now, (st["ts"] + 1) if st else 0)
                state["items"][id_] = {"kind": kind, "ts": ts, "dev": dev, "del": False, "hash": h}
                changes.append({"id": id_, "kind": kind, "ts": ts, "dev": dev, "del": False, "blob": seal(self.key, id_, kind, payload)})
        for id_, st in list(state["items"].items()):
            if st["kind"] in self.adapter.kinds and not st["del"] and id_ not in snap:
                ts = max(now, st["ts"] + 1)
                state["items"][id_] = {"kind": st["kind"], "ts": ts, "dev": dev, "del": True, "hash": st["hash"]}
                changes.append({"id": id_, "kind": st["kind"], "ts": ts, "dev": dev, "del": True})
        return changes

    def _apply_remote(self, state: dict, remote: dict) -> bool:
        if remote["kind"] not in self.adapter.kinds:
            return False
        mine = state["items"].get(remote["id"])
        if mine and mine["ts"] == remote["ts"] and mine["dev"] == remote["dev"]:
            return False
        if not wins(remote, mine):
            return False
        if remote.get("del"):
            self.adapter.delete(remote["id"], remote["kind"])
            state["items"][remote["id"]] = {"kind": remote["kind"], "ts": remote["ts"], "dev": remote["dev"], "del": True, "hash": mine["hash"] if mine else ""}
            return True
        payload = open_blob(self.key, remote["id"], remote["kind"], remote.get("blob", ""))
        if payload is None:
            return False  # wrong passphrase or tampered: never applied
        self.adapter.put(remote["id"], remote["kind"], payload)
        # The hash is taken from what this PC now holds (not from the other device's payload), so the item is not sent back as "changed".
        mine_now = self.adapter.snapshot().get(remote["id"])
        state["items"][remote["id"]] = {"kind": remote["kind"], "ts": remote["ts"], "dev": remote["dev"], "del": False, "hash": _hash(mine_now[1] if mine_now else payload)}
        return True

    def sync_once(self) -> str:
        state = self._load()
        changes = self._local_changes(state)
        sent, received = len(changes), 0
        cursor = state["cursor"]
        for _ in range(MAX_PAGES):
            answer = self.client.call("POST", "/sync", {"since": cursor, "changes": changes})
            for remote in list(answer.get("rejected", [])) + list(answer.get("changes", [])):
                if self._apply_remote(state, remote):
                    received += 1
            cursor = int(answer.get("cursor", cursor))
            changes = []
            if not answer.get("more"):
                break
        state["cursor"] = cursor
        self._save(state)  # saved only after the server answered, so a lost connection loses nothing
        return f"synced: sent {sent}, received {received}"

    def try_sync(self) -> str:
        try:
            return self.sync_once()
        except Offline:
            return "offline: will sync when the server can be reached"
        except ServerRefused as e:
            return f"the sync server refused this PC ({e}); check the token"


# --- tasks sent to this PC from the phone --------------------------------------------------------------------------------
def run_task(kind: str, text: str, workspace: Path, status, find) -> tuple[bool, str]:
    """Only these four, all harmless. Anything else is refused: a stolen token must not be a remote shell."""
    if kind not in TASK_KINDS:
        return False, "this PC does not run that kind of task remotely"
    if kind == "note":
        with open(Path(workspace) / "notes.txt", "a", encoding="utf-8") as f:
            f.write(time.strftime("%d %b %H:%M") + " | " + text.replace("\n", " ")[:2000] + "\n")
        return True, "note saved on the PC"
    if kind == "notes":
        p = Path(workspace) / "notes.txt"
        lines = p.read_text(encoding="utf-8").splitlines()[-15:] if p.exists() else []
        return True, "\n".join(lines) or "No notes yet."
    if kind == "find":
        return True, find(text)
    return True, status()


def poll_tasks(client: CloudClient, key: bytes, handler) -> int:
    """Runs the pending tasks for this PC through [handler](kind, text) -> (ok, result) and sends the results back. Returns how many ran."""
    done = 0
    for t in client.call("GET", "/tasks/pending").get("tasks", []):
        payload = open_blob(key, TASK_AAD, t["kind"], t.get("blob", "")) or {}
        if not payload:
            ok, result = False, "could not read the task (wrong passphrase?)"
        else:
            ok, result = handler(t["kind"], str(payload.get("text", "")))
        client.call("POST", f"/tasks/{t['id']}/result", {"ok": ok, "blob": seal(key, RESULT_AAD, "result", {"text": result[:3000]})})
        done += 1
    return done


def from_config(cloud: dict, workspace: Path, app_dir: Path) -> SyncEngine | None:
    """An engine from telegram.json's "cloud" section, or None when sync isn't set up."""
    try:
        url, token, device, passphrase = (str(cloud[k]) for k in ("url", "token", "device", "passphrase"))
    except (KeyError, TypeError):
        return None
    if not (url and token and device and passphrase) or not re.match(r"^[A-Za-z0-9_-]{2,32}$", device):
        return None
    key = derive_key(passphrase, str(cloud.get("account") or "me"))
    return SyncEngine(NotesAdapter(workspace), CloudClient(url, token, device), key, Path(app_dir) / "sync_state.json")
