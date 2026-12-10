// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

import ch.ge.ael.geteleverse.service.icap.*;
import ch.ge.ael.geteleverse.service.ScanVerdict;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class ParserProbe {
    static List<IcapResponse> feed(String raw) {
        var p = new IcapResponseParser();
        var out = new ArrayList<IcapResponse>();
        p.feed(Unpooled.wrappedBuffer(raw.getBytes(StandardCharsets.ISO_8859_1)), out::add);
        return out;
    }
    static void run(String label, String raw) {
        try {
            var out = feed(raw);
            var sb = new StringBuilder();
            for (var r : out) {
                String v;
                try { v = String.valueOf(IcapVerdicts.of(r, new CIcapClamavProfile())); }
                catch (Exception e) { v = "TECHNICAL FAILURE: " + e.getMessage(); }
                sb.append("[status=").append(r.status()).append(" http=").append(r.httpStatus())
                  .append(" complete=").append(r.bodyComplete()).append(" -> ").append(v).append("] ");
            }
            System.out.println(label + ": " + (out.isEmpty() ? "(no response yet)" : sb));
        } catch (Exception e) {
            System.out.println(label + ": EXCEPTION " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
    public static void main(String[] a) {
        String http403 = "HTTP/1.0 403 Forbidden\r\n\r\n";
        String infected = "ICAP/1.0 200 OK\r\nX-Infection-Found: Type=0; Resolution=2; Threat=Win.Test;\r\n"
            + "Encapsulated: res-hdr=0, res-body=" + http403.length() + "\r\n\r\n" + http403 + "5\r\nhello\r\n0\r\n\r\n";
        run("A1 infected 200 alone", infected);
        run("A2 infected 200 + stray CRLFCRLF in same read", infected + "\r\n\r\n");
        run("A3 infected 200 + stray CRLF in same read", infected + "\r\n");
        run("A4 204 carrying X-Infection-Found", "ICAP/1.0 204 No Content\r\nX-Infection-Found: Type=0; Resolution=2; Threat=Win.Test;\r\nEncapsulated: null-body=0\r\n\r\n");
        run("A5 204 carrying X-Virus-ID", "ICAP/1.0 204 No Content\r\nX-Virus-ID: Win.Test\r\n\r\n");
        run("A6 status line with two spaces", "ICAP/1.0  204 No Content\r\n\r\n");
        run("A7 ICAP/9.9 204", "ICAP/9.9 204 No Content\r\n\r\n");
        run("A8 200 res-hdr only via null-body (no body section)", "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, null-body=19\r\n\r\nHTTP/1.1 200 OK\r\n\r\n");
        run("A9 200 req-hdr only, null-body", "ICAP/1.0 200 OK\r\nEncapsulated: req-hdr=0, null-body=19\r\n\r\nGET / HTTP/1.1\r\n\r\n\r\n");
        run("A10 two Encapsulated headers (first wins)", "ICAP/1.0 200 OK\r\nEncapsulated: null-body=0\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\nHTTP/1.1 200 OK\r\n\r\n0\r\n\r\n");
        run("A11 header name with trailing space", "ICAP/1.0 200 OK\r\nX-Infection-Found : Threat=Win.Test;\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\nHTTP/1.1 200 OK\r\n\r\n0\r\n\r\n");
    }
}
