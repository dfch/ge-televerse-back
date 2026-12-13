#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 100.100 -- export the reviewed commit to a work folder outside the repository
#
# Host:    any. Who: agent or owner.
# Effect:  `git archive ${REVIEW_REV}` into ${WORK}/src, so builds never write into the working tree and the
#          results belong to exactly the reviewed commit. Refuses to overwrite an existing export unless --force.
# Inputs:  env.sh; optional --force. Outputs: ${WORK}/src, ${WORK}/REV.
# Usage:   bin/100-100-01-export-source.sh [--force]
set -euo pipefail
source "$(dirname "$0")/env.sh"
if [ -d "${WORK}/src" ]; then
  if [ "${1:-}" = "--force" ]; then rm -rf "${WORK}/src"; else echo "exists: ${WORK}/src (use --force)"; exit 1; fi
fi
mkdir -p "${WORK}/src"
git -C "${REPO}" archive "${REVIEW_REV}" | tar -x -C "${WORK}/src"
git -C "${REPO}" rev-parse "${REVIEW_REV}" > "${WORK}/REV"
echo "exported $(cat "${WORK}/REV") to ${WORK}/src"
