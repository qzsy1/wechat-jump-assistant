from __future__ import annotations

import hashlib
import secrets
import sys
from pathlib import Path

from docx import Document
from docx.enum.table import WD_CELL_VERTICAL_ALIGNMENT, WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Inches, Pt, RGBColor


ROOT = Path(__file__).resolve().parent
PRIVATE = ROOT / "private"
TUTORIAL = ROOT.parent / "教程"
DOCX_PATH = TUTORIAL / "跳一跳助手_激活码清单_100条.docx"
ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
BLUE = "2E74B5"
INK = "0B2545"
MUTED = "5F6B7A"
FILL = "E8EEF5"


def code() -> str:
    groups = ["".join(secrets.choice(ALPHABET) for _ in range(5)) for _ in range(4)]
    return "JUMP-" + "-".join(groups)


def font(run, size=10, bold=False, color=INK):
    run.font.name = "Calibri"
    run.font.size = Pt(size)
    run.font.bold = bold
    run.font.color.rgb = RGBColor.from_string(color)
    rpr = run._element.get_or_add_rPr()
    rfonts = rpr.rFonts
    if rfonts is None:
        rfonts = OxmlElement("w:rFonts")
        rpr.insert(0, rfonts)
    rfonts.set(qn("w:ascii"), "Calibri")
    rfonts.set(qn("w:hAnsi"), "Calibri")
    rfonts.set(qn("w:eastAsia"), "Microsoft YaHei")


def set_cell(cell, width_dxa, fill=None):
    cell.vertical_alignment = WD_CELL_VERTICAL_ALIGNMENT.CENTER
    tc_pr = cell._tc.get_or_add_tcPr()
    tc_w = tc_pr.first_child_found_in("w:tcW")
    tc_w.set(qn("w:type"), "dxa")
    tc_w.set(qn("w:w"), str(width_dxa))
    mar = OxmlElement("w:tcMar")
    for side, value in (("top", 70), ("bottom", 70), ("start", 120), ("end", 120)):
        node = OxmlElement(f"w:{side}")
        node.set(qn("w:w"), str(value))
        node.set(qn("w:type"), "dxa")
        mar.append(node)
    tc_pr.append(mar)
    if fill:
        shd = OxmlElement("w:shd")
        shd.set(qn("w:fill"), fill)
        tc_pr.append(shd)


def set_table_geometry(table, widths):
    table.alignment = WD_TABLE_ALIGNMENT.LEFT
    table.autofit = False
    pr = table._tbl.tblPr
    layout = OxmlElement("w:tblLayout")
    layout.set(qn("w:type"), "fixed")
    pr.append(layout)
    width = pr.first_child_found_in("w:tblW")
    width.set(qn("w:type"), "dxa")
    width.set(qn("w:w"), str(sum(widths)))
    indent = OxmlElement("w:tblInd")
    indent.set(qn("w:type"), "dxa")
    indent.set(qn("w:w"), "120")
    pr.append(indent)
    grid = table._tbl.tblGrid
    for child in list(grid):
        grid.remove(child)
    for item in widths:
        col = OxmlElement("w:gridCol")
        col.set(qn("w:w"), str(item))
        grid.append(col)
    for row in table.rows:
        for index, cell in enumerate(row.cells):
            set_cell(cell, widths[index])


def add_page_number(paragraph):
    start = paragraph.add_run("第 ")
    font(start, 9, color=MUTED)
    for kind, text in (("begin", None), (None, " PAGE "), ("end", None)):
        run = paragraph.add_run()
        if kind:
            node = OxmlElement("w:fldChar")
            node.set(qn("w:fldCharType"), kind)
        else:
            node = OxmlElement("w:instrText")
            node.set(qn("xml:space"), "preserve")
            node.text = text
        run._r.append(node)
    end = paragraph.add_run(" 页")
    font(end, 9, color=MUTED)


def build_word(codes):
    document = Document()
    section = document.sections[0]
    section.page_width = Inches(8.5)
    section.page_height = Inches(11)
    section.top_margin = Inches(1)
    section.bottom_margin = Inches(1)
    section.left_margin = Inches(1)
    section.right_margin = Inches(1)
    section.header_distance = Inches(0.492)
    section.footer_distance = Inches(0.492)

    normal = document.styles["Normal"]
    normal.font.name = "Calibri"
    normal.font.size = Pt(10)
    normal._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    normal.paragraph_format.space_after = Pt(5)
    normal.paragraph_format.line_spacing = 1.15

    header = section.header.paragraphs[0]
    header_run = header.add_run("跳一跳助手 · 激活码管理")
    font(header_run, 9, color=MUTED)
    footer = section.footer.paragraphs[0]
    footer.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    add_page_number(footer)

    title = document.add_paragraph()
    title.paragraph_format.space_before = Pt(10)
    title.paragraph_format.space_after = Pt(4)
    run = title.add_run("100 条一次性激活码")
    font(run, 23, bold=True)
    subtitle = document.add_paragraph()
    subtitle.paragraph_format.space_after = Pt(12)
    run = subtitle.add_run("跳一跳助手 · Cloudflare 设备绑定版")
    font(run, 12, color=BLUE)

    note = document.add_table(rows=1, cols=1)
    set_table_geometry(note, [9360])
    cell = note.cell(0, 0)
    set_cell(cell, 9360, FILL)
    paragraph = cell.paragraphs[0]
    paragraph.paragraph_format.space_after = Pt(2)
    run = paragraph.add_run("保密提示")
    font(run, 10.5, bold=True, color=BLUE)
    paragraph = cell.add_paragraph()
    paragraph.paragraph_format.space_after = Pt(2)
    run = paragraph.add_run("每个激活码只能绑定一台设备。请按序号发放并自行记录；不要公开、转发或上传本清单。服务器只保存激活码哈希，不保存这些明文。")
    font(run, 9.5)

    document.add_paragraph().paragraph_format.space_after = Pt(2)
    pages = ((0, 40), (40, 40), (80, 20))
    for page_index, (start, count) in enumerate(pages):
        if page_index:
            document.add_page_break()
        heading = document.add_paragraph()
        heading.paragraph_format.space_before = Pt(2)
        heading.paragraph_format.space_after = Pt(7)
        run = heading.add_run(f"激活码 {start + 1:03d}–{start + count:03d}")
        font(run, 14, bold=True, color=BLUE)

        half = count // 2
        table = document.add_table(rows=half + 1, cols=4)
        set_table_geometry(table, [660, 4020, 660, 4020])
        headers = ("序号", "激活码", "序号", "激活码")
        for index, value in enumerate(headers):
            cell = table.rows[0].cells[index]
            set_cell(cell, (660, 4020, 660, 4020)[index], FILL)
            p = cell.paragraphs[0]
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p.paragraph_format.space_after = Pt(0)
            run = p.add_run(value)
            font(run, 9.5, bold=True)
        header_pr = table.rows[0]._tr.get_or_add_trPr()
        repeat = OxmlElement("w:tblHeader")
        repeat.set(qn("w:val"), "true")
        header_pr.append(repeat)

        for row_index in range(half):
            left = start + row_index
            right = start + half + row_index
            values = (f"{left + 1:03d}", codes[left], f"{right + 1:03d}", codes[right])
            for column, value in enumerate(values):
                p = table.rows[row_index + 1].cells[column].paragraphs[0]
                p.alignment = WD_ALIGN_PARAGRAPH.CENTER if column % 2 == 0 else WD_ALIGN_PARAGRAPH.LEFT
                p.paragraph_format.space_before = Pt(0)
                p.paragraph_format.space_after = Pt(0)
                run = p.add_run(value)
                font(run, 8.7 if column % 2 else 9)

    document.core_properties.title = "跳一跳助手一次性激活码清单"
    document.core_properties.subject = "Cloudflare 设备绑定激活码，共100条"
    document.core_properties.author = "Codex"
    TUTORIAL.mkdir(parents=True, exist_ok=True)
    document.save(DOCX_PATH)


def main():
    PRIVATE.mkdir(parents=True, exist_ok=True)
    if len(sys.argv) == 2 and sys.argv[1] == "--word-only":
        source = PRIVATE / "activation_codes.txt"
        if not source.exists():
            raise SystemExit("activation_codes.txt does not exist")
        codes = [line.split("\t", 1)[1].strip() for line in source.read_text(encoding="utf-8").splitlines()]
        if len(codes) != 100:
            raise SystemExit("Expected exactly 100 activation codes")
        build_word(codes)
        print(DOCX_PATH)
        return
    protected = [
        PRIVATE / "activation_codes.txt",
        PRIVATE / "activation_codes.sql",
        PRIVATE / "code_pepper.txt",
        DOCX_PATH,
    ]
    if any(path.exists() for path in protected):
        raise SystemExit("Activation assets already exist; refusing to regenerate.")

    codes = []
    while len(codes) < 100:
        candidate = code()
        if candidate not in codes:
            codes.append(candidate)
    pepper = secrets.token_hex(32)

    (PRIVATE / "activation_codes.txt").write_text(
        "\n".join(f"{index:03d}\t{value}" for index, value in enumerate(codes, 1)) + "\n",
        encoding="utf-8",
    )
    (PRIVATE / "code_pepper.txt").write_text(pepper + "\n", encoding="ascii")
    sql_rows = []
    for index, value in enumerate(codes, 1):
        digest = hashlib.sha256(f"{pepper}:{value}".encode("utf-8")).hexdigest()
        sql_rows.append(f"('{digest}', {index})")
    sql = (
        "INSERT OR IGNORE INTO activation_codes (code_hash, serial) VALUES\n"
        + ",\n".join(sql_rows)
        + ";\n"
    )
    (PRIVATE / "activation_codes.sql").write_text(sql, encoding="utf-8")
    build_word(codes)
    print(DOCX_PATH)


if __name__ == "__main__":
    main()
