# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

"""Builds static/index.html: the entry page of the static architecture site.

Usage: python3 -I bin/portal.py <workspace.json> <docs dir> <output index.html> [svg-ids.json]

The Structurizr static export renders the diagrams only, not the documentation,
so this page carries the documentation (docs/*.md) and an index of the views
read from the JSON export. Offline: no external script, font or style.
"""
import html
import json
import re
import sys
from datetime import date
from pathlib import Path

KIND = {
    "systemContextViews": "System context",
    "containerViews": "Container",
    "componentViews": "Component",
    "dynamicViews": "Dynamic (sequence)",
    "deploymentViews": "Deployment",
    "customViews": "Custom",
}


def inline(text):
    text = html.escape(text, quote=False)
    text = re.sub(r"`([^`]+)`", r"<code>\1</code>", text)
    text = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", text)
    return text


def markdown(md, image_link):
    """Converts the subset of Markdown used in docs/: headings, paragraphs, tables, images."""
    out, para, table = [], [], []

    def flush():
        if para:
            out.append("<p>" + inline(" ".join(para)) + "</p>")
            para.clear()
        if table:
            rows = [r for r in table if not re.fullmatch(r"\|[\s:|-]+\|", r)]
            cells = [[c.strip() for c in r.strip("|").split("|")] for r in rows]
            head = "".join(f"<th>{inline(c)}</th>" for c in cells[0])
            body = "".join("<tr>" + "".join(f"<td>{inline(c)}</td>" for c in r) + "</tr>" for r in cells[1:])
            out.append(f"<table><thead><tr>{head}</tr></thead><tbody>{body}</tbody></table>")
            table.clear()

    for line in md.splitlines():
        if line.startswith("|"):
            if para:
                flush()
            table.append(line)
            continue
        if table:
            flush()
        m = re.match(r"(#{1,6}) (.*)", line)
        img = re.match(r"!\[([^\]]*)\]\(img/([^)]+)\.png\)", line)
        if m:
            flush()
            level = min(len(m.group(1)) + 1, 6)
            anchor = re.sub(r"[^a-z0-9]+", "-", m.group(2).lower()).strip("-")
            out.append(f'<h{level} id="{anchor}">{inline(m.group(2))}</h{level}>')
        elif img:
            flush()
            src = image_link(img.group(2))
            alt = html.escape(img.group(1))
            out.append(f'<figure><a href="{src}" target="_blank"><img src="{src}" alt="{alt}"></a>'
                       f"<figcaption>{alt}. Click to open full size.</figcaption></figure>")
        elif not line.strip():
            flush()
        else:
            para.append(line.strip())
    flush()
    return "\n".join(out)


def svg_link(ids, key, root):
    """Relative link from static/ to the specmgr svg document of a view, if it exists."""
    doc = ids.get(key)
    if not doc:
        return ""
    found = sorted(root.glob(f"docs/svg/en/{doc[:2]}/{doc}-*.svg"))
    if not found:
        return ""
    rel = Path("../../../../..") / found[0].relative_to(root)
    return rel.as_posix()


def views_table(workspace, ids, root):
    rows = []
    for kind, label in KIND.items():
        for v in workspace["views"].get(kind, []):
            key = v["key"]
            vp = v.get("properties", {}).get("viewpoint", "")
            desc = v.get("description", "")
            feat = ' <span class="feat">feat-1</span>' if "Feat-1" in desc else ""
            static = f'<a href="{svg_link(ids, key, root)}" target="_blank" title="specmgr svg {ids.get(key, "")}">SVG</a>'
            if kind == "dynamicViews":
                seq = key + "-sequence"
                static += f' · <a href="{svg_link(ids, seq, root)}" target="_blank" title="specmgr svg {ids.get(seq, "")}">Sequence</a>'
            rows.append(
                f'<tr><td><a href="diagrams/index.html?introduction=false#{key}"><code>{key}</code></a>{feat}</td>'
                f"<td>{label}</td><td>{html.escape(vp)}</td><td>{html.escape(desc)}</td>"
                f"<td>{static}</td></tr>")
    return ("<table><thead><tr><th>View (interactive)</th><th>Kind</th><th>Viewpoint</th>"
            "<th>Description</th><th>Image (specmgr svg)</th></tr></thead><tbody>" + "".join(rows) + "</tbody></table>")


STYLE = """
body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;color:#222;line-height:1.5}
header{background:#08427B;color:#fff;padding:1rem 2rem}
header h1{margin:0;font-size:1.5rem}
header p{margin:.25rem 0 0;opacity:.85}
nav{background:#1168BD;padding:.5rem 2rem;position:sticky;top:0}
nav a{color:#fff;margin-right:1.5rem;text-decoration:none;font-weight:600}
main{max-width:1200px;margin:0 auto;padding:1rem 2rem 4rem}
table{border-collapse:collapse;width:100%;margin:1rem 0;font-size:.92rem}
th,td{border:1px solid #ccc;padding:.35rem .5rem;text-align:left;vertical-align:top}
th{background:#f0f4f8}
code{background:#f3f3f3;padding:0 .2rem;border-radius:3px}
figure{margin:1rem 0;border:1px solid #ddd;padding:.5rem}
figure img{max-width:100%;height:auto}
figcaption{font-size:.85rem;color:#555}
.feat{background:#C0392B;color:#fff;border-radius:3px;padding:0 .3rem;font-size:.75rem}
.cta{display:inline-block;background:#438DD5;color:#fff;padding:.5rem 1rem;border-radius:4px;text-decoration:none}
"""


def main(workspace_json, docs_dir, out_file, ids_file=None):
    workspace = json.loads(Path(workspace_json).read_text())
    ids = json.loads(Path(ids_file).read_text()) if ids_file and Path(ids_file).exists() else {}
    root = Path(out_file).resolve().parents[5]
    docs = sorted(Path(docs_dir).glob("*.md"))
    sections = "\n".join(markdown(p.read_text(), lambda name: svg_link(ids, name, root)) for p in docs)
    title = html.escape(workspace.get("name", "Architecture"))
    desc = html.escape(workspace.get("description", ""))
    page = f"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>{title}</title><style>{STYLE}</style></head>
<body>
<header><h1>{title}</h1><p>{desc}</p><p>Built {date.today().isoformat()} from <code>workspace.dsl</code> and <code>site.dsl</code>.</p></header>
<nav><a href="diagrams/index.html">Diagrams</a><a href="#views">Views</a><a href="#overview">Overview</a><a href="#code-level-c4-level-4">Code level</a></nav>
<main>
<p><a class="cta" href="diagrams/index.html">Open the interactive diagrams</a>
Double-click an element to zoom into its container or component view. Elements with a link open their source file.</p>
<h2 id="views">Views</h2>
{views_table(workspace, ids, root)}
{sections}
</main></body></html>
"""
    Path(out_file).write_text(page)


if __name__ == "__main__":
    main(*sys.argv[1:5])
