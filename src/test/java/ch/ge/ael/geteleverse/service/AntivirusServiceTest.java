// SPDX-FileCopyrightText: État de Genève
// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.util.unit.DataSize;
import reactor.test.StepVerifier;
import xyz.capybara.clamav.ClamavClient;
import xyz.capybara.clamav.CommunicationException;
import xyz.capybara.clamav.commands.scan.result.ScanResult;

import java.io.InputStream;
import java.net.SocketException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests unitaires d'{@link AntivirusService}. Couvrent les cinq verdicts :
 * propre, infecté, erreur fail-closed, erreur fail-open, et service désactivé ;
 * puis le probe au démarrage, le re-probe et la reconstruction du client.
 * Le {@link ClamavClient} est mocké via les constructeurs de test
 * package-private — pas besoin de clamd local.
 */
class AntivirusServiceTest {

    private static final byte[] PAYLOAD = "hello".getBytes();
    private static final String FILENAME = "facture.pdf";

    private static AntivirusProperties props(boolean enabled, FailMode failMode) {
        return new AntivirusProperties(enabled, null, "localhost",
                3310,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                DataSize.ofMegabytes(60),
                failMode,
                Duration.ofSeconds(30)
        );
    }

    /**
     * Service complet avec le scanner clamd : les cas de ce test couvrent la
     * chaîne politique + protocole, comme avant l'extraction de ClamdScanner.
     */
    private static AntivirusService newService(AntivirusProperties props, MeterRegistry registry,
                                               ClamavClient client) {
        return new AntivirusService(props, registry, new ClamdScanner(props, () -> client));
    }

    /** Variante à factory : rend la reconstruction du client observable. */
    private static AntivirusService newService(AntivirusProperties props, MeterRegistry registry,
                                               Supplier<ClamavClient> clients) {
        return new AntivirusService(props, registry, new ClamdScanner(props, clients));
    }

    private MeterRegistry registry() {
        return new SimpleMeterRegistry();
    }

    @Test
    void scan_returnsEmpty_whenClean() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenReturn(ScanResult.OK.INSTANCE);
        var service = newService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .verifyComplete();
        assertThat(service.isAvailable()).isTrue();
    }

    @Test
    void scan_emitsInfectedFileException_whenVirusFound() {
        var client = mock(ClamavClient.class);
        var virus = new ScanResult.VirusFound(Map.of("stream", List.of("Eicar-Test-Signature")));
        when(client.scan(any(InputStream.class))).thenReturn(virus);
        var service = newService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .expectErrorSatisfies(err -> {
                    assertThat(err).isInstanceOf(InfectedFileException.class);
                    var infected = (InfectedFileException) err;
                    assertThat(infected.filename()).isEqualTo(FILENAME);
                    assertThat(infected.signatures()).containsExactly("Eicar-Test-Signature");
                })
                .verify();
    }

    @Test
    void scan_emitsAntivirusUnavailableException_whenClamdUnreachable_andFailModeClosed() {
        var client = mock(ClamavClient.class);
        // CommunicationException est la classe levée par la lib quand le socket échoue ;
        // wrappée derrière `client.ping` ET `client.scan`. Ici on cible le scan.
        doThrow(new CommunicationException(new SocketException("Connection refused")))
                .when(client).scan(any(InputStream.class));
        var service = newService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .expectError(AntivirusUnavailableException.class)
                .verify();
        assertThat(service.isAvailable()).isFalse();
    }

    @Test
    void scan_completesEmpty_whenClamdUnreachable_andFailModeOpen() {
        var client = mock(ClamavClient.class);
        doThrow(new CommunicationException(new SocketException("Connection refused")))
                .when(client).scan(any(InputStream.class));
        var service = newService(props(true, FailMode.OPEN), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .verifyComplete();
    }

    @Test
    void scan_isNoOp_whenDisabled() {
        var client = mock(ClamavClient.class);
        var service = newService(props(false, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .verifyComplete();
        // Aucun appel à la lib : pas de probe au démarrage, pas de scan.
        verify(client, never()).ping();
        verify(client, never()).scan(any(InputStream.class));
        assertThat(service.isAvailable()).isFalse();
    }

    // --- Probe au démarrage, re-probe et reconstruction du client (filet de sécurité
    // avant l'extraction de ClamdScanner, feat-1-icap-antivirus ACC-002).

    private static AntivirusProperties props(Duration timeout) {
        return new AntivirusProperties(true, null, "localhost", 3310, timeout, Duration.ofSeconds(2),
                DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
    }

    private static double availableGauge(MeterRegistry registry) {
        return registry.get("televerse.av.available").gauge().value();
    }

    private static CommunicationException refused() {
        return new CommunicationException(new SocketException("Connection refused"));
    }

    @Test
    void startupProbe_marksAvailable_whenPingSucceeds() {
        var client = mock(ClamavClient.class);
        var registry = registry();
        var service = newService(props(true, FailMode.CLOSED), registry, client);

        verify(client, times(1)).ping();
        assertThat(service.isAvailable()).isTrue();
        assertThat(availableGauge(registry)).isEqualTo(1.0);
    }

    @Test
    void startupProbe_marksUnavailable_whenPingFails() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).ping();
        var registry = registry();
        var service = newService(props(true, FailMode.CLOSED), registry, client);

        assertThat(service.isAvailable()).isFalse();
        assertThat(availableGauge(registry)).isEqualTo(0.0);
    }

    @Test
    void startupProbe_marksUnavailable_withinTimeout_whenPingHangs() throws InterruptedException {
        var client = mock(ClamavClient.class);
        var release = new CountDownLatch(1);
        // Ping qui ne répond pas (SYN blackholé) : le probe doit rendre la main
        // après app.antivirus.timeout, sans attendre le ping.
        doAnswer(inv -> release.await(10, TimeUnit.SECONDS)).when(client).ping();
        try {
            long start = System.nanoTime();
            var service = newService(props(Duration.ofMillis(200)), registry(), client);
            long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();

            assertThat(service.isAvailable()).isFalse();
            assertThat(elapsedMs).isLessThan(5_000);
        } finally {
            // cancel(true) n'interrompt pas le ping (constat R8 de feat-1-code-review) :
            // on libère le thread du pool commun à la main.
            release.countDown();
        }
    }

    @Test
    void startupProbe_doesNotRebuildClient_whenPingFails() {
        var calls = new AtomicInteger();
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).ping();
        newService(props(true, FailMode.CLOSED), registry(),
                () -> { calls.incrementAndGet(); return client; });

        // Seul le re-probe reconstruit le client ; le démarrage le crée une fois.
        assertThat(calls).hasValue(1);
    }

    @Test
    void reprobe_updatesAvailability_inBothDirections() {
        var client = mock(ClamavClient.class);
        var registry = registry();
        var service = newService(props(true, FailMode.CLOSED), registry, client);
        assertThat(service.isAvailable()).isTrue();

        doThrow(refused()).when(client).ping();
        service.reprobeAvailability();
        assertThat(service.isAvailable()).isFalse();
        assertThat(availableGauge(registry)).isEqualTo(0.0);

        doNothing().when(client).ping();
        service.reprobeAvailability();
        assertThat(service.isAvailable()).isTrue();
        assertThat(availableGauge(registry)).isEqualTo(1.0);
    }

    @Test
    void reprobe_rebuildsClient_whenPingFails_andNextCallsUseTheNewClient() {
        var stale = mock(ClamavClient.class);
        var fresh = mock(ClamavClient.class);
        when(fresh.scan(any(InputStream.class))).thenReturn(ScanResult.OK.INSTANCE);
        var clients = new ArrayDeque<>(List.of(stale, fresh));
        var service = newService(props(true, FailMode.CLOSED), registry(), clients::poll);

        // Le client figé sur une IP périmée ne répond plus.
        doThrow(refused()).when(stale).ping();
        service.reprobeAvailability();
        assertThat(clients).isEmpty();

        // Le probe suivant et les scans passent par le nouveau client.
        service.reprobeAvailability();
        assertThat(service.isAvailable()).isTrue();
        verify(fresh, times(1)).ping();
        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).verifyComplete();
        verify(fresh).scan(any(InputStream.class));
        verify(stale, never()).scan(any(InputStream.class));
    }

    @Test
    void reprobe_keepsClient_whenPingSucceeds() {
        var calls = new AtomicInteger();
        var client = mock(ClamavClient.class);
        var service = newService(props(true, FailMode.CLOSED), registry(),
                () -> { calls.incrementAndGet(); return client; });

        service.reprobeAvailability();
        service.reprobeAvailability();

        assertThat(calls).hasValue(1);
        verify(client, times(3)).ping();
    }

    // --- Comportement figé avant le refactor (feat-1-icap-antivirus Task 105.110) :
    // métriques, disponibilité mise à jour par les scans, octets transmis, signatures.

    private static long timerCount(MeterRegistry registry, String result) {
        return registry.get("televerse.av.scan.duration").tag("result", result).timer().count();
    }

    private static void assertMeters(MeterRegistry registry, long clean, long infected, long error,
                                     long bytesCount, double bytesTotal, double infections) {
        assertThat(timerCount(registry, "clean")).as("duration result=clean").isEqualTo(clean);
        assertThat(timerCount(registry, "infected")).as("duration result=infected").isEqualTo(infected);
        assertThat(timerCount(registry, "error")).as("duration result=error").isEqualTo(error);
        var bytes = registry.get("televerse.av.scan.bytes").summary();
        assertThat(bytes.count()).as("scan.bytes count").isEqualTo(bytesCount);
        assertThat(bytes.totalAmount()).as("scan.bytes total").isEqualTo(bytesTotal);
        assertThat(registry.get("televerse.av.infections.total").counter().count())
                .as("infections.total").isEqualTo(infections);
    }

    private static AntivirusProperties propsWithScanTimeout(FailMode failMode, Duration scanTimeout) {
        return new AntivirusProperties(true, null, "localhost", 3310, Duration.ofSeconds(2), scanTimeout,
                DataSize.ofMegabytes(60), failMode, Duration.ofSeconds(30));
    }

    @Test
    void meters_registeredWithTheirNamesAndTags_atConstruction() {
        var registry = registry();
        newService(props(false, FailMode.CLOSED), registry, mock(ClamavClient.class));

        assertThat(registry.getMeters().stream().map(m -> m.getId().getName()).distinct().sorted())
                .containsExactly("televerse.av.available", "televerse.av.infections.total",
                        "televerse.av.scan.bytes", "televerse.av.scan.duration");
        assertThat(registry.find("televerse.av.scan.duration").timers().stream()
                .map(t -> t.getId().getTag("result")).sorted())
                .containsExactly("clean", "error", "infected");
        assertThat(registry.get("televerse.av.scan.bytes").summary().getId().getBaseUnit()).isEqualTo("bytes");
        // La gauge ne porte aucun tag : les séries Prometheus existantes restent valables.
        assertThat(registry.get("televerse.av.available").gauge().getId().getTags()).isEmpty();
    }

    @Test
    void meters_cleanScan_recordsCleanDurationAndBytes() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenReturn(ScanResult.OK.INSTANCE);
        var registry = registry();
        var service = newService(props(true, FailMode.CLOSED), registry, client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).verifyComplete();

        assertMeters(registry, 1, 0, 0, 1, PAYLOAD.length, 0);
    }

    @Test
    void meters_infectedScan_recordsInfectedDurationAndInfection_butNoBytes() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class)))
                .thenReturn(new ScanResult.VirusFound(Map.of("stream", List.of("Eicar-Test-Signature"))));
        var registry = registry();
        var service = newService(props(true, FailMode.CLOSED), registry, client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).expectError(InfectedFileException.class).verify();

        // État actuel : scan.bytes n'est alimenté que par les scans propres.
        assertMeters(registry, 0, 1, 0, 0, 0, 1);
    }

    @Test
    void meters_failedScan_recordsErrorDurationOnly_inBothFailModes() {
        for (var failMode : FailMode.values()) {
            var client = mock(ClamavClient.class);
            doThrow(refused()).when(client).scan(any(InputStream.class));
            var registry = registry();
            var service = newService(props(true, failMode), registry, client);

            StepVerifier.create(service.scan(PAYLOAD, FILENAME).onErrorComplete()).verifyComplete();

            assertMeters(registry, 0, 0, 1, 0, 0, 0);
        }
    }

    @Test
    void meters_untouched_whenDisabled() {
        var registry = registry();
        var service = newService(props(false, FailMode.CLOSED), registry, mock(ClamavClient.class));

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).verifyComplete();

        assertMeters(registry, 0, 0, 0, 0, 0, 0);
        assertThat(availableGauge(registry)).isEqualTo(0.0);
    }

    @Test
    void scan_infected_isBlocked_evenWithFailModeOpen() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class)))
                .thenReturn(new ScanResult.VirusFound(Map.of("stream", List.of("Eicar-Test-Signature"))));
        var service = newService(props(true, FailMode.OPEN), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).expectError(InfectedFileException.class).verify();
    }

    @Test
    void scan_timeout_givesUnavailable_withFailModeClosed() throws InterruptedException {
        var release = new CountDownLatch(1);
        var client = mock(ClamavClient.class);
        doAnswer(inv -> { release.await(10, TimeUnit.SECONDS); return ScanResult.OK.INSTANCE; })
                .when(client).scan(any(InputStream.class));
        var registry = registry();
        var service = newService(propsWithScanTimeout(FailMode.CLOSED, Duration.ofMillis(200)),
                registry, client);
        try {
            StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                    .expectErrorSatisfies(err -> {
                        assertThat(err).isInstanceOf(AntivirusUnavailableException.class);
                        assertThat(err.getCause()).isInstanceOf(java.util.concurrent.TimeoutException.class);
                    })
                    .verify(Duration.ofSeconds(5));
            assertThat(service.isAvailable()).isFalse();
            assertMeters(registry, 0, 0, 1, 0, 0, 0);
        } finally {
            release.countDown();
        }
    }

    @Test
    void scan_timeout_letsUploadThrough_withFailModeOpen() throws InterruptedException {
        var release = new CountDownLatch(1);
        var client = mock(ClamavClient.class);
        doAnswer(inv -> { release.await(10, TimeUnit.SECONDS); return ScanResult.OK.INSTANCE; })
                .when(client).scan(any(InputStream.class));
        var service = newService(propsWithScanTimeout(FailMode.OPEN, Duration.ofMillis(200)),
                registry(), client);
        try {
            StepVerifier.create(service.scan(PAYLOAD, FILENAME)).expectComplete().verify(Duration.ofSeconds(5));
            assertThat(service.isAvailable()).isFalse();
        } finally {
            release.countDown();
        }
    }

    @Test
    void scan_infected_marksAvailable() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).ping();
        when(client.scan(any(InputStream.class)))
                .thenReturn(new ScanResult.VirusFound(Map.of("stream", List.of("Eicar-Test-Signature"))));
        var service = newService(props(true, FailMode.CLOSED), registry(), client);
        assertThat(service.isAvailable()).isFalse();

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).expectError(InfectedFileException.class).verify();

        // Un verdict, même positif, prouve que clamd répond.
        assertThat(service.isAvailable()).isTrue();
    }

    @Test
    void scan_failure_marksUnavailable_withFailModeOpen() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).scan(any(InputStream.class));
        var service = newService(props(true, FailMode.OPEN), registry(), client);
        assertThat(service.isAvailable()).isTrue();

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).verifyComplete();

        assertThat(service.isAvailable()).isFalse();
    }

    @Test
    void scan_sendsExactlyTheUploadedBytes() {
        var payload = new byte[100_000];
        new java.util.Random(42).nextBytes(payload);
        var received = new java.util.concurrent.atomic.AtomicReference<byte[]>();
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenAnswer(inv -> {
            received.set(inv.<InputStream>getArgument(0).readAllBytes());
            return ScanResult.OK.INSTANCE;
        });
        var service = newService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(payload, FILENAME)).verifyComplete();

        assertThat(received.get()).isEqualTo(payload);
    }

    @Test
    void scan_infected_mergesSignaturesOfAllStreams_inOrder_withoutDuplicates() {
        var found = new java.util.LinkedHashMap<String, java.util.Collection<String>>();
        found.put("stream", List.of("Sig.A", "Sig.B"));
        found.put("other", List.of("Sig.B", "Sig.C"));
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenReturn(new ScanResult.VirusFound(found));
        var service = newService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .expectErrorSatisfies(err -> assertThat(((InfectedFileException) err).signatures())
                        .containsExactly("Sig.A", "Sig.B", "Sig.C"))
                .verify();
    }

    // --- Lignes de log figées (Task 105.140) : elles peuvent alimenter des alertes.

    private ListAppender<ILoggingEvent> avLog;
    private Logger avLogger;

    @BeforeEach
    void attachLogAppender() {
        avLogger = (Logger) LoggerFactory.getLogger("antivirus");
        avLog = new ListAppender<>();
        avLog.start();
        avLogger.addAppender(avLog);
    }

    @AfterEach
    void detachLogAppender() {
        avLogger.detachAppender(avLog);
    }

    private List<String> logLines(Level level) {
        return avLog.list.stream().filter(e -> e.getLevel() == level)
                .map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void log_readyAtStartup_andMalwareDetected() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class)))
                .thenReturn(new ScanResult.VirusFound(Map.of("stream", List.of("Eicar-Test-Signature"))));
        var service = newService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).expectError(InfectedFileException.class).verify();

        assertThat(logLines(Level.INFO)).containsExactly("Antivirus ready host=localhost port=3310");
        assertThat(logLines(Level.WARN))
                .containsExactly("Malware detected filename=facture.pdf signatures=[Eicar-Test-Signature]");
    }

    @Test
    void log_malwareDetected_withIstag_whenTheScannerGivesOne() {
        // Moteur icap : l'ISTag (version des signatures) suit le verdict dans le log (REQ-016).
        var scanner = mock(MalwareScanner.class);
        when(scanner.probe()).thenReturn(reactor.core.publisher.Mono.just(ProbeResult.UP));
        when(scanner.describe()).thenReturn("host=icap.test port=1344 service=avscan tls=false");
        when(scanner.scan(any(), any())).thenReturn(reactor.core.publisher.Mono.just(
                new ScanVerdict.Infected(List.of("Sig.A"), "\"CI0001-abc\"")));
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry(), scanner);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).expectError(InfectedFileException.class).verify();

        assertThat(logLines(Level.WARN))
                .containsExactly("Malware detected filename=facture.pdf signatures=[Sig.A] istag=\"CI0001-abc\"");
    }

    @Test
    void log_scanFailed() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).scan(any(InputStream.class));
        var service = newService(props(true, FailMode.OPEN), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME)).verifyComplete();

        assertThat(logLines(Level.ERROR)).hasSize(1).first().asString()
                .startsWith("Antivirus scan failed filename=facture.pdf error=");
    }

    @Test
    void log_unreachable_andClientRebuilt() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).ping();
        var service = newService(props(true, FailMode.CLOSED), registry(), client);
        service.reprobeAvailability();

        assertThat(logLines(Level.WARN)).hasSize(2)
                .allSatisfy(l -> assertThat(l).startsWith("Antivirus unreachable host=localhost port=3310 error="));
        assertThat(logLines(Level.INFO))
                .containsExactly("Antivirus client rebuilt — next probe will retry with a fresh DNS resolution");
    }

    @Test
    void log_probeTimeout() throws InterruptedException {
        var release = new CountDownLatch(1);
        var client = mock(ClamavClient.class);
        doAnswer(inv -> release.await(10, TimeUnit.SECONDS)).when(client).ping();
        try {
            newService(props(Duration.ofMillis(200)), registry(), client);
            assertThat(logLines(Level.WARN))
                    .containsExactly("Antivirus probe timeout host=localhost port=3310 timeout=PT0.2S");
        } finally {
            release.countDown();
        }
    }

    @Test
    void log_disabled() {
        newService(props(false, FailMode.CLOSED), registry(), mock(ClamavClient.class));

        assertThat(logLines(Level.INFO)).containsExactly(
                "Antivirus disabled (app.antivirus.enabled=false) — uploads will proceed without AV scan");
    }

    @Test
    void reprobe_isNoOp_whenDisabled() {
        var client = mock(ClamavClient.class);
        var service = newService(props(false, FailMode.CLOSED), registry(), client);

        service.reprobeAvailability();

        verify(client, never()).ping();
        assertThat(service.isAvailable()).isFalse();
    }
}
