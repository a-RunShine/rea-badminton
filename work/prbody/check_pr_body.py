#!/usr/bin/env python3
"""校验 PR 正文是否符合三段模板：## Summary、## Evidence、## Merge Danger。

三段按顺序出现，每段非空；## Merge Danger 段须含 **Door:** 和 **Blast Radius:**。
只读，不依赖项目构建和第三方包。

用法：python3 -I work/prbody/check_pr_body.py [正文文件]
  不带参数时从 stdin 读取；--help 打印帮助并退出 0。

退出码：
  0  符合模板
  1  缺少标题、顺序错误、段落为空或缺少 Door / Blast Radius
  2  用法错误或读取输入失败
"""

import re
import sys

REQUIRED_SECTIONS = ("Summary", "Evidence", "Merge Danger")
FENCE = re.compile(r"^\s{0,3}(`{3,}|~{3,})")
H2 = re.compile(r"^##\s+(.*?)\s*$")
TRAILING_HASHES = re.compile(r"\s+#+\s*$")
HTML_COMMENT = re.compile(r"<!--[\s\S]*?-->")
DOOR = re.compile(r"\*\*Door[:：]\*\*", re.IGNORECASE)
BLAST = re.compile(r"\*\*Blast Radius[:：]\*\*", re.IGNORECASE)


def strip_html_comments(text):
    return HTML_COMMENT.sub("", text)


def collect_headings(lines):
    headings = []
    fence = None
    for i, line in enumerate(lines):
        f = FENCE.match(line)
        if f:
            marker = f.group(1)
            if not fence:
                fence = marker
            elif marker[0] == fence[0] and len(marker) >= len(fence):
                fence = None
            continue
        if fence:
            continue
        m = H2.match(line)
        if m:
            text = TRAILING_HASHES.sub("", m.group(1)).strip()
            headings.append({"text": text, "line": i + 1, "index": i})
    return headings


def check_pr_body(body):
    text = str(body or "").replace("\r\n", "\n").replace("\r", "\n")
    lines = text.split("\n")
    headings = collect_headings(lines)
    issues = []

    by_name = {}
    for name in REQUIRED_SECTIONS:
        found = [h for h in headings if h["text"] == name]
        if not found:
            other = ["## " + h["text"] for h in headings if h["text"] not in REQUIRED_SECTIONS]
            hint = "（发现非模板标题：%s）" % "、".join(other) if other else ""
            issues.append({
                "code": "missing-heading",
                "section": name,
                "message": "缺少标题 ## %s%s" % (name, hint),
            })
        else:
            by_name[name] = found[0]

    present = [name for name in REQUIRED_SECTIONS if name in by_name]
    ordered = sorted(present, key=lambda n: by_name[n]["index"])
    if ordered != present:
        issues.append({
            "code": "heading-order",
            "message": "标题顺序错误：应为 %s，实际为 %s" % (
                " → ".join("## " + n for n in REQUIRED_SECTIONS),
                " → ".join("## " + n for n in ordered),
            ),
        })

    for name in present:
        heading = by_name[name]
        next_heading = next((h for h in headings if h["index"] > heading["index"]), None)
        end = next_heading["index"] if next_heading else len(lines)
        section_text = "\n".join(lines[heading["index"] + 1:end])
        if not strip_html_comments(section_text).strip():
            issues.append({
                "code": "empty-section",
                "section": name,
                "message": "段落 ## %s 为空，需写实质内容" % name,
            })
            continue
        if name == "Merge Danger":
            if not DOOR.search(section_text):
                issues.append({
                    "code": "missing-door",
                    "section": name,
                    "message": "段落 ## Merge Danger 缺少 **Door:**",
                })
            if not BLAST.search(section_text):
                issues.append({
                    "code": "missing-blast-radius",
                    "section": name,
                    "message": "段落 ## Merge Danger 缺少 **Blast Radius:**",
                })

    return {"ok": not issues, "issues": issues, "headings": headings}


USAGE = """用法: python3 -I work/prbody/check_pr_body.py [正文文件]

校验 PR 正文模板：## Summary、## Evidence、## Merge Danger 按顺序出现，
每段非空，且 ## Merge Danger 含 **Door:** 和 **Blast Radius:**。
不带正文文件时从 stdin 读取；--help 打印本帮助并退出 0。

退出码:
  0  符合模板
  1  缺少标题、顺序错误、段落为空或缺少 Door / Blast Radius
  2  用法错误或读取输入失败
"""


def main(argv):
    if argv and argv[0] in ("--help", "-h"):
        sys.stdout.write(USAGE)
        return 0

    if len(argv) > 1:
        sys.stderr.write("错误：只接受一个正文文件参数。\n" + USAGE)
        return 2
    try:
        if argv:
            with open(argv[0], "r", encoding="utf-8") as f:
                body = f.read()
        else:
            body = sys.stdin.read()
    except (OSError, UnicodeDecodeError) as err:
        sys.stderr.write("错误：读取 PR 正文失败：%s\n" % err)
        return 2

    result = check_pr_body(body)
    if not result["ok"]:
        for issue in result["issues"]:
            sys.stderr.write("错误：%s\n" % issue["message"])
        sys.stderr.write(
            "PR 正文模板检查未通过（共 %d 项），模板：## Summary / ## Evidence / ## Merge Danger，"
            "Merge Danger 内写 **Door:** 和 **Blast Radius:**。\n" % len(result["issues"])
        )
        return 1

    sys.stdout.write(
        "PR 正文模板检查通过：## Summary / ## Evidence / ## Merge Danger 齐全、顺序正确且非空，"
        "Merge Danger 含 **Door:** 和 **Blast Radius:**。\n"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
