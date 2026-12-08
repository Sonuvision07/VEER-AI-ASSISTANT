import tempfile
import unittest
from pathlib import Path

import veer_mail
from veer_telegram_pc import (Config, Controller, build_docx, build_xlsx, clean_sheet_name, extract_json,
                              organize_apply, organize_folder, organize_plan, parse_command, safe_inbox_name,
                              strip_fence, valid_url)


class Fake:
    def __init__(self):
        self.calls = []

    def __call__(self, kind, arg):
        self.calls.append((kind, arg))
        if kind in ("mail_draft",) and hasattr(self, "answer"):
            return self.answer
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

    def test_find_stays_inside_and_needs_two_letters(self):
        tmp, c, fake, _ = make()
        self.assertEqual(c.handle(42, "/find a.t")[0][1], "a.txt")
        self.assertIn("Nothing", c.handle(42, "/find zzzz")[0][1])
        self.assertIn("part of", c.handle(42, "/find a")[0][1])
        tmp.cleanup()

    def test_organize_needs_confirm_and_never_deletes(self):
        tmp, c, fake, _ = make()
        inbox = Path(tmp.name) / "inbox"
        inbox.mkdir()
        (inbox / "a.pdf").write_text("1")
        (inbox / "b.xlsx").write_text("2")
        (inbox / "c.xyz").write_text("3")
        (inbox / "keep").mkdir()
        self.assertEqual(organize_folder("A.PNG"), "Images")
        self.assertEqual(len(organize_plan(inbox)), 3)
        self.assertIn("Move 3", c.handle(42, "/organize")[0][1])
        self.assertTrue((inbox / "a.pdf").exists())
        self.assertIn("Moved 3", c.handle(42, "/confirm")[0][1])
        self.assertTrue((inbox / "Documents" / "a.pdf").exists())
        self.assertTrue((inbox / "Other" / "c.xyz").exists())
        (inbox / "a.pdf").write_text("new")
        organize_apply(inbox)
        self.assertEqual((inbox / "Documents" / "a.pdf").read_text(), "1")
        self.assertTrue((inbox / "Documents" / "a-1.pdf").exists())
        tmp.cleanup()

    def test_code_writes_a_file_but_never_runs(self):
        tmp, c, fake, _ = make()
        self.assertIn("gemini_key", c.handle(42, "/code sort files")[0][1])
        c.config.gemini_key = "k"
        fake_path = Path(tmp.name) / "s.py"
        self.assertEqual(c.handle(42, "/code sort files")[0][0], "file")
        self.assertEqual(fake.calls[-1][0], "code")
        self.assertEqual(strip_fence("```python\nprint(1)\n```"), "print(1)")
        tmp.cleanup()

    def test_page_and_fillform_checks(self):
        tmp, c, fake, _ = make()
        c.config.gemini_key = "k"
        self.assertIn("public https", c.handle(42, "/page http://x.com")[0][1])
        self.assertIn("public https", c.handle(42, "/page https://localhost/")[0][1])
        self.assertIn("Use /fillform", c.handle(42, "/fillform https://example.com")[0][1])
        tmp.cleanup()

    def test_fillform_needs_confirm_and_runs_nothing_before(self):
        import veer_telegram_pc as m
        tmp, c, fake, _ = make()
        c.config.gemini_key = "k"
        c.do = lambda kind, arg: (fake.calls.append((kind, arg)) or ('{"fullname": "Ravi"}' if kind == "form_plan" else "ok"))
        with __import__("unittest.mock").mock.patch.object(m.veer_web, "public_https", return_value=True):
            out = c.handle(42, "/fillform https://example.com/f | name Ravi")[0][1]
        self.assertIn("fullname: Ravi", out)
        self.assertIn("NOT submit", out)
        self.assertNotIn("form_fill", [k for k, _ in fake.calls])
        c.handle(42, "/confirm")
        self.assertEqual(fake.calls[-1][0], "form_fill")
        tmp.cleanup()

    def test_notes_roundtrip(self):
        tmp, c, fake, _ = make()
        self.assertEqual(c.handle(42, "/notes")[0][1], "No notes yet.")
        c.handle(42, "/note buy milk\nand eggs")
        c.handle(42, "/note second")
        out = c.handle(42, "/notes")[0][1]
        self.assertIn("buy milk and eggs", out)
        self.assertEqual(len(out.splitlines()), 2)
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

    def test_mail_flow_needs_confirm(self):
        tmp, c, fake, _ = make()
        self.assertIn("Mail is off", c.handle(42, "/mail")[0][1])
        c.config.mail = {"address": "a@b.co", "app_password": "x"}
        draft = veer_mail.dumps(veer_mail.draft_new("x@y.com", "Hi", "Hello"))
        fake.answer = draft
        shown = c.handle(42, "/send x@y.com | Hi | Hello")[0][1]
        self.assertIn("To: x@y.com", shown)
        self.assertNotIn(("mail_send", draft), fake.calls)
        c.handle(42, "/confirm")
        self.assertIn(("mail_send", draft), fake.calls)
        self.assertEqual(c.handle(999, "/mail"), [])
        tmp.cleanup()

    def test_mail_bad_input_and_ai_needs_key(self):
        tmp, c, fake, _ = make()
        c.config.mail = {"address": "a@b.co", "app_password": "x"}
        self.assertIn("Use /send", c.handle(42, "/send x@y.com | only two")[0][1])
        self.assertIn("gemini_key", c.handle(42, "/sendai x@y.com | say hi")[0][1])
        self.assertIn("Use /reply", c.handle(42, "/reply abc hello")[0][1])
        tmp.cleanup()

    def test_digest_needs_key_and_mail(self):
        tmp, c, fake, _ = make()
        self.assertIn("Mail is off", c.handle(42, "/digest")[0][1])
        c.config.mail = {"address": "a@b.co", "app_password": "x"}
        self.assertIn("gemini_key", c.handle(42, "/digest")[0][1])
        c.config.gemini_key = "k"
        self.assertEqual(c.handle(42, "/digest")[0][1], "ok")
        self.assertEqual(fake.calls, [("mail_digest", "")])
        self.assertEqual(c.handle(999, "/digest"), [])
        self.assertIn("untrusted", veer_mail.digest_prompt("1. x"))
        tmp.cleanup()

    def test_mail_rules(self):
        orig = {"from": "Raj <raj@x.com>", "reply_to": "Raj <raj@x.com>", "subject": "Meeting", "message_id": "<1@x>", "references": "", "body": "hi"}
        d = veer_mail.draft_reply(orig, "Okay, 5pm.")
        self.assertEqual((d["to"], d["subject"], d["in_reply_to"]), ("raj@x.com", "Re: Meeting", "<1@x>"))
        self.assertEqual(veer_mail.draft_reply({**orig, "subject": "Re: Meeting"}, "ok")["subject"], "Re: Meeting")
        with self.assertRaises(veer_mail.MailError):
            veer_mail.draft_new("not-an-email", "s", "b")
        with self.assertRaises(veer_mail.MailError):
            veer_mail.draft_new("a@b.co", "  ", "b")
        with self.assertRaises(veer_mail.MailError):
            veer_mail.draft_new("a@b.co,b@c.co,c@d.co,d@e.co,e@f.co,f@g.co", "s", "b")
        msg = veer_mail.build_message(veer_mail.draft_new("a@b.co", "Line1\r\nBcc: evil@x.com", "b"), "me@x.com")
        self.assertNotIn("\n", msg["Subject"])
        self.assertIsNone(msg["Bcc"])

    def test_parse_message(self):
        raw = b"From: A <a@b.co>\r\nSubject: =?utf-8?B?SGVsbG8=?=\r\nMessage-ID: <9@b>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nBody here"
        m = veer_mail.parse_message("7", raw)
        self.assertEqual((m["subject"], m["body"], m["uid"]), ("Hello", "Body here", "7"))


if __name__ == "__main__":
    unittest.main()
