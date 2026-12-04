package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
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
        return new AntivirusProperties(
                enabled,
                "localhost",
                3310,
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                DataSize.ofMegabytes(60),
                failMode,
                Duration.ofSeconds(30)
        );
    }

    private MeterRegistry registry() {
        return new SimpleMeterRegistry();
    }

    @Test
    void scan_returnsEmpty_whenClean() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenReturn(ScanResult.OK.INSTANCE);
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .verifyComplete();
        assertThat(service.isAvailable()).isTrue();
    }

    @Test
    void scan_emitsInfectedFileException_whenVirusFound() {
        var client = mock(ClamavClient.class);
        var virus = new ScanResult.VirusFound(Map.of("stream", List.of("Eicar-Test-Signature")));
        when(client.scan(any(InputStream.class))).thenReturn(virus);
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry(), client);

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
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry(), client);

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
        var service = new AntivirusService(props(true, FailMode.OPEN), registry(), client);

        StepVerifier.create(service.scan(PAYLOAD, FILENAME))
                .verifyComplete();
    }

    @Test
    void scan_isNoOp_whenDisabled() {
        var client = mock(ClamavClient.class);
        var service = new AntivirusService(props(false, FailMode.CLOSED), registry(), client);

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
        return new AntivirusProperties(true, "localhost", 3310, timeout, Duration.ofSeconds(2),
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
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry, client);

        verify(client, times(1)).ping();
        assertThat(service.isAvailable()).isTrue();
        assertThat(availableGauge(registry)).isEqualTo(1.0);
    }

    @Test
    void startupProbe_marksUnavailable_whenPingFails() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).ping();
        var registry = registry();
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry, client);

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
            var service = new AntivirusService(props(Duration.ofMillis(200)), registry(), client);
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
        new AntivirusService(props(true, FailMode.CLOSED), registry(),
                () -> { calls.incrementAndGet(); return client; });

        // Seul le re-probe reconstruit le client ; le démarrage le crée une fois.
        assertThat(calls).hasValue(1);
    }

    @Test
    void reprobe_updatesAvailability_inBothDirections() {
        var client = mock(ClamavClient.class);
        var registry = registry();
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry, client);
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
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry(), clients::poll);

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
        var service = new AntivirusService(props(true, FailMode.CLOSED), registry(),
                () -> { calls.incrementAndGet(); return client; });

        service.reprobeAvailability();
        service.reprobeAvailability();

        assertThat(calls).hasValue(1);
        verify(client, times(3)).ping();
    }

    @Test
    void reprobe_isNoOp_whenDisabled() {
        var client = mock(ClamavClient.class);
        var service = new AntivirusService(props(false, FailMode.CLOSED), registry(), client);

        service.reprobeAvailability();

        verify(client, never()).ping();
        assertThat(service.isAvailable()).isFalse();
    }
}
