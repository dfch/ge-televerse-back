// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import org.springframework.util.unit.DataSize;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** What request line does an IPv6 literal host produce, and does the connection work? */
public class Ipv6Host {
    public static void main(String[] a) throws Exception {
        for (String host : new String[] {"::1", "[::1]"}) {
            var ss = new ServerSocket();
            ss.bind(new InetSocketAddress(InetAddress.getByName("::1"), 0));
            var got = new String[1];
            var t = new Thread(() -> {
                try (var s = ss.accept()) {
                    s.setSoTimeout(2000);
                    byte[] buf = new byte[512];
                    int n = s.getInputStream().read(buf);
                    got[0] = new String(buf, 0, Math.max(n, 0), StandardCharsets.ISO_8859_1).split("\r\n\r\n")[0];
                } catch (Exception e) { got[0] = "server: " + e; }
            });
            t.setDaemon(true); t.start();
            var props = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(1), Duration.ofSeconds(5),
                    DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
            try {
                var scanner = new IcapScanner(props, new IcapProperties(host, ss.getLocalPort(), null, false, null, null),
                        new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
                var r = scanner.probe().block(Duration.ofSeconds(10));
                t.join(3000);
                System.out.println("host=" + host + " probe=" + r + " request=" + (got[0] == null ? "(none received)" : got[0].replace("\r\n", " | ")));
            } catch (Exception e) {
                System.out.println("host=" + host + " construction/probe error: " + e);
            }
            ss.close();
        }
        System.exit(0);
    }
}
