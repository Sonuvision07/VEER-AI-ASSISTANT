"""Web helpers for the VEER PC agent: read a page as text and fill a form WITHOUT submitting it.

Pure functions (testable) plus one optional Playwright step. Nothing here logs in, pays, or presses Submit.
"""
from __future__ import annotations

import ipaddress
import json
import re
import socket
import urllib.parse
import urllib.request
from html.parser import HTMLParser

MAX_PAGE_BYTES = 1_500_000
BLOCKED_TYPES = {"password", "hidden", "file", "submit", "button", "image", "reset", "checkbox", "radio"}
SENSITIVE = re.compile(r"pass|pwd|otp|pin|cvv|cvc|card|ccnum|aadhaar|aadhar|pan|ssn|secret|token|captcha|iban|account", re.I)


def public_https(url: str) -> bool:
    """https only, and the host must resolve to public addresses (no localhost, LAN or metadata IPs)."""
    try:
        parts = urllib.parse.urlsplit(url)
        if parts.scheme != "https" or not parts.hostname or parts.username or parts.password or len(url) > 2000:
            return False
        for info in socket.getaddrinfo(parts.hostname, parts.port or 443, proto=socket.IPPROTO_TCP):
            ip = ipaddress.ip_address(info[4][0])
            if not ip.is_global:
                return False
        return True
    except (ValueError, OSError):
        return False


class _Text(HTMLParser):
    SKIP = {"script", "style", "noscript", "svg", "head"}

    def __init__(self):
        super().__init__()
        self.out: list[str] = []
        self.skip = 0

    def handle_starttag(self, tag, attrs):
        if tag in self.SKIP:
            self.skip += 1
        elif tag in ("p", "br", "li", "div", "tr", "h1", "h2", "h3", "h4"):
            self.out.append("\n")

    def handle_endtag(self, tag):
        if tag in self.SKIP and self.skip:
            self.skip -= 1

    def handle_data(self, data):
        if not self.skip and data.strip():
            self.out.append(data.strip() + " ")


def html_to_text(html: str, limit: int = 6000) -> str:
    p = _Text()
    p.feed(html)
    text = re.sub(r"[ \t]+", " ", "".join(p.out))
    return re.sub(r"\n\s*\n+", "\n", text).strip()[:limit]


class _Fields(HTMLParser):
    def __init__(self):
        super().__init__()
        self.fields: list[dict] = []

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "input":
            kind = (a.get("type") or "text").lower()
            if kind in BLOCKED_TYPES:
                return
        elif tag not in ("textarea", "select"):
            return
        key = a.get("name") or a.get("id")
        if not key or SENSITIVE.search(key) or SENSITIVE.search(a.get("autocomplete", "")):
            return
        label = a.get("aria-label") or a.get("placeholder") or key
        self.fields.append({"key": key[:60], "label": label[:80], "kind": tag if tag != "input" else (a.get("type") or "text").lower()})


def form_fields(html: str) -> list[dict]:
    """Safe, plain fields only: no passwords, card numbers, OTPs, hidden or file inputs."""
    p = _Fields()
    p.feed(html)
    seen, out = set(), []
    for f in p.fields:
        if f["key"] not in seen:
            seen.add(f["key"])
            out.append(f)
    return out[:30]


def fill_prompt(fields: list[dict], request: str) -> str:
    return (
        "A user wants a web form filled. Fields (key, label, kind): " + json.dumps(fields, ensure_ascii=False) +
        "\nUser's words: " + request[:800] +
        "\nAnswer ONLY with a JSON object mapping field key to the value to type. Include only fields the user's words give a value for; "
        "never invent personal data, never guess. Leave out anything not stated."
    )


def parse_fill(text: str, fields: list[dict]) -> dict:
    """Keeps only known field keys with short plain string values."""
    m = re.search(r"\{.*\}", text, re.S)
    if not m:
        return {}
    try:
        raw = json.loads(m.group(0))
    except ValueError:
        return {}
    keys = {f["key"] for f in fields}
    return {k: str(v)[:300] for k, v in raw.items() if k in keys and isinstance(v, (str, int, float)) and str(v).strip()}


def fetch_html(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 VEER-PC"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return r.read(MAX_PAGE_BYTES).decode("utf-8", "replace")


def fill_in_browser(url: str, values: dict) -> str:
    """Opens a visible browser, types the values and STOPS. The user reviews and presses Submit themselves."""
    try:
        from playwright.sync_api import sync_playwright
    except ImportError:
        return "ERR: Playwright is not installed. On the PC run: pip install playwright   then: playwright install chromium"
    pw = sync_playwright().start()
    browser = pw.chromium.launch(headless=False)
    page = browser.new_page()
    page.goto(url, timeout=30000)
    done = []
    for key, value in values.items():
        loc = page.locator(f'[name="{key}"], [id="{key}"]').first
        try:
            loc.fill(value, timeout=3000)
            done.append(key)
        except Exception:
            pass
    return f"Filled {len(done)} of {len(values)} field(s) and left the page open. Check it and press Submit yourself."
