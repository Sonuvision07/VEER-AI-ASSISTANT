import unittest
from unittest import mock

import veer_web


class WebTest(unittest.TestCase):
    def test_public_https_blocks_private_and_http(self):
        self.assertFalse(veer_web.public_https("http://example.com"))
        self.assertFalse(veer_web.public_https("https://user:pw@example.com"))
        self.assertFalse(veer_web.public_https("https://localhost/x"))
        self.assertFalse(veer_web.public_https("https://127.0.0.1/"))
        self.assertFalse(veer_web.public_https("https://169.254.169.254/latest"))
        self.assertFalse(veer_web.public_https("https://192.168.1.1/"))
        fake = [(2, 1, 6, "", ("93.184.216.34", 443))]
        with mock.patch("socket.getaddrinfo", return_value=fake):
            self.assertTrue(veer_web.public_https("https://example.com/a"))

    def test_text_skips_scripts(self):
        t = veer_web.html_to_text("<html><head><title>x</title></head><body><script>bad()</script><h1>Hello</h1><p>World here</p></body></html>")
        self.assertIn("Hello", t)
        self.assertIn("World here", t)
        self.assertNotIn("bad", t)

    def test_fields_skip_sensitive(self):
        html = ('<form><input name="fullname" placeholder="Your name"><input type="password" name="pw">'
                '<input name="card_number"><input type="hidden" name="csrf"><input type="email" name="email">'
                '<input name="otp"><textarea name="msg"></textarea><input type="submit" name="go"><input name="fullname"></form>')
        keys = [f["key"] for f in veer_web.form_fields(html)]
        self.assertEqual(keys, ["fullname", "email", "msg"])

    def test_parse_fill_keeps_only_known_fields(self):
        fields = [{"key": "fullname", "label": "n", "kind": "text"}, {"key": "city", "label": "c", "kind": "text"}]
        out = veer_web.parse_fill('Sure: {"fullname": "Ravi", "city": "", "password": "x", "extra": "y"}', fields)
        self.assertEqual(out, {"fullname": "Ravi"})
        self.assertEqual(veer_web.parse_fill("no json", fields), {})

    def test_prompt_forbids_guessing(self):
        self.assertIn("never invent", veer_web.fill_prompt([], "name Ravi"))


if __name__ == "__main__":
    unittest.main()
