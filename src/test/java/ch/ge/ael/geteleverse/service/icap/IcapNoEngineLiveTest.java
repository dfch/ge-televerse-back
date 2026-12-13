// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import ch.ge.ael.geteleverse.service.AntivirusService;
import ch.ge.ael.geteleverse.service.ProbeResult;
import ch.ge.ael.geteleverse.service.ScanVerdict;
import ch.ge.ael.geteleverse.testutil.IcapTestEndpoint;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import reactor.core.Exceptions;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static ch.ge.ael.geteleverse.testutil.IcapFixtures.withMarkerAtTheEnd;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sonde canari (REQ-017, ACC-020) contre un vrai c-icap démarré sans clamd :
 * service {@code c-icap-no-engine} de la pile de test (profil compose
 * {@code no-engine}, {@code ICAP_TEST_NO_ENGINE_ENDPOINT}, par exemple
 * {@code 127.0.0.1:1345}). Ce c-icap répond à {@code OPTIONS} et rend
 * {@code 204} pour tout : sans canari, chaque upload passerait comme propre.
 */
class IcapNoEngineLiveTest {

    @Test
    void probeIsDown_andUploadsAreRefused_whenTheServerDoesNotScan() {
        var endpoint = IcapTestEndpoint.require("ICAP_TEST_NO_ENGINE_ENDPOINT");
        var antivirus = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(5), Duration.ofSeconds(30),
                DataSize.ofMegabytes(60), FailMode.CLOSED, null);
        var icap = new IcapProperties(endpoint.host(), endpoint.port(), null, false, null, null);
        var scanner = new IcapScanner(antivirus, icap, new CIcapClamavProfile(), null,
                new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));

        // OPTIONS répond, mais le canari EICAR revient propre.
        assertThat(scanner.probe().block(Duration.ofSeconds(10))).isEqualTo(ProbeResult.DOWN);
        assertThat(scanner.options()).isNotNull();
        assertThat(scanner.notScanning()).isTrue();

        // Le service démarre indisponible et refuse l'upload (fail-mode closed) au lieu de le laisser passer.
        var service = new AntivirusService(antivirus, new SimpleMeterRegistry(), scanner);
        assertThat(service.isAvailable()).isFalse();
        StepVerifier.create(service.scan(EicarCanary.bytes(), "f.txt"))
                .expectError(AntivirusUnavailableException.class)
                .verify(Duration.ofSeconds(10));
    }

    /**
     * c-icap redémarré sans moteur entre deux probes (constat I2 de la revue) : le
     * scanner, vérifié contre le vrai moteur, parle ensuite au c-icap sans moteur à
     * la même adresse. Un relais TCP local tient lieu de cette adresse.
     */
    @Test
    void afterARestartWithoutEngine_aFileLargerThanThePreviewIsRefused_beforeTheNextProbe() throws IOException {
        var engine = IcapTestEndpoint.require();
        var noEngine = IcapTestEndpoint.require("ICAP_TEST_NO_ENGINE_ENDPOINT");
        var antivirus = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(5), Duration.ofSeconds(30),
                DataSize.ofMegabytes(60), FailMode.CLOSED, null);
        try (var relay = new Relay(engine)) {
            var scanner = new IcapScanner(antivirus, new IcapProperties("127.0.0.1", relay.port(), null, false, null, null),
                    new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            var large = withMarkerAtTheEnd(pdf(5000));
            var small = withMarkerAtTheEnd(pdf(500));

            // Avec le moteur : canari infecté, 100 Continue puis verdict pour le grand fichier.
            assertThat(scanner.probe().block(Duration.ofSeconds(10))).isEqualTo(ProbeResult.UP);
            assertThat(scanner.options().preview()).isEqualTo(1024);
            assertThat(scanner.scan(large, "f.pdf").block(Duration.ofSeconds(10))).isInstanceOf(ScanVerdict.Infected.class);
            assertThat(scanner.scan(small, "f.pdf").block(Duration.ofSeconds(10))).isInstanceOf(ScanVerdict.Infected.class);

            relay.target(noEngine);

            // Sans moteur, avant le probe suivant : 204 dès le preview, sans 100 Continue.
            StepVerifier.create(scanner.scan(large, "f.pdf"))
                    .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class)
                            .hasMessageStartingWith("ICAP status 204 right after the preview, without 100 Continue"))
                    .verify(Duration.ofSeconds(10));
            // Ce refus met le scanner dans l'état « ne scanne pas » : le petit fichier, que ce
            // c-icap rendrait propre, est refusé aussi, sans attendre le probe suivant.
            assertThat(scanner.notScanning()).isTrue();
            StepVerifier.create(scanner.scan(small, "f.pdf"))
                    .expectError(IcapProtocolException.class).verify(Duration.ofSeconds(10));

            // Le probe suivant confirme : canari propre.
            assertThat(scanner.probe().block(Duration.ofSeconds(10))).isEqualTo(ProbeResult.DOWN);
            assertThat(scanner.notScanning()).isTrue();
            StepVerifier.create(scanner.scan(small, "f.pdf"))
                    .expectError(IcapProtocolException.class).verify(Duration.ofSeconds(10));
        }
    }

    /**
     * Constat R2-1 de la seconde revue : deux c-icap derrière une même adresse, l'un
     * sans moteur, comme deux réplicas derrière un Service Kubernetes. Chaque connexion
     * va au hasard à l'un ou à l'autre (graine fixe), probe compris : le canari tombe
     * tantôt sur l'instance qui scanne. Sur douze intervalles de probe, avec
     * fail-mode closed, aucun fichier marqué ne doit être accepté.
     *
     * <p>Échoue sans la règle de l'ISTag sans moteur
     * ({@link CIcapClamavProfile#withoutEngine(String)}).</p>
     */
    @Test
    void twoInstancesBehindOneAddress_oneWithoutEngine_noMarkedFileIsAccepted() throws IOException {
        var engine = IcapTestEndpoint.require();
        var noEngine = IcapTestEndpoint.require("ICAP_TEST_NO_ENGINE_ENDPOINT");
        var antivirus = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(5), Duration.ofSeconds(30),
                DataSize.ofMegabytes(60), FailMode.CLOSED, null);
        var random = new Random(42);
        try (var relay = new Relay(() -> {
            synchronized (random) {
                return random.nextBoolean() ? engine : noEngine;
            }
        })) {
            var scanner = new IcapScanner(antivirus, new IcapProperties("127.0.0.1", relay.port(), null, false, null, null),
                    new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            var service = new AntivirusService(antivirus, new SimpleMeterRegistry(), scanner);
            var small = withMarkerAtTheEnd(pdf(500));
            var large = withMarkerAtTheEnd(pdf(5000));
            var accepted = new ArrayList<String>();
            int infected = 0;
            int refused = 0;

            for (int round = 0; round < 12; round++) {
                if (round > 0) {
                    // Le re-probe planifié d'AntivirusService appelle ce même probe.
                    scanner.probe().block(Duration.ofSeconds(15));
                }
                for (int k = 0; k < 6; k++) {
                    var file = k == 3 ? large : small;
                    try {
                        service.scan(file, "f.pdf").block(Duration.ofSeconds(30));
                        accepted.add("round " + round + " file " + k + (file == large ? " (large)" : " (small)"));
                    } catch (RuntimeException e) {
                        var cause = Exceptions.unwrap(e);
                        if (cause instanceof InfectedFileException) {
                            infected++;
                        } else if (cause instanceof AntivirusUnavailableException) {
                            refused++;
                        } else {
                            throw e;
                        }
                    }
                }
            }

            assertThat(relay.connections(engine)).as("connections to the instance with engine").isPositive();
            assertThat(relay.connections(noEngine)).as("connections to the instance without engine").isPositive();
            assertThat(accepted).as("marked files accepted (infected=%d, refused=%d)", infected, refused).isEmpty();
        }
    }

    private static byte[] pdf(int size) {
        var out = new byte[size];
        Arrays.fill(out, (byte) 'a');
        System.arraycopy("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII), 0, out, 0, 9);
        return out;
    }

    /**
     * Relais TCP : chaque connexion acceptée est reliée à la cible du moment, ou à
     * celle que {@code chooser} désigne pour cette connexion.
     */
    private static final class Relay implements AutoCloseable {
        private final ServerSocket listener = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        private final AtomicReference<IcapTestEndpoint.Endpoint> target = new AtomicReference<>();
        private final Map<IcapTestEndpoint.Endpoint, AtomicInteger> connections = new ConcurrentHashMap<>();

        Relay(IcapTestEndpoint.Endpoint first) throws IOException {
            this((Supplier<IcapTestEndpoint.Endpoint>) null);
            target.set(first);
        }

        Relay(Supplier<IcapTestEndpoint.Endpoint> chooser) throws IOException {
            daemon(() -> {
                while (!listener.isClosed()) {
                    try {
                        var client = listener.accept();
                        var to = chooser != null ? chooser.get() : target.get();
                        connections.computeIfAbsent(to, k -> new AtomicInteger()).incrementAndGet();
                        var server = new Socket(to.host(), to.port());
                        daemon(() -> pump(client, server));
                        daemon(() -> pump(server, client));
                    } catch (IOException e) {
                        return;
                    }
                }
            });
        }

        int port() {
            return listener.getLocalPort();
        }

        void target(IcapTestEndpoint.Endpoint next) {
            target.set(next);
        }

        int connections(IcapTestEndpoint.Endpoint to) {
            var n = connections.get(to);
            return n == null ? 0 : n.get();
        }

        @Override
        public void close() throws IOException {
            listener.close();
        }

        private static void daemon(Runnable r) {
            var t = new Thread(r, "icap-test-relay");
            t.setDaemon(true);
            t.start();
        }

        /** Copie un sens jusqu'à sa fin, puis ferme les deux sockets : l'échange ICAP est terminé. */
        private static void pump(Socket from, Socket to) {
            try (from; to) {
                from.getInputStream().transferTo(to.getOutputStream());
            } catch (IOException e) {
                // Fermeture par l'autre sens : rien à relayer de plus.
            }
        }
    }
}
