"""Stores the rendered images as specmgr svg documents (docs/svg/en/<xx>/<uuid>-<slug>.svg).

Usage, from the repository root, with the specmgr package on the path:
    uvx --from 'biz-dfch-specmgr[mcp,similarity]' python -I <arch>/bin/adopt_svgs.py <arch>

For each view of the JSON export (out/site.json), for each dynamic view also its
UML sequence diagram, and for each code-level class diagram, the script adds a
root <title> and <desc> (viewpoint, related decisions as `DEC <uuid>`), and
calls specmgr's adopt_svg: a new document the first time, the same id on every
later run (svg-ids.json keeps the mapping). The rendered files are not changed.
"""
import json
import re
import sys
from pathlib import Path
from xml.sax.saxutils import escape

from biz.dfch.specmgr.svg.tools.adopt_svg import adopt_svg

# Decisions of the code-level diagrams (they are not Structurizr views).
CODE = {
    "code-antivirus-policy": ("Code level: antivirus policy and scanner abstraction (FEAT feat-1)",
                              ["50cb5fb3-3a0d-4a24-92a1-a7237c3da791", "0d3666b3-7545-4762-9ece-2277af259692"]),
    "code-icap-client": ("Code level: the ICAP client (FEAT feat-1)",
                         ["8dcb4b20-ea4b-4404-b265-b8b6ea7de618"]),
    "code-session-model": ("Code level: the session domain model",
                           ["3f1cd951-ecbd-4ccf-a2f4-ac55a55ca3dc"]),
}
KINDS = ["systemContextViews", "containerViews", "componentViews", "dynamicViews",
         "deploymentViews", "customViews"]


def with_title_desc(svg: str, title: str, desc: str) -> str:
    """Inserts a root title and desc as the first children of the root svg element."""
    if re.search(r"<svg\b[^>]*>\s*<title>", svg):
        raise ValueError("the rendered file already has a root title")
    end = svg.index(">", svg.index("<svg")) + 1
    return svg[:end] + f"<title>{escape(title)}</title><desc>{escape(desc)}</desc>" + svg[end:]


def describe(what: str, viewpoint: str, decisions: list[str]) -> str:
    text = f"{what} Generated from the GE-Televerse architecture model (.specmgr/feat/feat-1-icap-antivirus/arch/workspace.dsl)."
    if viewpoint:
        text += f" Viewpoint: {viewpoint}."
    if decisions:
        text += " Related decisions: " + "; ".join(f"DEC {d}" for d in decisions) + "."
    return text


def main(arch: Path) -> None:
    ids_file = arch / "svg-ids.json"
    ids = json.loads(ids_file.read_text()) if ids_file.exists() else {}
    work = arch / "out" / "svg-adopt"
    work.mkdir(parents=True, exist_ok=True)
    workspace = json.loads((arch / "out" / "site.json").read_text())

    items = []  # (key, source file, title, desc)
    for kind in KINDS:
        for v in workspace["views"].get(kind, []):
            key, props = v["key"], v.get("properties", {})
            decs = [d for d in props.get("decisions", "").split(",") if d]
            vp = props.get("viewpoint", "")
            title = f"{key}: {v.get('description', key)}"
            items.append((key, arch / "out" / "svg" / f"{key}.svg", title,
                          describe(f"C4 view {key} ({v.get('description', '')})", vp, decs)))
            if kind == "dynamicViews":
                items.append((f"{key}-sequence", arch / "out" / "sequence" / f"{key}.svg",
                              f"{key} as a UML sequence diagram",
                              describe(f"Dynamic view {key} drawn as a UML sequence diagram.", vp, decs)))
    for key, (title, decs) in CODE.items():
        items.append((key, arch / "out" / "code" / f"{key}.svg", title,
                      describe(f"{title}, UML class diagram (C4 Level 4).", "VP05", decs)))

    failed = 0
    for key, src, title, desc in items:
        tmp = work / f"{key}.svg"
        tmp.write_text(with_title_desc(src.read_text(encoding="utf-8"), title, desc), encoding="utf-8")
        result = adopt_svg(str(tmp.resolve()), title=None, id=ids.get(key))
        data = result.model_dump() if hasattr(result, "model_dump") else result
        if data.get("valid") is False:
            failed += 1
            print(f"FAIL {key}: {data.get('errors')}")
            continue
        doc_id = data["frontmatter"]["id"] if "frontmatter" in data else data["id"]
        ids[key] = doc_id
        print(f"ok   {key} -> {doc_id}")
    ids_file.write_text(json.dumps(dict(sorted(ids.items())), indent=2) + "\n")
    if failed:
        sys.exit(1)


if __name__ == "__main__":
    main(Path(sys.argv[1]).resolve())
