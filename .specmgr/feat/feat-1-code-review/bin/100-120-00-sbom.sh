#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 100.120 -- CycloneDX SBOM of the runtime dependencies
#
# Host:    any machine with Docker (no sudo). Who: agent or owner.
# Effect:  runs ${CYCLONEDX_PLUGIN}:makeBom from the command line in ${TEST_IMAGE} on ${WORK}/src. The POM is
#          not changed (upstream declares no scan plugin on purpose, SECURITY.md). Test scope is left out, so the
#          SBOM matches the production classpath as Maven resolves it.
# Inputs:  env.sh; image and export of 100-100-00/01. Outputs: ${WORK}/bom.json.
# Usage:   bin/100-120-00-sbom.sh
set -euo pipefail
source "$(dirname "$0")/env.sh"
mkdir -p "${M2_CACHE}"
docker run --rm \
  -v "${M2_CACHE}:/root/.m2" -v "${WORK}/src:/work" -w /work \
  "${TEST_IMAGE}" \
  mvn -B -ntp -Dstyle.color=never "${CYCLONEDX_PLUGIN}:makeBom" \
      -DincludeTestScope=false -DoutputFormat=json -DoutputName=bom \
  2>&1 | tee "${WORK}/mvn-sbom.log" | tail -5
cp "${WORK}/src/target/bom.json" "${WORK}/bom.json"
echo "SBOM: ${WORK}/bom.json ($(python3 -I -c 'import json,sys; print(len(json.load(open(sys.argv[1]))["components"]))' "${WORK}/bom.json") components)"
