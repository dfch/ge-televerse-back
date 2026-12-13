#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 100.120 -- known vulnerabilities of the SBOM components, from the OSV database
#
# Host:    any (Python 3, standard library only). Who: agent or owner.
# Effect:  READ ONLY. Sends the package URLs (public Maven coordinates of an open source project) of ${WORK}/bom.json
#          to https://api.osv.dev (querybatch, then one GET per vulnerability for details). Stand-in for upstream's
#          Nexus IQ, which only runs inside the State's network. (The OSV-Scanner image was not used: the local
#          Docker login for ghcr.io is refused, and the API gives the same data.)
# Inputs:  argv[1] = work folder (default: from env.sh), argv[2] = output Markdown (default: stdout).
# Outputs: Markdown table of vulnerable components; ${WORK}/osv.json with the raw results.
# Usage:   python3 -I bin/100-120-01-osv-query.py [WORK] [OUT.md]
import json, pathlib, subprocess, sys, urllib.request

def env(name):
    here = pathlib.Path(__file__).resolve().parent
    return subprocess.run(["bash", "-c", f'source "{here}/env.sh"; echo "${name}"'],
                          capture_output=True, text=True, check=True).stdout.strip()

def post(url, body):
    req = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)

def get(url):
    with urllib.request.urlopen(url, timeout=60) as r:
        return json.load(r)

work = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else env("WORK"))
bom = json.loads((work / "bom.json").read_text())
purls = sorted({c["purl"].split("?")[0] for c in bom.get("components", []) if c.get("purl")})
hits = {}
for i in range(0, len(purls), 500):
    chunk = purls[i:i + 500]
    res = post("https://api.osv.dev/v1/querybatch", {"queries": [{"package": {"purl": p}} for p in chunk]})
    for p, r in zip(chunk, res["results"]):
        if r.get("vulns"):
            hits[p] = [v["id"] for v in r["vulns"]]
details = {}
for ids in hits.values():
    for vid in ids:
        if vid not in details:
            details[vid] = get(f"https://api.osv.dev/v1/vulns/{vid}")
(work / "osv.json").write_text(json.dumps({"hits": hits, "details": details}, indent=1))

def severity(v):
    s = (v.get("database_specific") or {}).get("severity")
    return s or ",".join(x.get("score", "")[:44] for x in v.get("severity", [])) or "?"

def fixed(v, purl):
    out = set()
    for a in v.get("affected", []):
        for rg in a.get("ranges", []):
            out |= {e["fixed"] for e in rg.get("events", []) if "fixed" in e}
    return ", ".join(sorted(out)) or "none listed"

rev = (work / "REV").read_text().strip()[:7] if (work / "REV").exists() else "?"
lines = [f"# OSV known vulnerabilities, runtime SBOM, commit {rev}", "",
         f"- Components in SBOM: {len(bom.get('components', []))} ({len(purls)} distinct package URLs queried)",
         f"- Vulnerable components: {len(hits)}", f"- Advisories: {len(details)}", ""]
if hits:
    lines += ["| Component | Advisory | Aliases | Severity | Fixed in | Summary |", "|---|---|---|---|---|---|"]
    for p in sorted(hits):
        for vid in hits[p]:
            v = details[vid]
            al = ", ".join(a for a in v.get("aliases", []) if a.startswith("CVE"))
            summ = (v.get("summary") or v.get("details", "")[:100]).replace("|", "/").replace("\n", " ")
            lines.append(f"| `{p.removeprefix('pkg:maven/')}` | {vid} | {al} | {severity(v)} | {fixed(v, p)} | {summ} |")
text = "\n".join(lines) + "\n"
if len(sys.argv) > 2:
    pathlib.Path(sys.argv[2]).write_text(text); print(f"written {sys.argv[2]}")
else:
    print(text)
