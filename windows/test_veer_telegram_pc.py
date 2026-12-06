import tempfile
import unittest
from pathlib import Path

from veer_telegram_pc import (Config, Controller, build_docx, build_xlsx, clean_sheet_name, extract_json,
                              parse_command, safe_inbox_name, valid_url)


class Fake:
    def __init__(self):
        self.calls = []

    def __call__(self, kind, arg):
        self.calls.append((kind, arg))
        return "shot.png" if kind == "screenshot" else "ok"


def make(chat=42, now=None):
    tmp = tempfile.TemporaryDirectory()
    ws = Path(tmp.name)
    (ws / "a.txt").write_text("hi")
    (ws / "sub").mkdir()
    fake = Fake()
    clock = [1000.0]
    c = Controller(Config("1:abc", chat), ws, fake, clock=lambda: clock[0])
    return tmp, c, fake, clock


class TelegramPcTest(unittest.TestCase):
    def test_parse(self):
        self.assertEqual(parse_command("/Open@MyBot https://x.com"), ("open", "https://x.com"))
        self.assertEqual(parse_command("hello"), ("", ""))
        self.assertEqual(parse_command("/lock"), ("lock", ""))

    def test_urls(self):
        self.assertTrue(valid_url("https://youtube.com/watch?v=1"))
        self.assertFalse(valid_url("file:///c:/windows"))
        self.assertFalse(valid_url("javascript:alert(1)"))
        self.assertFalse(valid_url("https://user:pw@x.com"))
        self.assertFalse(valid_url("https://x.com/a b"))

    def test_strangers_get_nothing(self):
        tmp, c, fake, _ = make()
        self.assertEqual(c.handle(999, "/shutdown"), [])
        self.assertEqual(c.handle(999, "/lock"), [])
        self.assertEqual(fake.calls, [])
        tmp.cleanup()

    def test_pairing(self):
        tmp, c, fake, _ = make(chat=None)
        self.assertEqual(c.handle(7, "/lock"), [])
        self.assertEqual(c.handle(7, "/pair 000000"), [])
        self.assertIn("Paired", c.handle(7, "/pair " + c.pair_code)[0][1])
        self.assertEqual(c.config.chat_id, 7)
        self.assertEqual(c.handle(8, "/pair " + c.pair_code), [])
        tmp.cleanup()

    def test_open_and_app_allowlist(self):
        tmp, c, fake, _ = make()
        c.handle(42, "/open file:///c:/x")
        c.handle(42, "/open https://youtube.com")
        c.handle(42, "/app powershell")
        c.handle(42, "/app notepad")
        self.assertEqual(fake.calls, [("open", "https://youtube.com"), ("app", "notepad.exe")])
        tmp.cleanup()

    def test_shutdown_needs_confirm_in_time(self):
        tmp, c, fake, clock = make()
        c.handle(42, "/shutdown")
        self.assertEqual(fake.calls, [])
        c.handle(42, "/confirm")
        self.assertEqual(fake.calls, [("shutdown", "")])
        c.handle(42, "/restart")
        clock[0] += 61
        self.assertIn("Nothing", c.handle(42, "/confirm")[0][1])
        c.handle(42, "/shutdown")
        c.handle(42, "/cancel")
        c.handle(42, "/confirm")
        self.assertEqual(fake.calls, [("shutdown", "")])
        tmp.cleanup()

    def test_files_stay_in_workspace(self):
        tmp, c, fake, _ = make()
        self.assertIn("a.txt", c.handle(42, "/files")[0][1])
        self.assertEqual(c.handle(42, "/get a.txt")[0][0], "file")
        for bad in ("../x", "C:\\Windows\\win.ini", "/etc/passwd", "sub/../../x"):
            self.assertEqual(c.handle(42, "/get " + bad)[0][0], "text")
        tmp.cleanup()

    def test_screenshot_and_volume(self):
        tmp, c, fake, _ = make()
        self.assertEqual(c.handle(42, "/screenshot")[0][0], "file")
        c.handle(42, "/volume loud")
        c.handle(42, "/volume mute")
        self.assertEqual(fake.calls, [("screenshot", ""), ("volume", "mute")])
        tmp.cleanup()

    def test_run_is_off_by_default_and_needs_confirm(self):
        tmp, c, fake, _ = make()
        self.assertIn("off", c.handle(42, "/run dir")[0][1])
        c.config.allow_run = True
        self.assertIn("Send /confirm", c.handle(42, "/run Get-Date")[0][1])
        self.assertEqual(fake.calls, [])
        self.assertEqual(c.handle(42, "/confirm")[0][1], "ok")
        self.assertEqual(fake.calls, [("run", "Get-Date")])
        self.assertIn("Nothing", c.handle(42, "/confirm")[0][1])
        self.assertEqual(c.handle(999, "/run dir"), [])
        tmp.cleanup()

    def test_office_commands_need_key_and_text(self):
        tmp, c, fake, _ = make()
        self.assertIn("gemini_key", c.handle(42, "/excel budget")[0][1])
        c.config.gemini_key = "k"
        self.assertIn("Tell me", c.handle(42, "/word")[0][1])
        self.assertEqual(c.handle(42, "/excel budget")[0], ("file", Path("ok")))
        self.assertEqual(fake.calls, [("excel", "budget")])
        tmp.cleanup()

    def test_extract_json(self):
        self.assertEqual(extract_json('```json\n{"a": 1}\n```'), {"a": 1})
        self.assertIsNone(extract_json("no json here"))
        self.assertIsNone(extract_json("{broken"))

    def test_names(self):
        self.assertEqual(clean_sheet_name("a/b:c", set()), "abc")
        used = set()
        self.assertEqual(clean_sheet_name("Data", used), "Data")
        self.assertEqual(clean_sheet_name("data", used), "data_2")
        self.assertEqual(safe_inbox_name("   "), "file")
        self.assertNotIn("\\", safe_inbox_name("a\\b/c.txt"))
        self.assertNotIn("/", safe_inbox_name("a\\b/c.txt"))

    def test_build_files(self):
        try:
            import docx  # noqa: F401
            import openpyxl
        except ImportError:
            self.skipTest("openpyxl / python-docx not installed")
        with tempfile.TemporaryDirectory() as d:
            x = Path(d) / "a.xlsx"
            build_xlsx({"sheets": [{"name": "Budget", "rows": [["Item", "Cost"], ["Rent", 100], ["Total", "=SUM(B2:B2)"]]}]}, x)
            ws = openpyxl.load_workbook(x)["Budget"]
            self.assertEqual(ws["B3"].value, "=SUM(B2:B2)")
            w = Path(d) / "a.docx"
            build_docx({"title": "T", "blocks": [{"h": "H"}, {"p": "P"}, {"bullets": ["a"]}, {"table": [["x", "y"]]}]}, w)
            self.assertTrue(w.stat().st_size > 1000)
            with self.assertRaises(ValueError):
                build_xlsx({"sheets": []}, x)
            with self.assertRaises(ValueError):
                build_docx({}, w)


if __name__ == "__main__":
    unittest.main()
