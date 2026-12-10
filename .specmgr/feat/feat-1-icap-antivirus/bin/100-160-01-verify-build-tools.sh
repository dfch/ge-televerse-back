#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-icap-antivirus, Task 100.160 -- vérifie les outils de build et de test
#
# Hôte :    poste de dev.
# Qui :     développeur (sans sudo).
# Effet :   LECTURE SEULE. Vérifie :
#           - Maven >= 3.9 sur le PATH (README, « Prérequis » ; le dépôt n'a pas de mvnw) ;
#           - que `mvn` tourne sur Java 21, la version visée par le POM ;
#           - Ghostscript `gs` sur le PATH : sans lui les tests Ghostscript se sautent et la découpe
#             PDF ne peut pas être validée (README, « Lancer en local ») ;
#           - Docker joignable, pour la pile de test c-icap + ClamAV (Phase 115).
# Entrées : aucune. Sorties : stdout ; code 1 si un contrôle échoue.
# Usage :   100-160-01-verify-build-tools.sh
set -uo pipefail
rc=0
pass() { echo "PASS $*"; }
fail() { echo "FAIL $*"; rc=1; }

if command -v mvn >/dev/null; then
  v="$(mvn -B -v 2>/dev/null)"   # -B : sans couleurs ANSI, qui cassent les sed ci-dessous
  mv="$(sed -nE 's/^Apache Maven ([0-9]+\.[0-9]+(\.[0-9]+)?).*/\1/p' <<<"${v}")"
  jv="$(sed -nE 's/^Java version: ([0-9]+)[.0-9]*.*/\1/p' <<<"${v}")"
  jh="$(sed -nE 's/^Java version: .*runtime: (.*)$/\1/p' <<<"${v}")"
  if [ "$(printf '%s\n' 3.9 "${mv}" | sort -V | head -1)" = 3.9 ]; then pass "maven ${mv}"
  else fail "maven ${mv:-?} is below 3.9"; fi
  if [ "${jv}" = 21 ]; then pass "mvn runs on Java ${jv} (${jh})"
  else fail "mvn runs on Java ${jv:-?} (${jh:-?}), expected 21: see ~/.mavenrc (100-160-00-install-build-tools.sh)"; fi
else
  fail "mvn not on PATH: run 100-160-00-install-build-tools.sh"
fi

if command -v gs >/dev/null; then pass "ghostscript $(gs --version)"
else fail "gs not on PATH: Ghostscript tests would skip"; fi

if docker info >/dev/null 2>&1; then pass "docker $(docker version --format '{{.Server.Version}}')"
else fail "docker daemon not reachable"; fi

exit "${rc}"
