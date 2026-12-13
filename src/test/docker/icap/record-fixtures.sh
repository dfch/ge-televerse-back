#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# Enregistre des échanges ICAP réels avec la pile de test, pour que le faux
# serveur des tests unitaires (FakeIcapServer) rejoue des réponses de c-icap et
# non des réponses écrites à la main (feat-1-icap-antivirus, ACC-016).
#
# Effet :   relance la pile (docker compose), arrête et redémarre clamd et c-icap
#           pour les cas de panne, écrit les échanges dans
#           src/test/resources/fixtures/icap/<cas>.request.bin et .response.bin,
#           et remet la pile en état à la sortie, même sur erreur ou interruption.
# Entrées : aucune ; les fichiers envoyés sont générés ici, octets fixes.
#           Aucun EICAR : les cas infectés utilisent le marqueur de la
#           signature de test Televerse.Test.IcapMarker.
# Usage :   src/test/docker/icap/record-fixtures.sh
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$(cd "${HERE}/../../resources/fixtures" && pwd)/icap"
C=ge-televerse-icap-test-c-icap-1
MARK='GE-TELEVERSE-ICAP-TEST-MARKER-7f3c9a2e5b1d4068'
dc() { docker compose -f "${HERE}/compose.yaml" "$@"; }
mkdir -p "${OUT}"

# Les cas de panne arrêtent clamd puis relancent c-icap sans lui : un arrêt en cours
# de route laisserait un c-icap sans moteur sur le port 1344, qui rend tout propre.
# La pile est donc remise en état à la sortie, quelle qu'elle soit.
restore() {
  dc up -d --wait --force-recreate >/dev/null 2>&1 \
    || echo "WARN stack not restored; run: docker compose -f ${HERE}/compose.yaml up -d --wait --force-recreate" >&2
}
trap restore EXIT
trap 'exit 130' INT TERM

# Attentes sur l'état du conteneur plutôt que des sleep : relais socat en écoute sur
# 1345 (0x0541, état LISTEN 0A dans /proc/net/tcp), puis relais terminé.
relay_listening() {
  docker exec "${C}" sh -c "until grep -q ':0541 00000000:0000 0A' /proc/net/tcp; do sleep 0.1; done"
}
relay_done() {
  docker exec "${C}" sh -c "while grep -qx socat /proc/[0-9]*/comm 2>/dev/null; do sleep 0.1; done"
}

# Entrées : texte répété, plus petit (ieof) ou plus grand (100 Continue) que le
# Preview annoncé par c-icap (1024 octets).
inputs() {
  docker exec "${C}" sh -c "rm -rf /rec && mkdir -p /rec/in && cd /rec/in &&
    printf 'clean small file\n' > clean-small.txt &&
    { printf '%%PDF-1.4\n'; i=0; while [ \$i -lt 100 ]; do printf 'clean line %03d of a test document\n' \$i; i=\$((i+1)); done; } > clean-large.pdf &&
    { printf 'infected small file '; printf '%s' '${MARK}'; } > infected-small.txt &&
    { cat clean-large.pdf; printf '%s' '${MARK}'; } > infected-large.pdf"
}

# Un cas = une connexion relayée par socat ; -r et -R écrivent chaque sens tel quel.
record() { # nom fichier|- (OPTIONS)
  local name="$1" file="$2"
  docker exec -d "${C}" socat -r "/rec/${name}.request.bin" -R "/rec/${name}.response.bin" \
    TCP-LISTEN:1345,reuseaddr TCP:127.0.0.1:1344
  relay_listening
  if [ "${file}" = - ]; then
    docker exec "${C}" c-icap-client -i 127.0.0.1 -p 1345 -s avscan >/dev/null 2>&1 || true
  else
    docker exec "${C}" sh -c "c-icap-client -i 127.0.0.1 -p 1345 -s avscan -f /rec/in/${file} -o /rec/${name}.body.out -v" >/dev/null 2>&1 || true
  fi
  relay_done
  docker cp -q "${C}:/rec/${name}.request.bin" "${OUT}/${name}.request.bin"
  docker cp -q "${C}:/rec/${name}.response.bin" "${OUT}/${name}.response.bin"
  echo "recorded ${name}: $(head -c 200 "${OUT}/${name}.response.bin" | head -1 | tr -d '\r')"
}

dc up -d --build --wait
inputs
record options -
record clean-ieof clean-small.txt
record clean-continue clean-large.pdf
record infected-ieof infected-small.txt
record infected-continue infected-large.pdf

# clamd arrêté pendant que c-icap tourne : erreur technique.
dc stop -t 2 clamd
record engine-down-ieof clean-small.txt
record engine-down-continue clean-large.pdf

# c-icap démarré sans clamd : « Antivirus engine is not available, allow 204 »,
# même pour un fichier infecté (contrat REQ-009, sonde canari REQ-017).
dc stop -t 2 c-icap
# Sans --wait : la sonde canari de compose.yaml voit ce c-icap malsain, c'est voulu.
# On attend seulement qu'il réponde à OPTIONS.
dc up -d --no-deps c-icap
docker exec "${C}" sh -c "until c-icap-client -i 127.0.0.1 -p 1344 -s avscan >/dev/null 2>&1; do sleep 0.2; done"
inputs
record no-engine-infected-ieof infected-small.txt
# Même cas avec un fichier plus grand que le preview : dit si un c-icap sans moteur
# répond 204 dès le preview ou demande d'abord la suite par un 100 Continue.
record no-engine-infected-continue infected-large.pdf

# Retour à une pile saine, dans le bon ordre : par restore(), à la sortie.
echo "fixtures in ${OUT}"
