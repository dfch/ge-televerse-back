#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 100.100 -- run `mvn test` on the exported source in the test image
#
# Host:    any machine with Docker (no sudo). Who: agent or owner.
# Effect:  runs `mvn -B test` in ${TEST_IMAGE} (rootless Docker: container root is the calling user), on ${WORK}/src, with the Maven cache in
#          ${M2_CACHE}. Downloads dependencies from Maven Central on the first run. The repository is not touched.
# Inputs:  env.sh; the image (100-100-00) and the export (100-100-01). Extra arguments are passed to Maven.
# Outputs: ${WORK}/mvn-test.log, ${WORK}/src/target/surefire-reports/. Exit code of Maven.
# Usage:   bin/100-100-02-run-tests.sh [maven args...]
set -euo pipefail
source "$(dirname "$0")/env.sh"
[ -d "${WORK}/src" ] || { echo "missing ${WORK}/src, run 100-100-01 first"; exit 1; }
mkdir -p "${M2_CACHE}"
set +e
docker run --rm \
  -v "${M2_CACHE}:/root/.m2" -v "${WORK}/src:/work" -w /work \
  "${TEST_IMAGE}" \
  bash -c 'echo "gs $(gs --version)" && mvn -B -ntp -Dstyle.color=never test "$@"' _ "$@" \
  2>&1 | tee "${WORK}/mvn-test.log"
rc=${PIPESTATUS[0]}
set -e
echo "maven exit code: ${rc} (log: ${WORK}/mvn-test.log)"
exit "${rc}"
