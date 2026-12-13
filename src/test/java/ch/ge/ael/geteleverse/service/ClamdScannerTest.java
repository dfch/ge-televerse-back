// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Protocole clamd seul, sans la politique d'{@link AntivirusService} : traduction
 * des {@link ScanResult} en {@link ScanVerdict}, PING borné et reconstruction
 * du client (feat-1-icap-antivirus Task 110.125).
 */
class ClamdScannerTest {

    private static final byte[] PAYLOAD = "hello".getBytes();

    private static AntivirusProperties props(Duration timeout) {
        return new AntivirusProperties(true, null, "clamd.test", 3310, timeout, Duration.ofSeconds(2),
                DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
    }

    private static ClamdScanner scanner(ClamavClient client) {
        return new ClamdScanner(props(Duration.ofSeconds(2)), () -> client);
    }

    private static CommunicationException refused() {
        return new CommunicationException(new SocketException("Connection refused"));
    }

    @Test
    void scan_ok_isClean() {
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenReturn(ScanResult.OK.INSTANCE);

        StepVerifier.create(scanner(client).scan(PAYLOAD, "f.pdf"))
                .expectNext(ScanVerdict.Clean.INSTANCE)
                .verifyComplete();
    }

    @Test
    void scan_virusFound_isInfected_withMergedSignatures() {
        var found = new LinkedHashMap<String, java.util.Collection<String>>();
        found.put("stream", List.of("Sig.A", "Sig.B"));
        found.put("other", List.of("Sig.B", "Sig.C"));
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenReturn(new ScanResult.VirusFound(found));

        StepVerifier.create(scanner(client).scan(PAYLOAD, "f.pdf"))
                .assertNext(v -> assertThat(v).isEqualTo(new ScanVerdict.Infected(List.of("Sig.A", "Sig.B", "Sig.C"))))
                .verifyComplete();
    }

    @Test
    void scan_libraryFailure_isAnError_notAVerdict() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).scan(any(InputStream.class));

        StepVerifier.create(scanner(client).scan(PAYLOAD, "f.pdf"))
                .expectError(CommunicationException.class)
                .verify();
    }

    @Test
    void scan_runsOffTheCallingThread() {
        var client = mock(ClamavClient.class);
        var thread = new java.util.concurrent.atomic.AtomicReference<String>();
        when(client.scan(any(InputStream.class))).thenAnswer(inv -> {
            thread.set(Thread.currentThread().getName());
            return ScanResult.OK.INSTANCE;
        });

        StepVerifier.create(scanner(client).scan(PAYLOAD, "f.pdf")).expectNextCount(1).verifyComplete();

        // Appel bloquant de la lib : sur boundedElastic, jamais sur la boucle d'événements.
        assertThat(thread.get()).startsWith("boundedElastic-");
    }

    @Test
    void probe_up_whenPingAnswers() {
        StepVerifier.create(scanner(mock(ClamavClient.class)).probe())
                .expectNext(ProbeResult.UP)
                .verifyComplete();
    }

    @Test
    void probe_down_notAnError_whenPingFails() {
        var client = mock(ClamavClient.class);
        doThrow(refused()).when(client).ping();

        StepVerifier.create(scanner(client).probe())
                .expectNext(ProbeResult.DOWN)
                .verifyComplete();
    }

    @Test
    void probe_down_withinTimeout_whenPingHangs() throws InterruptedException {
        var release = new CountDownLatch(1);
        var client = mock(ClamavClient.class);
        doAnswer(inv -> release.await(10, TimeUnit.SECONDS)).when(client).ping();
        try {
            StepVerifier.create(new ClamdScanner(props(Duration.ofMillis(200)), () -> client).probe())
                    .expectNext(ProbeResult.DOWN)
                    .expectComplete()
                    .verify(Duration.ofSeconds(5));
        } finally {
            release.countDown();
        }
    }

    @Test
    void refreshAfterFailedProbe_usesANewClient() {
        var stale = mock(ClamavClient.class);
        var fresh = mock(ClamavClient.class);
        var clients = new ArrayDeque<>(List.of(stale, fresh));
        var scanner = new ClamdScanner(props(Duration.ofSeconds(2)), clients::poll);

        scanner.refreshAfterFailedProbe();
        StepVerifier.create(scanner.probe()).expectNext(ProbeResult.UP).verifyComplete();

        verify(fresh).ping();
        verify(stale, never()).ping();
    }

    @Test
    void refreshAfterFailedProbe_keepsTheClient_whenFactoryGivesNone() {
        var client = mock(ClamavClient.class);
        var clients = new ArrayDeque<ClamavClient>();
        clients.add(client);
        var scanner = new ClamdScanner(props(Duration.ofSeconds(2)), clients::poll);

        scanner.refreshAfterFailedProbe();
        StepVerifier.create(scanner.probe()).expectNext(ProbeResult.UP).verifyComplete();

        verify(client).ping();
    }

    @Test
    void describe_namesHostAndPort() {
        assertThat(scanner(mock(ClamavClient.class)).describe()).isEqualTo("host=clamd.test port=3310");
    }
}
