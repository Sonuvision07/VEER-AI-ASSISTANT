import tempfile
import unittest
from pathlib import Path

from openpyxl import Workbook, load_workbook
from docx import Document

import veer_office
from veer_telegram_pc import Config, Controller


class OfficeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.ws = Path(self.tmp.name)
        (self.ws / "inbox").mkdir()
        wb = Workbook()
        sheet = wb.active
        sheet.title = "Sales"
        sheet.append(["Item", "Amount"])
        sheet.append(["Tea", 10])
        sheet.append(["Chai", 20])
        wb.save(self.ws / "inbox" / "sales.xlsx")
        doc = Document()
        doc.add_paragraph("Dear Sir, date 1 Dec")
        doc.add_paragraph("Body line")
        table = doc.add_table(rows=2, cols=2)
        table.cell(0, 0).text = "A"
        doc.save(self.ws / "inbox" / "letter.docx")

    def tearDown(self):
        self.tmp.cleanup()

    def test_find_file(self):
        self.assertEqual(veer_office.find_file(self.ws, "sales.xlsx", (".xlsx",)), (self.ws / "inbox" / "sales.xlsx").resolve())
        self.assertIsNotNone(veer_office.find_file(self.ws, "latest", (".docx",)))
        self.assertIsNone(veer_office.find_file(self.ws, "sales.xlsx", (".docx",)))
        self.assertIsNone(veer_office.find_file(self.ws, "../x.xlsx", (".xlsx",)))
        self.assertIsNone(veer_office.find_file(self.ws, "C:\\a.xlsx", (".xlsx",)))

    def test_parse_ops(self):
        self.assertEqual(veer_office.parse_ops('```json\n{"ops":[{"op":"set"},5]}\n```'), [{"op": "set"}])
        self.assertIsNone(veer_office.parse_ops("sorry"))
        self.assertIsNone(veer_office.parse_ops('{"ops":"x"}'))

    def test_excel_edit_makes_a_copy(self):
        src = self.ws / "inbox" / "sales.xlsx"
        before = src.read_bytes()
        out = self.ws / "out.xlsx"
        text = veer_office.describe_xlsx(src)
        self.assertIn("B3=20", text)
        changes = veer_office.apply_xlsx(src, out, [
            {"op": "append_row", "sheet": "sales", "values": ["Total", "=SUM(B2:B3)"]},
            {"op": "set", "cell": "A1", "value": "Product"},
            {"op": "set", "sheet": "Nope", "cell": "A1", "value": "x"},
            {"op": "set", "cell": "ZZZ", "value": "x"},
            {"op": "add_sheet", "name": "Notes", "rows": [["hi"]]},
        ])
        self.assertEqual(src.read_bytes(), before)
        wb = load_workbook(out)
        self.assertEqual(wb["Sales"]["A4"].value, "Total")
        self.assertEqual(wb["Sales"]["B4"].value, "=SUM(B2:B3)")
        self.assertEqual(wb["Sales"]["A1"].value, "Product")
        self.assertIn("Notes", wb.sheetnames)
        self.assertEqual(sum(c.startswith("(skipped") for c in changes), 2)

    def test_nothing_applied_saves_nothing(self):
        out = self.ws / "none.xlsx"
        veer_office.apply_xlsx(self.ws / "inbox" / "sales.xlsx", out, [{"op": "bogus"}])
        self.assertFalse(out.exists())

    def test_word_edit(self):
        src = self.ws / "inbox" / "letter.docx"
        out = self.ws / "out.docx"
        self.assertIn("[1]", veer_office.describe_docx(src))
        changes = veer_office.apply_docx(src, out, [
            {"op": "replace", "find": "1 Dec", "replace": "15 Dec"},
            {"op": "insert_after", "index": 2, "text": "P.S. thanks", "style": "bullet"},
            {"op": "append_paragraph", "text": "End"},
            {"op": "set_cell", "table": 1, "row": 2, "col": 2, "text": "Z"},
            {"op": "delete_paragraph", "index": 99},
            {"op": "replace", "find": "missing", "replace": "x"},
        ])
        doc = Document(str(out))
        texts = [p.text for p in doc.paragraphs]
        self.assertEqual(texts[0], "Dear Sir, date 15 Dec")
        self.assertEqual(texts[2], "P.S. thanks")
        self.assertEqual(texts[-1], "End")
        self.assertEqual(doc.tables[0].cell(1, 1).text, "Z")
        self.assertEqual(sum(c.startswith("(skipped") for c in changes), 2)

    def test_controller_command(self):
        calls = []

        def do(kind, arg):
            calls.append((kind, arg))
            return '{"path": "made/x.xlsx", "summary": "B4 = 5"}'

        c = Controller(Config("1:abc", 42, gemini_key="k"), self.ws, do)
        self.assertIn("Use /editexcel", c.handle(42, "/editexcel sales.xlsx")[0][1])
        self.assertIn("No .xlsx", c.handle(42, "/editexcel nothing.xlsx | add row")[0][1])
        replies = c.handle(42, "/editexcel sales.xlsx | add a total")
        self.assertEqual(replies[0], ("file", Path("made/x.xlsx")))
        self.assertIn("COPY", replies[1][1])
        self.assertEqual(calls[0][0], "edit_excel")
        self.assertIn("inbox/sales.xlsx", calls[0][1])
        self.assertEqual(c.handle(999, "/editexcel sales.xlsx | x"), [])
        off = Controller(Config("1:abc", 42), self.ws, do)
        self.assertIn("gemini_key", off.handle(42, "/editword letter.docx | x")[0][1])


if __name__ == "__main__":
    unittest.main()
