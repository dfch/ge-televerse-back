# SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
# SPDX-License-Identifier: Apache-2.0

import socket, sys
for port in (1344, 1345):
    s = socket.create_connection(("127.0.0.1", port), timeout=3)
    s.sendall(b"OPTIONS icap://127.0.0.1:%d/avscan ICAP/1.0\r\nHost: 127.0.0.1\r\nEncapsulated: null-body=0\r\n\r\n" % port)
    data = b""
    while b"\r\n\r\n" not in data:
        chunk = s.recv(4096)
        if not chunk: break
        data += chunk
    s.close()
    lines = [l for l in data.decode("latin-1").split("\r\n") if l.startswith(("ISTag", "Preview", "Max-Conn", "ICAP/"))]
    print(port, lines)
