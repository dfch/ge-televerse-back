#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 100.110 -- summarize the Surefire reports of the baseline run
#
# Host:    any (Python 3, standard library only). Who: agent or owner.
# Effect:  READ ONLY. Parses ${WORK}/src/target/surefire-reports/TEST-*.xml and writes a Markdown summary:
#          totals, failed and errored tests, and every skipped test grouped by skip reason (ACC-001).
# Inputs:  argv[1] = work folder (default: from env.sh), argv[2] = output file (default: stdout).
# Usage:   python3 -I bin/100-110-00-summarize-tests.py [WORK] [OUT.md]
import collections, pathlib, subprocess, sys, xml.etree.ElementTree as ET

def env_work():
    here = pathlib.Path(__file__).resolve().parent
    return subprocess.run(["bash", "-c", f'source "{here}/env.sh"; echo "$WORK"'],
                          capture_output=True, text=True, check=True).stdout.strip()

work = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else env_work())
reports = sorted((work / "src/target/surefire-reports").glob("TEST-*.xml"))
if not reports:
    sys.exit(f"no Surefire reports under {work}/src/target/surefire-reports")
tot = collections.Counter()
bad, skipped = [], collections.defaultdict(list)
for r in reports:
    suite = ET.parse(r).getroot()
    for k in ("tests", "failures", "errors", "skipped"):
        tot[k] += int(suite.get(k, 0))
    for tc in suite.iter("testcase"):
        name = f'{tc.get("classname", "").rsplit(".", 1)[-1]}#{tc.get("name")}'
        for kind in ("failure", "error"):
            el = tc.find(kind)
            if el is not None:
                bad.append((kind, name, (el.get("message") or "").splitlines()[0][:200] if el.get("message") else ""))
        sk = tc.find("skipped")
        if sk is not None:
            skipped[(sk.get("message") or "(no reason given)").strip()[:200]].append(name)
rev = (work / "REV").read_text().strip() if (work / "REV").exists() else "?"
out = [f"# Baseline test run, commit {rev}", "",
       f"- Suites: {len(reports)}", f"- Tests: {tot['tests']}", f"- Failures: {tot['failures']}",
       f"- Errors: {tot['errors']}", f"- Skipped: {tot['skipped']}", ""]
if bad:
    out += ["## Failures and errors", ""] + [f"- {k}: `{n}` {m}" for k, n, m in bad] + [""]
if skipped:
    out += ["## Skipped tests by reason", ""]
    for reason, names in sorted(skipped.items(), key=lambda x: -len(x[1])):
        out.append(f"- {len(names)} x {reason}")
        out += [f"  - `{n}`" for n in sorted(names)]
    out.append("")
text = "\n".join(out)
if len(sys.argv) > 2:
    pathlib.Path(sys.argv[2]).write_text(text)
    print(f"written {sys.argv[2]}")
else:
    print(text)
