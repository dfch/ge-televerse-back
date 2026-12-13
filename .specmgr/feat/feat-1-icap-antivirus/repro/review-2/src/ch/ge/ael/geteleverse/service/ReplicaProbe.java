// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import ch.ge.ael.geteleverse.testutil.IcapFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Two c-icap replicas behind one address (random per-connection LB, like a k8s ClusterIP Service). */
public class ReplicaProbe {
    static final int[] TARGETS = {1344, 1345}; // 1344 = c-icap with engine, 1345 = c-icap started without engine
    static final AtomicInteger[] hits = {new AtomicInteger(), new AtomicInteger()};

    public static void main(String[] args) throws Exception {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 42;
        var rnd = new Random(seed);
        var listener = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        daemon(() -> {
            while (true) {
                try {
                    var c = listener.accept();
                    int i;
                    synchronized (rnd) { i = rnd.nextInt(2); }
                    hits[i].incrementAndGet();
                    var s = new Socket("127.0.0.1", TARGETS[i]);
                    daemon(() -> pump(c, s));
                    daemon(() -> pump(s, c));
                } catch (IOException e) { return; }
            }
        });
        var props = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(5), Duration.ofSeconds(30),
                DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
        var scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", listener.getLocalPort(), null, false, null, null),
                new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
        var service = new AntivirusService(props, new SimpleMeterRegistry(), scanner); // startup probe
        byte[] small = IcapFixtures.withMarkerAtTheEnd(pdf(500));   // infected for a scanning server, fits in the preview
        byte[] large = IcapFixtures.withMarkerAtTheEnd(pdf(5000));  // infected, larger than the preview
        int rounds = 12, perRound = 6;
        int acceptedUnscanned = 0, infected = 0, refused = 0, roundsWithLeak = 0;
        for (int r = 0; r < rounds; r++) {
            if (r > 0) service.reprobeAvailability();     // the @Scheduled re-probe, one per probe-interval
            String state = scanner.verified() ? "SCANNING" : scanner.notScanning() ? "NOT_SCANNING" : "UNVERIFIED";
            int leaks = 0;
            var sb = new StringBuilder();
            for (int k = 0; k < perRound; k++) {
                byte[] f = (k == perRound / 2) ? large : small;
                String o = outcome(service, f);
                if (o.equals("ACCEPTED")) { acceptedUnscanned++; leaks++; }
                if (o.equals("422")) infected++;
                if (o.equals("503")) refused++;
                sb.append(f == large ? "L:" : "s:").append(o).append(' ');
            }
            if (leaks > 0) roundsWithLeak++;
            System.out.printf("round %2d state-after-probe=%-12s %s%n", r, state, sb);
        }
        System.out.printf("seed=%d connections engine=%d no-engine=%d | infected files accepted unscanned=%d (in %d of %d probe intervals), 422=%d, 503=%d%n",
                seed, hits[0].get(), hits[1].get(), acceptedUnscanned, roundsWithLeak, rounds, infected, refused);
        listener.close();
        System.exit(0);
    }

    static String outcome(AntivirusService s, byte[] f) {
        try { s.scan(f, "x.pdf").block(Duration.ofSeconds(30)); return "ACCEPTED"; }
        catch (InfectedFileException e) { return "422"; }
        catch (AntivirusUnavailableException e) { return "503"; }
        catch (RuntimeException e) {
            Throwable t = reactor.core.Exceptions.unwrap(e);
            if (t instanceof InfectedFileException) return "422";
            if (t instanceof AntivirusUnavailableException) return "503";
            return "ERR:" + t;
        }
    }
    static byte[] pdf(int size) {
        var out = new byte[size];
        Arrays.fill(out, (byte) 'a');
        System.arraycopy("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII), 0, out, 0, 9);
        return out;
    }
    static void daemon(Runnable r) { var t = new Thread(r); t.setDaemon(true); t.start(); }
    static void pump(Socket from, Socket to) {
        try (from; to) { from.getInputStream().transferTo(to.getOutputStream()); } catch (IOException e) { }
    }
}
