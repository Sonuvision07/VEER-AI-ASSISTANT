"""VEER PC control from Telegram.

Runs on the Windows PC and only makes OUTBOUND calls to the Telegram Bot API (no open port).
It obeys one paired chat only and a fixed list of commands: no shell, no arbitrary programs.
Dangerous actions (shutdown, restart) need a second /confirm within 60 seconds.
"""
from __future__ import annotations

import json
import os
import secrets
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request
import uuid
from dataclasses import dataclass, field
from pathlib import Path

from veer_pc_agent import default_app_dir, safe_path

CONFIRM_SECONDS = 60
MAX_SEND_BYTES = 45 * 1024 * 1024
MAX_LIST = 60

DEFAULT_APPS = {
    "notepad": "notepad.exe",
    "calculator": "calc.exe",
    "calc": "calc.exe",
    "explorer": "explorer.exe",
    "paint": "mspaint.exe",
    "chrome": "chrome.exe",
    "edge": "msedge.exe",
}

HELP = (
    "VEER PC commands:\n"
    "/status - PC name, time, battery\n"
    "/screenshot - send a picture of the screen\n"
    "/open <https link> - open a link in the browser\n"
    "/app <name> - open an allowed app (notepad, calculator, chrome, edge, explorer, paint)\n"
    "/volume up|down|mute\n"
    "/lock - lock the PC\n"
    "/files [folder] - list the VEER workspace\n"
    "/get <file> - send a file from the VEER workspace\n"
    "/shutdown or /restart - then /confirm within 60 seconds, or /cancel\n"
    "/help"
)


def parse_command(text: str) -> tuple[str, str]:
    """'/Open@MyBot https://x' -> ('open', 'https://x'). Not a command -> ('', '')."""
    if not isinstance(text, str):
        return "", ""
    text = text.strip()
    if not text.startswith("/"):
        return "", ""
    head, _, rest = text[1:].partition(" ")
    name = head.split("@", 1)[0].lower()
    return name, rest.strip()


def valid_url(url: str) -> bool:
    try:
        parts = urllib.parse.urlsplit(url)
    except ValueError:
        return False
    return (
        parts.scheme in ("http", "https")
        and bool(parts.hostname)
        and parts.username is None
        and parts.password is None
        and not any(ch.isspace() or ord(ch) < 32 for ch in url)
        and len(url) <= 2000
    )


@dataclass
class Pending:
    action: str
    expires: float


@dataclass
class Config:
    token: str
    chat_id: int | None = None
    apps: dict = field(default_factory=lambda: dict(DEFAULT_APPS))

    @staticmethod
    def path(app_dir: Path | None = None) -> Path:
        return (app_dir or default_app_dir()) / "telegram.json"

    @classmethod
    def load(cls, app_dir: Path | None = None) -> "Config | None":
        p = cls.path(app_dir)
        if not p.exists():
            return None
        data = json.loads(p.read_text(encoding="utf-8"))
        token = str(data.get("token", ""))
        if ":" not in token:
            return None
        apps = dict(DEFAULT_APPS)
        extra = data.get("apps", {})
        if isinstance(extra, dict):
            apps.update({str(k).lower(): str(v) for k, v in extra.items()})
        chat = data.get("chat_id")
        return cls(token, int(chat) if chat is not None else None, apps)

    def save(self, app_dir: Path | None = None) -> None:
        p = self.path(app_dir)
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(json.dumps({"token": self.token, "chat_id": self.chat_id, "apps": self.apps}), encoding="utf-8")
        try:
            os.chmod(p, 0o600)
        except OSError:
            pass


class Controller:
    """Decides what to do with a message. [do] runs the real action, so tests can fake it."""

    def __init__(self, config: Config, workspace: Path, do, clock=time.time):
        self.config = config
        self.workspace = workspace
        self.do = do
        self.clock = clock
        self.pending: Pending | None = None
        self.pair_code = secrets.token_hex(3)

    def handle(self, chat_id: int, text: str) -> list[tuple[str, object]]:
        """Returns replies: ('text', str) or ('file', Path). Strangers get nothing at all."""
        name, arg = parse_command(text)
        if self.config.chat_id is None:
            if name == "pair" and arg == self.pair_code:
                self.config.chat_id = chat_id
                return [("text", "Paired. This chat now controls this PC. Send /help.")]
            return []
        if chat_id != self.config.chat_id or not name:
            return []
        if name in ("start", "help"):
            return [("text", HELP)]
        if name == "status":
            return [("text", self.do("status", ""))]
        if name == "screenshot":
            path = self.do("screenshot", "")
            return [("file", Path(path))] if path else [("text", "Could not take a screenshot.")]
        if name == "open":
            if not valid_url(arg):
                return [("text", "Send a full https:// link, e.g. /open https://youtube.com")]
            self.do("open", arg)
            return [("text", "Opened in the browser.")]
        if name == "app":
            exe = self.config.apps.get(arg.lower())
            if not exe:
                return [("text", "Not on the allowed list. Allowed: " + ", ".join(sorted(self.config.apps)))]
            self.do("app", exe)
            return [("text", f"Opened {arg.lower()}.")]
        if name == "volume":
            if arg.lower() not in ("up", "down", "mute"):
                return [("text", "Use /volume up, down or mute")]
            self.do("volume", arg.lower())
            return [("text", "Done.")]
        if name == "lock":
            self.do("lock", "")
            return [("text", "PC locked.")]
        if name == "files":
            return [("text", self._list(arg))]
        if name == "get":
            return self._get(arg)
        if name in ("shutdown", "restart"):
            self.pending = Pending(name, self.clock() + CONFIRM_SECONDS)
            return [("text", f"Really {name}? Send /confirm within {CONFIRM_SECONDS} seconds, or /cancel.")]
        if name == "confirm":
            p, self.pending = self.pending, None
            if p is None or self.clock() > p.expires:
                return [("text", "Nothing waiting to confirm.")]
            self.do(p.action, "")
            return [("text", f"OK, {p.action} started.")]
        if name == "cancel":
            self.pending = None
            return [("text", "Cancelled.")]
        return [("text", "I don't know that command. /help")]

    def _list(self, arg: str) -> str:
        try:
            folder = safe_path(self.workspace, arg) if arg else self.workspace.resolve()
        except ValueError as exc:
            return str(exc)
        if not folder.is_dir():
            return "No such folder."
        lines = []
        for entry in sorted(folder.iterdir())[:MAX_LIST]:
            lines.append(("[dir] " if entry.is_dir() else "") + entry.name)
        return "\n".join(lines) or "(empty)"

    def _get(self, arg: str) -> list[tuple[str, object]]:
        try:
            target = safe_path(self.workspace, arg)
        except ValueError as exc:
            return [("text", str(exc))]
        if not target.is_file():
            return [("text", "No such file.")]
        if target.stat().st_size > MAX_SEND_BYTES:
            return [("text", "File is too big for Telegram (45 MB max).")]
        return [("file", target)]


# ---- the real actions (Windows) and the Telegram plumbing ----

def _powershell(script: str, timeout: int = 20) -> str:
    out = subprocess.run(
        ["powershell", "-NoProfile", "-NonInteractive", "-Command", script],
        capture_output=True, text=True, timeout=timeout,
    )
    return out.stdout.strip()


def real_action(kind: str, arg: str) -> str:
    if kind == "status":
        battery = _powershell("(Get-CimInstance Win32_Battery | Select-Object -First 1).EstimatedChargeRemaining") or "no battery"
        return f"{os.environ.get('COMPUTERNAME', 'PC')} | {time.strftime('%d %b %H:%M')} | battery: {battery}"
    if kind == "screenshot":
        out = Path(tempfile.gettempdir()) / f"veer-shot-{uuid.uuid4().hex[:8]}.png"
        _powershell(
            "Add-Type -AssemblyName System.Windows.Forms,System.Drawing;"
            "$b=[System.Windows.Forms.SystemInformation]::VirtualScreen;"
            "$bmp=New-Object System.Drawing.Bitmap $b.Width,$b.Height;"
            "$g=[System.Drawing.Graphics]::FromImage($bmp);"
            "$g.CopyFromScreen($b.Left,$b.Top,0,0,$bmp.Size);"
            f"$bmp.Save('{out}',[System.Drawing.Imaging.ImageFormat]::Png)"
        )
        return str(out) if out.exists() else ""
    if kind == "open":
        os.startfile(arg)  # type: ignore[attr-defined]  # validated http(s) URL only
        return ""
    if kind == "app":
        subprocess.Popen([arg])
        return ""
    if kind == "volume":
        key = {"up": 175, "down": 174, "mute": 173}[arg]
        _powershell(f"(New-Object -ComObject WScript.Shell).SendKeys([char]{key})")
        return ""
    if kind == "lock":
        subprocess.run(["rundll32.exe", "user32.dll,LockWorkStation"], timeout=10)
        return ""
    if kind == "shutdown":
        subprocess.run(["shutdown", "/s", "/t", "10"], timeout=10)
        return ""
    if kind == "restart":
        subprocess.run(["shutdown", "/r", "/t", "10"], timeout=10)
        return ""
    raise ValueError(kind)


class Bot:
    def __init__(self, token: str):
        self.base = f"https://api.telegram.org/bot{token}"

    def call(self, method: str, **params) -> dict:
        data = urllib.parse.urlencode(params).encode()
        with urllib.request.urlopen(urllib.request.Request(f"{self.base}/{method}", data=data), timeout=60) as r:
            return json.loads(r.read())

    def send_text(self, chat: int, text: str) -> None:
        self.call("sendMessage", chat_id=chat, text=text[:4000])

    def send_file(self, chat: int, path: Path) -> None:
        boundary = uuid.uuid4().hex
        is_png = path.suffix.lower() == ".png"
        method, field_name = ("sendPhoto", "photo") if is_png else ("sendDocument", "document")
        body = b"".join([
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"chat_id\"\r\n\r\n{chat}\r\n".encode(),
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"{field_name}\"; filename=\"{path.name}\"\r\n"
            "Content-Type: application/octet-stream\r\n\r\n".encode(),
            path.read_bytes(), f"\r\n--{boundary}--\r\n".encode(),
        ])
        req = urllib.request.Request(f"{self.base}/{method}", data=body,
                                     headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
        urllib.request.urlopen(req, timeout=120).read()


def main() -> None:
    app_dir = default_app_dir()
    config = Config.load(app_dir)
    if config is None:
        token = input("Telegram bot token (from @BotFather): ").strip()
        if ":" not in token:
            sys.exit("That does not look like a bot token.")
        config = Config(token)
        config.save(app_dir)
    workspace = app_dir / "workspace"
    workspace.mkdir(parents=True, exist_ok=True)
    controller = Controller(config, workspace, real_action)
    bot = Bot(config.token)
    if config.chat_id is None:
        print(f"Pairing: in Telegram, send your bot this message:  /pair {controller.pair_code}")
    else:
        print("Paired chat found. Listening. Press Ctrl+C to stop.")
    offset = 0
    while True:
        try:
            result = bot.call("getUpdates", offset=offset, timeout=30)
            for update in result.get("result", []):
                offset = update["update_id"] + 1
                msg = update.get("message") or {}
                chat = (msg.get("chat") or {}).get("id")
                text = msg.get("text")
                if chat is None or not text:
                    continue
                was_unpaired = config.chat_id is None
                for kind, value in controller.handle(chat, text):
                    if kind == "text":
                        bot.send_text(chat, str(value))
                    else:
                        bot.send_file(chat, Path(str(value)))
                if was_unpaired and config.chat_id is not None:
                    config.save(app_dir)
        except KeyboardInterrupt:
            break
        except Exception as exc:  # network blips: wait and try again
            print("error:", type(exc).__name__)
            time.sleep(5)


if __name__ == "__main__":
    main()
