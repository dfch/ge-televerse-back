#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-code-review, Task 900.100 -- scan the repository before a commit
#
# Host:    any. Who: agent or owner. Effect: READ ONLY.
# Why:     the fork is public. Some review working files are kept out of git on purpose (see .git/info/exclude)
#          and must never be committed by accident. They live in `findings/` folders and carry a marker word in
#          every file; this hook blocks either signal.
# Checks:  every file git would commit (tracked and untracked, not ignored), in the whole repository:
#          - no path inside a `findings/` folder of a FEAT;
#          - no file containing the embargo marker (EMBARGO in capitals, as a whole word);
#          - no private key block, GitHub token, AWS access key id, or JSON Web Token.
#          Staged content is checked too (`git diff --cached`), so a staged file removed from disk is still caught.
# Usage:   .specmgr/feat/feat-1-code-review/bin/900-100-00-scan-before-commit.sh   (exit 1 on any FAIL)
set -uo pipefail
cd "$(git -C "$(dirname "$0")" rev-parse --show-toplevel)" || exit 1
self=".specmgr/feat/feat-1-code-review/bin/900-100-00-scan-before-commit.sh"
mapfile -t files < <(git ls-files --cached --others --exclude-standard | grep -vxF -- "${self}")
[ ${#files[@]} -gt 0 ] || { echo "FAIL no files"; exit 1; }
existing=(); for f in "${files[@]}"; do [ -f "$f" ] && existing+=("$f"); done
FAILS=0
check() {  # name, extended regex
  local hits; hits="$(grep -lIE -- "$2" "${existing[@]}" 2>/dev/null)"
  if [ -z "${hits}" ]; then echo "PASS no $1"; else echo "FAIL $1 in:"; echo "${hits}" | sed 's/^/  /'; FAILS=1; fi
}
hits="$(printf '%s\n' "${files[@]}" | grep -E '^\.specmgr/feat/[^/]+/findings/')"
[ -z "${hits}" ] && echo "PASS no findings/ path" || { echo "FAIL findings/ path would be committed:"; echo "${hits}" | sed 's/^/  /'; FAILS=1; }
check "embargo marker" '\bEMBARGO\b'
check "private key" '-----BEGIN [A-Z ]*PRIVATE KEY-----'
check "GitHub token" '\b(ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{36}\b|\bgithub_pat_[A-Za-z0-9_]{40,}'
check "AWS access key id" '\b(AKIA|ASIA)[0-9A-Z]{16}\b'
check "JSON Web Token" '\beyJ[A-Za-z0-9_-]{10,}\.eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}'
if git diff --cached --quiet; then echo "PASS nothing staged to check"
elif git diff --cached -U0 -- . ":(exclude)${self}" | grep -E '^\+' | grep -qE '\bEMBARGO\b|-----BEGIN [A-Z ]*PRIVATE KEY-----'; then
  echo "FAIL staged changes contain the embargo marker or a private key"; FAILS=1
else echo "PASS staged changes"; fi
echo "scanned ${#existing[@]} files"; exit "${FAILS}"
