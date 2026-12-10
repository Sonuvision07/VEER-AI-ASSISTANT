"""PC health: is the local AI server up, is there disk and GPU headroom, and (only if you turned it on) bring a crashed local Ollama back.

Rules that never bend:
- It restarts only a server on THIS computer (127.0.0.1 / localhost). A remote server is watched, never touched.
- It restarts only Ollama, with at most 3 tries per hour and a growing wait between tries.
- It does not read or change telegram.json's token, paired chat, approvals or any permission. Restarting is its only action.
"""
from __future__ import annotations

import os
import shutil
import subprocess
import time
import urllib.parse
import urllib.request

LOCAL_HOSTS = {"127.0.0.1", "localhost", "::1"}


def is_local(url: str) -> bool:
    try:
        return (urllib.parse.urlparse(url).hostname or "") in LOCAL_HOSTS
    except ValueError:
        return False


def http_ok(url: str, timeout: float = 4.0) -> tuple[bool, float, str]:
    """(answered, seconds, error). Any HTTP answer below 500 means the server process is alive."""
    t0 = time.time()
    try:
        with urllib.request.urlopen(url, timeout=timeout) as r:
            r.read(256)
            return True, time.time() - t0, ""
    except urllib.error.HTTPError as e:
        return e.code < 500, time.time() - t0, f"HTTP {e.code}"
    except Exception as e:  # refused, timeout, DNS...
        return False, time.time() - t0, type(e).__name__


def start_ollama() -> bool:
    exe = shutil.which("ollama")
    if not exe:
        return False
    flags = 0x00000008 | 0x00000200 if os.name == "nt" else 0  # DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP
    try:
        subprocess.Popen([exe, "serve"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL, creationflags=flags)
        return True
    except OSError:
        return False


def disk_free_gb(path: str = ".") -> float:
    return shutil.disk_usage(path).free / 1e9


def gpu_temp_c() -> int | None:
    exe = shutil.which("nvidia-smi")
    if not exe:
        return None
    try:
        out = subprocess.run([exe, "--query-gpu=temperature.gpu", "--format=csv,noheader,nounits"], capture_output=True, text=True, timeout=8).stdout
        return max(int(x) for x in out.split() if x.isdigit())
    except (OSError, subprocess.SubprocessError, ValueError):
        return None


class Watchdog:
    FAIL_THRESHOLD = 3          # failed checks in a row before a restart is tried
    MAX_RESTARTS_PER_HOUR = 3
    BASE_WAIT = 60              # seconds; doubles with every try inside the hour

    def __init__(self, url: str = "http://127.0.0.1:11434", enabled: bool = False, check=http_ok, start=start_ollama, clock=time.time):
        self.url = url.rstrip("/")
        self.enabled = enabled
        self.check = check
        self.start = start
        self.clock = clock
        self.failures = 0
        self.restarts: list[float] = []
        self.last_ok: float | None = None
        self.last_latency = 0.0
        self.last_error = ""

    def tick(self) -> str:
        """One check. Returns a message when something happened, else ''."""
        ok, took, err = self.check(self.url + "/api/tags")
        now = self.clock()
        self.last_latency, self.last_error = took, err
        if ok:
            back = self.failures >= self.FAIL_THRESHOLD
            self.failures = 0
            self.last_ok = now
            return "The local AI server is answering again." if back else ""
        self.failures += 1
        if self.failures < self.FAIL_THRESHOLD:
            return ""
        if not self.enabled:
            return f"The AI server at {self.url} is not answering ({err}). Auto-restart is off."
        if not is_local(self.url):
            return f"The AI server at {self.url} is not answering ({err}). It is not on this computer, so it is only watched, not restarted."
        self.restarts = [t for t in self.restarts if now - t < 3600]
        if len(self.restarts) >= self.MAX_RESTARTS_PER_HOUR:
            return "The local AI server keeps failing; it was restarted 3 times this hour, so I stopped. Look at it by hand."
        wait = self.BASE_WAIT * (2 ** max(0, len(self.restarts) - 1))  # 60 s after the first try, 120 s after the second
        if self.restarts and now - self.restarts[-1] < wait:
            return ""
        self.restarts.append(now)
        started = self.start()
        return "The local AI server was not answering, so I started Ollama again." if started else "The local AI server is down and Ollama could not be started (is it installed and on PATH?)."

    def report(self, disk=disk_free_gb, gpu=gpu_temp_c) -> str:
        lines = []
        ok, took, err = self.check(self.url + "/api/tags")
        lines.append(f"AI server {self.url}: " + (f"answering in {took * 1000:.0f} ms" if ok else f"NOT answering ({err})") + (" [watched only: not on this computer]" if not is_local(self.url) else ""))
        lines.append("Auto-restart: " + ("on" if self.enabled else "off (set \"watchdog\": {\"enabled\": true} in telegram.json)") + f"; restarts this hour: {len([t for t in self.restarts if self.clock() - t < 3600])}")
        try:
            free = disk()
            lines.append(f"Disk free: {free:.1f} GB" + (" (LOW)" if free < 5 else ""))
        except OSError:
            lines.append("Disk: could not be read")
        temp = gpu()
        lines.append("GPU temperature: " + ("n/a (no NVIDIA GPU found)" if temp is None else f"{temp} C" + (" (HOT)" if temp >= 85 else "")))
        return "\n".join(lines)
