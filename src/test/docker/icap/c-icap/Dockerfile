# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# Image de test c-icap + module virus_scan (clamd_mod) pour feat-1-icap-antivirus.
# Il n'existe pas d'image officielle c-icap : paquets Debian, installés depuis un
# instantané daté de snapshot.debian.org pour que le build reste reproductible
# (un `apt-get install c-icap=<version>` seul casse dès que Debian remplace la version ;
# avec l'instantané, les versions épinglées ci-dessous restent disponibles).
FROM debian:trixie-slim@sha256:8aa5a7bf5a1955bddbe7d74fcdd0b91ab30e74362a8b73af672b0481b35b44a0

# socat : relais qui enregistre les échanges ICAP bruts (record-fixtures.sh).
ARG SNAPSHOT=20261201T000000Z
RUN rm -f /etc/apt/sources.list.d/debian.sources \
    && echo "deb [check-valid-until=no] http://snapshot.debian.org/archive/debian/${SNAPSHOT} trixie main" \
       > /etc/apt/sources.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends \
       c-icap=1:0.5.10-6.1+b2 libc-icap-mod-virus-scan=1:0.5.7-1 socat=1.8.0.3-1+deb13u1 \
    && rm -rf /var/lib/apt/lists/*

# Configuration du contrat REQ-009 (remplace celle du paquet).
COPY c-icap.conf clamd_mod.conf virus_scan.conf /etc/c-icap/
RUN install -d -o c-icap -g nogroup /run/c-icap

EXPOSE 1344
# -N : premier plan, pour que Docker suive le processus.
CMD ["c-icap", "-N", "-f", "/etc/c-icap/c-icap.conf"]
