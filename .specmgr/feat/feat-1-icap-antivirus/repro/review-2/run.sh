#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# Reproductions of the second ICAP review (Phase 170). Run from any directory.
# Usage: run.sh <class> [args]   e.g. run.sh ParserProbe, run.sh ch.ge.ael.geteleverse.service.ReplicaProbe 42
# ReplicaProbe and Ipv6Host need the ICAP test stack with the no-engine profile:
#   docker compose -f src/test/docker/icap/compose.yaml up -d --build --wait && docker compose -f src/test/docker/icap/compose.yaml --profile no-engine up -d c-icap-no-engine
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(git -C "$HERE" rev-parse --show-toplevel)
OUT="$ROOT/target/icap-review-2"
cd "$ROOT"
[ -d target/test-classes ] || mvn -q -DskipTests test-compile
[ -f "$OUT/cp.txt" ] || { mkdir -p "$OUT"; mvn -q dependency:build-classpath -Dmdep.outputFile="$OUT/cp.txt"; }
CP="target/classes:target/test-classes:$(cat "$OUT/cp.txt")"
javac -nowarn -d "$OUT/classes" -cp "$CP" $(find "$HERE/src" -name '*.java') 2>/dev/null || javac -d "$OUT/classes" -cp "$CP" $(find "$HERE/src" -name '*.java')
java -cp "$OUT/classes:$CP" "$@"
