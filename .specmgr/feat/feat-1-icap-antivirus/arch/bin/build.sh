#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# Checks the model and builds the static site in static/ (open static/index.html from disk,
# no web server needed: the Structurizr site embeds the workspace in workspace.js).
#   static/diagrams/  interactive diagrams (Structurizr static export)
#   out/svg/          every view as SVG, drawn by the Structurizr renderer from the local
#                     site (playwright image, file:// URL, no network)
#   out/sequence/     the dynamic views as UML sequence diagrams (PlantUML)
#   out/code/         the C4 code level, UML class diagrams from code/*.puml (PlantUML)
#   The images in out/ are generated; the site links the specmgr svg documents made from them.
#   docs/img/         PNG of the code level, inlined by site.dsl into the documentation
#   docs/svg/en/      (repository root) every image as a specmgr svg document, ids in svg-ids.json
# Needs Docker with the structurizr images 2026.10.26-noble and -playwright, and a
# PlantUML server (PLANTUML_URL, default http://127.0.0.1:8080). Run from any directory.
set -euo pipefail
cd "$(dirname "$0")/.."
PLANTUML_URL=${PLANTUML_URL:-http://127.0.0.1:8080}
TAG=2026.10.26
D=(docker run --rm --network none -u "$(id -u):$(id -g)" -v "$PWD:/w" "structurizr/structurizr:$TAG-noble")

render() { # <puml> <format> <output>
  curl -sf -o "$3" --data-binary @"$1" -H 'Content-Type: text/plain' "$PLANTUML_URL/$2"
  if [ "$2" = svg ] && grep -q 'Syntax Error' "$3"; then echo "PlantUML error in $1" >&2; exit 1; fi
}

rm -rf out static
mkdir -p out/puml out/svg out/sequence out/code docs/img static
# Code level first: site.dsl inlines docs/img into the documentation.
for f in code/*.puml; do
  b=$(basename "$f" .puml)
  render "$f" png "docs/img/$b.png"
  render "$f" svg "out/code/$b.svg"
done

"${D[@]}" validate -w /w/workspace.dsl
"${D[@]}" validate -w /w/site.dsl
# inspect exits non-zero on any finding; the only one expected is "missing decisions".
"${D[@]}" inspect -w /w/site.dsl || true

"${D[@]}" export -w /w/site.dsl -f json -o /w/out
"${D[@]}" export -w /w/site.dsl -f static -o /w/static/diagrams

docker run --rm --network none -u "$(id -u):$(id -g)" -v "$PWD/static/diagrams:/site:ro" -v "$PWD/out/svg:/o" \
  "structurizr/structurizr:$TAG-playwright" export -f svg -url "file:///site/index.html" -o /o

"${D[@]}" export -w /w/workspace.dsl -f plantuml/structurizr -o /w/out/puml
for f in out/puml/structurizr-seq-*.puml; do
  case $f in *-key.puml) continue ;; esac
  b=$(basename "$f" .puml); b=${b#structurizr-}
  render "$f" svg "out/sequence/$b.svg"
done

# Store every rendered image as a specmgr svg document (same id on every run, svg-ids.json).
ARCH=$PWD
(cd "$(git rev-parse --show-toplevel)" && uvx --from 'biz-dfch-specmgr[mcp,similarity]' python -I "$ARCH/bin/adopt_svgs.py" "$ARCH")

python3 -I bin/portal.py out/site.json docs static/index.html svg-ids.json
echo "Built: file://$PWD/static/index.html"
