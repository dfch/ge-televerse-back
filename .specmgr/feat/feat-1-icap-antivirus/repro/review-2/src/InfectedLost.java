// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import ch.ge.ael.geteleverse.service.AntivirusService;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer.Script;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.util.unit.DataSize;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.Trigger.lastChunk;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.recorded;

/** ICAP headers announce an infection, the rest of the response is malformed: what does fail-mode=open do? */
public class InfectedLost {
    static final String HTTP403 = "HTTP/1.0 403 Forbidden\r\n\r\n";
    static final String HEAD = "ICAP/1.0 200 OK\r\nISTag: \"t\"\r\nX-Infection-Found: Type=0; Resolution=2; Threat=Win.Test.Real;\r\n"
            + "Encapsulated: res-hdr=0, res-body=" + HTTP403.length() + "\r\n\r\n";
    public static void main(String[] a) throws Exception {
        String[][] cases = {
            {"well-formed infected answer (control)", HEAD + HTTP403 + "3\r\nabc\r\n0\r\n\r\n"},
            {"infected, chunk longer than its declared size", HEAD + HTTP403 + "2\r\nabc\r\n0\r\n\r\n"},
            {"infected, closed inside the encapsulated headers", HEAD + "HTTP/1.0 403"},
            {"infected, encapsulated status line unreadable", HEAD.replace("res-body=" + HTTP403.length(), "res-body=6") + "HTTP/1" + "0\r\n\r\n"},
            {"infected, then stray CRLFCRLF in the same write", HEAD + HTTP403 + "3\r\nabc\r\n0\r\n\r\n\r\n\r\n"},
        };
        for (var c : cases) {
            try (var server = FakeIcapServer.start()) {
                server.enqueue(Script.options(recorded("options").get(0)));
                server.enqueue(Script.script().replyAndClose(lastChunk(1), recorded("infected-ieof").get(1)));
                server.enqueue(Script.script().replyAndClose(lastChunk(1), c[1].getBytes(StandardCharsets.ISO_8859_1)));
                var props = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(2), Duration.ofSeconds(5),
                        DataSize.ofMegabytes(60), FailMode.OPEN, Duration.ofSeconds(30));
                var scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                        new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
                var service = new AntivirusService(props, new SimpleMeterRegistry(), scanner);
                String outcome;
                try { service.scan("evil".getBytes(), "evil.pdf").block(Duration.ofSeconds(10)); outcome = "UPLOAD ACCEPTED"; }
                catch (InfectedFileException e) { outcome = "422 INFECTED_FILE " + e.signatures(); }
                catch (RuntimeException e) { outcome = "error " + e; }
                System.out.println("RESULT [" + c[0] + "] fail-mode=open -> " + outcome);
            }
        }
        System.exit(0);
    }
}
