#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

# feat-1-icap-antivirus, Task 160.110 -- client ICAP brut qui montre la suite des statuts d'un RESPMOD
#
# Hôte :    poste de dev, pile de test démarrée (src/test/docker/icap/, c-icap sur 127.0.0.1:1344,
#           c-icap sans moteur sur 1345).
# Qui :     agent ou propriétaire (sans sudo).
# Effet :   LECTURE SEULE côté poste. Envoie un fichier dans un RESPMOD avec Preview et Allow: 204,
#           et n'envoie la suite du fichier qu'après un 100 Continue. c-icap-client masque certains
#           statuts ; ce client affiche chaque ligne de statut ICAP dans l'ordre, avec les en-têtes.
#           Sert à voir si le serveur répond 204 dès le preview (fichier non lu) ou 100 Continue
#           d'abord (fichier lu en entier).
# Entrées : le fichier à envoyer. Sorties : stdout ; code 2 si le serveur ne répond pas.
# Usage :   160-110-00-icap-raw-client.py [--host H] [--port 1344] [--service avscan]
#           [--preview 1024] [--no-allow204] [--timeout 20] FICHIER
import socket, sys, argparse
p = argparse.ArgumentParser()
p.add_argument('file'); p.add_argument('--host', default='127.0.0.1')
p.add_argument('--port', type=int, default=1344)
p.add_argument('--service', default='avscan')
p.add_argument('--preview', type=int, default=1024)
p.add_argument('--no-allow204', action='store_true')
p.add_argument('--timeout', type=float, default=20)
a = p.parse_args()
data = open(a.file, 'rb').read()
http_res = (b"HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: %d\r\n\r\n" % len(data))
http_req = b"GET /obs/file.bin HTTP/1.1\r\nHost: obs.invalid\r\n\r\n"
hdr = ("RESPMOD icap://%s:%d/%s ICAP/1.0\r\nHost: %s\r\n" % (a.host, a.port, a.service, a.host)).encode()
if not a.no_allow204: hdr += b"Allow: 204\r\n"
hdr += b"Preview: %d\r\n" % a.preview
hdr += b"Encapsulated: req-hdr=0, res-hdr=%d, res-body=%d\r\n\r\n" % (len(http_req), len(http_req) + len(http_res))
pv = data[:a.preview]; rest = data[a.preview:]
msg = hdr + http_req + http_res
if pv: msg += b"%x\r\n" % len(pv) + pv + b"\r\n"
msg += b"0; ieof\r\n\r\n" if not rest else b"0\r\n\r\n"
s = socket.create_connection((a.host, a.port), timeout=a.timeout)
s.sendall(msg)
print("> sent RESPMOD %s, file=%s size=%d, preview=%d bytes%s" % (a.service, a.file, len(data), len(pv), " (ieof)" if not rest else ""))
buf = b""
def read_headers():
    global buf
    while b"\r\n\r\n" not in buf:
        try: c = s.recv(65536)
        except socket.timeout: print("! timeout waiting for response"); return None
        if not c: print("! connection closed by server"); return None
        buf += c
    h, buf = buf.split(b"\r\n\r\n", 1)
    return h.decode('latin1')
def show(h):
    for i, l in enumerate(h.split("\r\n")):
        print(("< " if i == 0 else "<    ") + l)
h = read_headers()
if h is None: sys.exit(2)
show(h)
if h.startswith("ICAP/1.0 100"):
    if rest:
        CH = 8192
        for i in range(0, len(rest), CH):
            c = rest[i:i+CH]; s.sendall(b"%x\r\n" % len(c) + c + b"\r\n")
        s.sendall(b"0\r\n\r\n")
        print("> sent rest: %d bytes + terminating chunk" % len(rest))
    h = read_headers()
    if h is None: sys.exit(2)
    show(h)
else:
    print("> (no 100 Continue: rest of file, %d bytes, NOT sent)" % len(rest))
# drain encapsulated body briefly, report any further ICAP status line
s.settimeout(1.5)
try:
    while True:
        c = s.recv(65536)
        if not c: break
        buf += c
except socket.timeout: pass
print("  [trailing encapsulated bytes after ICAP headers: %d; first line: %r]" % (len(buf), buf.split(b"\r\n",1)[0][:80]))
import re
for m in re.finditer(rb"ICAP/1\.0 \d+[^\r\n]*", buf): print("< (extra) " + m.group(0).decode())
