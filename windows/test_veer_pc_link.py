import json
import tempfile
import threading
import unittest
from pathlib import Path

from veer_pc_link import link_handle, new_token
from veer_telegram_pc import Config, Controller


class Fake:
    def __init__(self, shot):
        self.shot = shot
        self.calls = []

    def __call__(self, kind, arg):
        self.calls.append((kind, arg))
        return str(self.shot) if kind == "screenshot" else "ok"


class LinkTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        ws = Path(self.tmp.name)
        self.shot = ws / "s.png"
        self.shot.write_bytes(b"\x89PNGdata")
        self.fake = Fake(self.shot)
        self.c = Controller(Config("1:abc", 42), ws, self.fake)
        self.lock = threading.Lock()
        self.token = new_token()

    def tearDown(self):
        self.tmp.cleanup()

    def call(self, text, auth=None, body=None):
        raw = body if body is not None else json.dumps({"text": text}).encode()
        return link_handle(self.c, self.lock, self.token, "Bearer " + self.token if auth is None else auth, raw)

    def test_needs_the_token(self):
        self.assertEqual(self.call("/lock", auth="Bearer wrong")[0], 401)
        self.assertEqual(self.call("/lock", auth="")[0], 401)
        self.assertEqual(self.fake.calls, [])

    def test_runs_a_command(self):
        status, data = self.call("/lock")
        self.assertEqual(status, 200)
        self.assertEqual(data["replies"][0]["text"], "PC locked.")
        self.assertEqual(self.fake.calls, [("lock", "")])

    def test_files_come_back_as_base64(self):
        status, data = self.call("/screenshot")
        self.assertEqual(data["replies"][0]["type"], "file")
        self.assertEqual(data["replies"][0]["name"], "s.png")

    def test_shutdown_still_needs_confirm(self):
        status, data = self.call("/shutdown")
        self.assertIn("/confirm", data["replies"][0]["text"])
        self.assertEqual(self.fake.calls, [])
        self.call("/confirm")
        self.assertEqual(self.fake.calls, [("shutdown", "")])

    def test_bad_requests(self):
        self.assertEqual(self.call("hello")[0], 400)
        self.assertEqual(self.call("", body=b"{nope")[0], 400)
        self.assertEqual(self.call("", body=b"x" * 5000)[0], 413)
        self.c.config.chat_id = None
        self.assertEqual(self.call("/lock")[0], 409)


if __name__ == "__main__":
    unittest.main()
