#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-icap-antivirus, Task 100.160 -- installe Maven 3.9+ et le JDK 21 pour build et tests
#
# Hôte :    poste de dev Ubuntu/Debian avec apt (nxt : Ubuntu 26.04.1 LTS, seul Java 25 installé).
# Qui :     propriétaire (sudo ; un agent ne peut pas saisir le mot de passe sudo).
#           Dans Claude Code : `! .specmgr/feat/feat-1-icap-antivirus/bin/100-160-00-install-build-tools.sh`.
# Effet :   MODIFIE le poste :
#           - `sudo apt-get install -y maven openjdk-21-jdk-headless` (seulement les paquets absents) ;
#           - écrit `~/.mavenrc` avec `JAVA_HOME` du JDK 21. Le lanceur `mvn` lit ce fichier lui-même :
#             seul Maven passe sur Java 21, le `java` par défaut du poste ne change pas. Le POM vise
#             Java 21 (`<release>`) ; sous Java 25 les tests ne tourneraient pas sur la version de prod.
#           Ne refait rien de ce qui est déjà en place (idempotent). `--dry-run` affiche seulement.
# Entrées : aucune. Sorties : stdout.
# Usage :   100-160-00-install-build-tools.sh [--dry-run]
# Contrôle : 100-160-01-verify-build-tools.sh (sans sudo).
set -euo pipefail
DRY=0
case "${1:-}" in --dry-run) DRY=1;; "") ;; *) echo "usage: $0 [--dry-run]"; exit 2;; esac
# Lancé via `sudo script`, ~/.mavenrc atterrirait chez root : on veut celui de l'utilisateur.
[ "$(id -u)" -ne 0 ] || { echo "FAIL: run as your user, not as root; the script calls sudo itself"; exit 1; }
command -v apt-get >/dev/null || { echo "FAIL: apt-get not found (Ubuntu/Debian only)"; exit 1; }

# Chemin du paquet Debian/Ubuntu, suffixé par l'architecture (amd64, arm64, ...).
JDK_HOME="/usr/lib/jvm/java-21-openjdk-$(dpkg --print-architecture)"
PKGS=(maven openjdk-21-jdk-headless)
MARK='# feat-1-icap-antivirus Task 100.160: Maven sur le JDK 21'

missing=()
for p in "${PKGS[@]}"; do
  # Pas de « | grep -q » : avec pipefail, grep qui sort tôt peut faire échouer dpkg-query (SIGPIPE).
  if [[ "$(dpkg-query -W -f='${Status}' "${p}" 2>/dev/null)" == *'install ok installed'* ]]; then
    echo "OK ${p} installed already: $(dpkg-query -W -f='${Version}' "${p}")"
  else
    missing+=("${p}")
    echo "INFO ${p} candidate: $(apt-cache policy "${p}" | awk '/Candidate:/ {print $2}')"
  fi
done

if [ "${#missing[@]}" -gt 0 ]; then
  if [ "${DRY}" = 1 ]; then
    echo "DRY would run: sudo apt-get install -y ${missing[*]}"
  else
    sudo apt-get install -y "${missing[@]}"
    echo "OK installed: ${missing[*]}"
  fi
fi

rc="${HOME}/.mavenrc"
line="export JAVA_HOME=${JDK_HOME}"
# Un JAVA_HOME qui ne pointe sur rien casserait mvn sans message clair.
if [ "${DRY}" = 0 ] && [ ! -x "${JDK_HOME}/bin/java" ]; then
  echo "FAIL ${JDK_HOME}/bin/java not found; is openjdk-21-jdk-headless installed for $(dpkg --print-architecture)?"; exit 1
fi
if [ -f "${rc}" ] && grep -qxF "${line}" "${rc}"; then
  echo "OK ${rc} already sets JAVA_HOME=${JDK_HOME}"
elif [ -f "${rc}" ] && grep -q 'JAVA_HOME' "${rc}"; then
  # Un JAVA_HOME différent a été posé à la main : on ne l'écrase pas.
  echo "FAIL ${rc} sets another JAVA_HOME; fix it by hand:"; grep -n 'JAVA_HOME' "${rc}"; exit 1
elif [ "${DRY}" = 1 ]; then
  echo "DRY would append to ${rc}: ${line}"
else
  printf '%s\n%s\n' "${MARK}" "${line}" >> "${rc}"
  echo "OK wrote ${rc}: ${line}"
fi

if [ "${DRY}" = 0 ]; then
  mvn -v
fi
