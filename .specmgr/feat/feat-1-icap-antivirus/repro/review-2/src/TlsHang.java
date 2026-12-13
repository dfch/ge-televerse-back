// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import org.springframework.util.unit.DataSize;
import java.net.*;
import java.time.Duration;

/** A server that accepts TCP but never answers the TLS ClientHello: does the probe timeout close the socket? */
public class TlsHang {
    public static void main(String[] a) throws Exception {
        var ss = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        var closedAt = new long[1];
        var t = new Thread(() -> {
            try (var s = ss.accept()) {
                var in = s.getInputStream();
                byte[] buf = new byte[4096];
                while (in.read(buf) >= 0) { }
                closedAt[0] = System.nanoTime();
            } catch (Exception e) { closedAt[0] = System.nanoTime(); }
        });
        t.setDaemon(true); t.start();
        var props = new AntivirusProperties(true, null, null, 0, Duration.ofMillis(500), Duration.ofSeconds(5),
                DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
        var ssl = SslContextBuilder.forClient().trustManager(InsecureTrustManagerFactory.INSTANCE).build();
        var scanner = new IcapScanner(props, new IcapProperties("localhost", ss.getLocalPort(), null, true, null, null),
                new CIcapClamavProfile(), ssl, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
        long start = System.nanoTime();
        var r = scanner.probe().block(Duration.ofSeconds(30));
        long probeMs = (System.nanoTime() - start) / 1_000_000;
        t.join(15000);
        long closeMs = closedAt[0] == 0 ? -1 : (closedAt[0] - start) / 1_000_000;
        System.out.println("probe=" + r + " probeReturnedAfterMs=" + probeMs + " serverSawCloseAfterMs=" + closeMs);
        System.exit(0);
    }
}
