# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review -- shared settings for the bin/ scripts (sourced, not run).
# Override any value through the environment.
FEAT_BIN="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(git -C "${FEAT_BIN}" rev-parse --show-toplevel)"
REVIEW_REV="${REVIEW_REV:-b9d4b9f}"                          # commit under review (upstream opensource)
REVIEW_ROOT="${REVIEW_ROOT:-${HOME}/.cache/ge-televerse-review}"
WORK="${REVIEW_WORK:-${REVIEW_ROOT}/${REVIEW_REV}}"           # exported source + build output, outside the repo
M2_CACHE="${M2_CACHE:-${REVIEW_ROOT}/m2}"                     # Maven cache shared by the runs
TEST_IMAGE="${TEST_IMAGE:-ge-televerse-test:jdk21-gs}"
BASE_IMAGE="${BASE_IMAGE:-maven:3.9-eclipse-temurin-21}"
CYCLONEDX_PLUGIN="${CYCLONEDX_PLUGIN:-org.cyclonedx:cyclonedx-maven-plugin:2.9.1}"
LOGS="${FEAT_BIN}/logs"
