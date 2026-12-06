"""Phone -> PC link for the VEER PC agent.

A tiny HTTP server on 127.0.0.1 (never reachable from outside by itself). Expose it privately with
`tailscale serve --bg 8766`, then the phone app talks to it over your own Tailscale network.
It accepts the same commands as the Telegram bot (/screenshot, /open ..., /lock, ...) and needs the
bearer token. Dangerous commands still need a second /confirm, exactly like in Telegram.
"""
from __future__ import annotations

import base64
import hmac
import json
import secrets
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

PORT = 8766
MAX_BODY = 4_000
MAX_FILE = 8 * 1024 * 1024


def new_token() -> str:
    return secrets.token_urlsafe(32)


def link_handle(controller, lock, token: str, auth_header: str, raw_body: bytes) -> tuple[int, dict]:
    """Pure request logic: returns (http status, json). Tested without any network."""
    expected = "Bearer " + token
    if not token or not hmac.compare_digest((auth_header or "").encode(), expected.encode()):
        return 401, {"error": "unauthorized"}
    if controller.config.chat_id is None:
        return 409, {"error": "Pair the Telegram bot first (the PC agent prints a /pair message)."}
    if len(raw_body) > MAX_BODY:
        return 413, {"error": "too large"}
    try:
        text = str(json.loads(raw_body or b"{}").get("text", "")).strip()
    except (ValueError, AttributeError):
        return 400, {"error": "bad json"}
    if not text.startswith("/") or len(text) > 2000:
        return 400, {"error": "Send a command that starts with /"}
    with lock:
        replies = controller.handle(controller.config.chat_id, text)
    out = []
    for kind, value in replies:
        if kind == "text":
            out.append({"type": "text", "text": str(value)})
            continue
        path = Path(str(value))
        try:
            if path.stat().st_size > MAX_FILE:
                out.append({"type": "text", "text": f"{path.name} is too big to send to the phone (8 MB max)."})
            else:
                out.append({"type": "file", "name": path.name, "b64": base64.b64encode(path.read_bytes()).decode()})
        except OSError:
            out.append({"type": "text", "text": "Could not read that file."})
    return 200, {"replies": out}


def start_link(controller, lock, token: str, port: int = PORT) -> ThreadingHTTPServer:
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):  # noqa: N802
            if self.path != "/command":
                return self._send(404, {"error": "not found"})
            length = min(int(self.headers.get("Content-Length") or 0), MAX_BODY + 1)
            body = self.rfile.read(length)
            status, payload = link_handle(controller, lock, token, self.headers.get("Authorization", ""), body)
            self._send(status, payload)

        def do_GET(self):  # noqa: N802
            if self.path == "/ping":
                ok = hmac.compare_digest((self.headers.get("Authorization") or "").encode(), ("Bearer " + token).encode())
                return self._send(200 if ok else 401, {"ok": ok})
            self._send(404, {"error": "not found"})

        def _send(self, status: int, payload: dict):
            data = json.dumps(payload).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *args):  # never log requests (they carry the token)
            pass

    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
