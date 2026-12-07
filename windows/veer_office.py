"""Editing EXISTING Excel and Word files for the VEER PC agent.

The AI only answers with a short list of fixed edit steps (set a cell, replace a word, ...). This
file applies those steps to a COPY of the original, so the original is never changed. Needs
`pip install openpyxl python-docx` (imported only when used).
"""
from __future__ import annotations

import json
from pathlib import Path

MAX_OPS = 200
MAX_CELLS = 1500
MAX_PARAS = 400
MAX_BYTES = 10 * 1024 * 1024
MAX_TEXT = 2000


def find_file(workspace: Path, name: str, exts: tuple) -> Path | None:
    """A file in the VEER workspace by name ("inbox/sales.xlsx", "sales.xlsx") or "latest"; None if absent."""
    from veer_pc_agent import safe_path

    name = (name or "").strip().strip('"')
    root = workspace.resolve()
    if name.lower() == "latest":
        found = [p for sub in ("inbox", "made") if (root / sub).is_dir() for p in (root / sub).iterdir()
                 if p.is_file() and p.suffix.lower() in exts]
        return max(found, key=lambda p: p.stat().st_mtime) if found else None
    for candidate in (name, f"inbox/{name}", f"made/{name}"):
        try:
            target = safe_path(workspace, candidate)
        except ValueError:
            continue
        if target.is_file() and target.suffix.lower() in exts and target.stat().st_size <= MAX_BYTES:
            return target
    return None


def _short(value, limit: int = 60) -> str:
    text = str(value).replace("\n", " ")
    return text if len(text) <= limit else text[:limit] + "..."


def describe_xlsx(path: Path) -> str:
    from openpyxl import load_workbook

    wb = load_workbook(path)
    lines, cells = [], 0
    for ws in wb.worksheets[:8]:
        lines.append(f"Sheet '{ws.title}' ({ws.max_row} rows, {ws.max_column} columns)")
        for row in ws.iter_rows(min_row=1, max_row=min(ws.max_row, 80)):
            for cell in row:
                if cell.value is None or cells >= MAX_CELLS:
                    continue
                cells += 1
                lines.append(f"{cell.coordinate}={_short(cell.value)}")
    return "\n".join(lines)


def describe_docx(path: Path) -> str:
    from docx import Document

    doc = Document(str(path))
    lines = []
    for i, p in enumerate(doc.paragraphs[:MAX_PARAS], start=1):
        lines.append(f"[{i}] ({p.style.name}) {_short(p.text, 200)}" if p.text.strip() else f"[{i}] (blank)")
    for t, table in enumerate(doc.tables[:10], start=1):
        lines.append(f"Table {t}: {len(table.rows)} rows x {len(table.columns)} columns")
        for r, row in enumerate(table.rows[:30], start=1):
            lines.append(f"  row {r}: " + " | ".join(_short(c.text, 40) for c in row.cells))
    return "\n".join(lines)


XLSX_EDIT = (
    "You edit an existing Excel workbook. Answer with ONLY JSON, no other text: "
    '{"ops":[...]} using only these steps: '
    '{"op":"set","sheet":"Sheet1","cell":"B7","value":123 or "text" or "=SUM(B2:B6)"}, '
    '{"op":"append_row","sheet":"Sheet1","values":["a",1]}, '
    '{"op":"delete_row","sheet":"Sheet1","row":5}, '
    '{"op":"add_sheet","name":"New","rows":[["Header"],["x"]]}. '
    "Use real Excel formulas starting with = for calculations. Change only what the request needs. "
    "The workbook now (cell=value):\n"
)
DOCX_EDIT = (
    "You edit an existing Word document. Answer with ONLY JSON, no other text: "
    '{"ops":[...]} using only these steps (paragraph numbers are the [n] shown, tables and rows start at 1): '
    '{"op":"replace","find":"old words","replace":"new words"}, '
    '{"op":"set_paragraph","index":3,"text":"new text"}, '
    '{"op":"insert_after","index":3,"text":"new paragraph","style":"normal|heading|bullet"}, '
    '{"op":"delete_paragraph","index":3}, '
    '{"op":"append_paragraph","text":"at the end"}, '
    '{"op":"set_cell","table":1,"row":2,"col":3,"text":"x"}, '
    '{"op":"add_table_row","table":1,"values":["a","b"]}. '
    "Change only what the request needs. The document now:\n"
)


def edit_prompt(kind: str, description: str, request: str) -> str:
    return (XLSX_EDIT if kind == "excel" else DOCX_EDIT) + description[:30000] + "\n\nRequest: " + request


def parse_ops(text: str):
    """The list of steps from a model reply (it may be wrapped in ``` fences), or None."""
    if not isinstance(text, str):
        return None
    start, end = text.find("{"), text.rfind("}")
    if start < 0 or end <= start:
        return None
    try:
        data = json.loads(text[start:end + 1])
    except ValueError:
        return None
    ops = data.get("ops") if isinstance(data, dict) else None
    if not isinstance(ops, list):
        return None
    return [op for op in ops[:MAX_OPS] if isinstance(op, dict)]


def _cell_value(value):
    if value is None or isinstance(value, (bool, int, float)):
        return value
    return str(value)[:MAX_TEXT]


def apply_xlsx(src: Path, dst: Path, ops: list) -> list[str]:
    """Applies [ops] to a copy saved as [dst]. Returns one line per change (and per skipped step)."""
    from openpyxl import load_workbook
    from openpyxl.utils.cell import coordinate_from_string

    wb = load_workbook(src)
    changes: list[str] = []

    def sheet_of(op):
        name = str(op.get("sheet") or "").strip().lower()
        if not name:
            return wb.worksheets[0]
        for ws in wb.worksheets:
            if ws.title.lower() == name:
                return ws
        return None

    for op in ops:
        kind = op.get("op")
        try:
            if kind == "set":
                ws = sheet_of(op)
                col, row = coordinate_from_string(str(op.get("cell", "")).upper())
                if ws is None or row > 100000:
                    raise ValueError("no such sheet or cell")
                ws[f"{col}{row}"] = _cell_value(op.get("value"))
                changes.append(f"{ws.title}!{col}{row} = {_short(op.get('value'))}")
            elif kind == "append_row":
                ws = sheet_of(op)
                values = op.get("values")
                if ws is None or not isinstance(values, list):
                    raise ValueError("bad row")
                ws.append([_cell_value(v) for v in values[:50]])
                changes.append(f"{ws.title}: added row {ws.max_row}")
            elif kind == "delete_row":
                ws = sheet_of(op)
                row = int(op.get("row"))
                if ws is None or row < 1 or row > ws.max_row:
                    raise ValueError("no such row")
                ws.delete_rows(row)
                changes.append(f"{ws.title}: deleted row {row} (formulas are not shifted)")
            elif kind == "add_sheet":
                title = "".join(ch for ch in str(op.get("name", "Sheet")) if ch not in "[]:*?/\\").strip()[:31] or "Sheet"
                if title.lower() in [w.title.lower() for w in wb.worksheets]:
                    raise ValueError("sheet exists")
                ws = wb.create_sheet(title)
                for r in list(op.get("rows") or [])[:2000]:
                    ws.append([_cell_value(v) for v in list(r)[:50]])
                changes.append(f"added sheet {title}")
            else:
                raise ValueError("unknown step")
        except Exception:  # one bad step (bad cell name, wrong type...) must not stop the others
            changes.append(f"(skipped a step: {_short(json.dumps(op, ensure_ascii=False), 80)})")
    if not any(not c.startswith("(skipped") for c in changes):
        return changes
    wb.save(dst)
    return changes


def _all_paragraphs(doc):
    yield from doc.paragraphs
    for table in doc.tables:
        for row in table.rows:
            for cell in row.cells:
                yield from cell.paragraphs


def _replace_in(paragraph, find: str, new: str) -> int:
    count = 0
    for run in paragraph.runs:
        if find in run.text:
            count += run.text.count(find)
            run.text = run.text.replace(find, new)
    if count == 0 and find in paragraph.text and paragraph.runs:
        # The words are split over several runs: keep the first run's look for the whole line.
        count = paragraph.text.count(find)
        text = paragraph.text.replace(find, new)
        paragraph.runs[0].text = text
        for run in paragraph.runs[1:]:
            run.text = ""
    return count


def apply_docx(src: Path, dst: Path, ops: list) -> list[str]:
    from docx import Document
    from docx.oxml import OxmlElement
    from docx.text.paragraph import Paragraph

    doc = Document(str(src))
    paras = list(doc.paragraphs)[:MAX_PARAS]
    tables = list(doc.tables)
    changes: list[str] = []
    for op in ops:
        kind = op.get("op")
        try:
            if kind == "replace":
                find, new = str(op.get("find", "")), str(op.get("replace", ""))[:MAX_TEXT]
                if not find:
                    raise ValueError("nothing to find")
                n = sum(_replace_in(p, find, new) for p in _all_paragraphs(doc))
                if n == 0:
                    raise ValueError("not found")
                changes.append(f"replaced '{_short(find, 30)}' with '{_short(new, 30)}' ({n}x)")
            elif kind == "set_paragraph":
                p = paras[int(op["index"]) - 1]
                text = str(op.get("text", ""))[:MAX_TEXT]
                if p.runs:
                    p.runs[0].text = text
                    for run in p.runs[1:]:
                        run.text = ""
                else:
                    p.add_run(text)
                changes.append(f"paragraph {op['index']} changed")
            elif kind == "insert_after":
                p = paras[int(op["index"]) - 1]
                new_p = OxmlElement("w:p")
                p._p.addnext(new_p)
                para = Paragraph(new_p, p._parent)
                para.add_run(str(op.get("text", ""))[:MAX_TEXT])
                style = {"heading": "Heading 1", "bullet": "List Bullet"}.get(str(op.get("style", "")).lower())
                if style:
                    try:
                        para.style = style
                    except KeyError:
                        pass
                changes.append(f"added a paragraph after {op['index']}")
            elif kind == "delete_paragraph":
                p = paras[int(op["index"]) - 1]
                p._p.getparent().remove(p._p)
                changes.append(f"deleted paragraph {op['index']}")
            elif kind == "append_paragraph":
                doc.add_paragraph(str(op.get("text", ""))[:MAX_TEXT])
                changes.append("added a paragraph at the end")
            elif kind == "set_cell":
                cell = tables[int(op["table"]) - 1].cell(int(op["row"]) - 1, int(op["col"]) - 1)
                cell.text = str(op.get("text", ""))[:MAX_TEXT]
                changes.append(f"table {op['table']} row {op['row']} col {op['col']} changed")
            elif kind == "add_table_row":
                table = tables[int(op["table"]) - 1]
                row = table.add_row()
                for i, value in enumerate(list(op.get("values") or [])[:len(row.cells)]):
                    row.cells[i].text = str(value)[:MAX_TEXT]
                changes.append(f"table {op['table']}: added a row")
            else:
                raise ValueError("unknown step")
        except (ValueError, TypeError, KeyError, IndexError):
            changes.append(f"(skipped a step: {_short(json.dumps(op, ensure_ascii=False), 80)})")
    if not any(not c.startswith("(skipped") for c in changes):
        return changes
    doc.save(str(dst))
    return changes
