// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.testutil.AntivirusLogCapture;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.util.unit.DataSize;
import xyz.capybara.clamav.ClamavClient;
import xyz.capybara.clamav.CommunicationException;

import java.net.SocketException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * Probe clamd vu de l'extérieur (constat S7 de la revue) : {@link ClamdScanner#probe()}
 * ne bloque plus le thread qui s'y abonne, et {@link AntivirusService}, qui attend
 * le résultat, garde les mêmes bornes, les mêmes lignes de log et le même
 * comportement sur interruption. Tout sauf {@link #probe_doesNotBlockItsSubscriber()}
 * passait déjà avant ce changement.
 */
class ClamdProbeTest {

    private AntivirusLogCapture logs;
    private ListAppender<ILoggingEvent> reactorLog;
    private Logger reactorLogger;

    @BeforeEach
    void attach() {
        logs = AntivirusLogCapture.start();
        // Une erreur perdue par Reactor (onErrorDropped) sort sur ce logger, en ERROR.
        reactorLogger = (Logger) LoggerFactory.getLogger("reactor.core.publisher.Operators");
        reactorLog = new ListAppender<>();
        reactorLog.start();
        reactorLogger.addAppender(reactorLog);
    }

    @AfterEach
    void detach() {
        reactorLogger.detachAppender(reactorLog);
        logs.close();
    }

    private static AntivirusProperties props(Duration timeout) {
        return new AntivirusProperties(true, null, "clamd.test", 3310, timeout, Duration.ofSeconds(2),
                DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
    }

    private static AntivirusService service(Duration timeout, ClamavClient client) {
        var props = props(timeout);
        return new AntivirusService(props, new SimpleMeterRegistry(), new ClamdScanner(props, () -> client));
    }

    @Test
    void probe_doesNotBlockItsSubscriber() throws Exception {
        var release = new CountDownLatch(1);
        var pingThread = new AtomicReference<String>();
        var client = mock(ClamavClient.class);
        doAnswer(inv -> {
            pingThread.set(Thread.currentThread().getName());
            return release.await(10, TimeUnit.SECONDS);
        }).when(client).ping();

        // L'abonnement rend la main alors que le PING n'a pas répondu : il n'est relâché
        // qu'ensuite. Un probe qui bloquait son abonné attendait ici le timeout, et rendait DOWN.
        var result = new ClamdScanner(props(Duration.ofSeconds(1)), () -> client).probe().toFuture();
        release.countDown();

        assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(ProbeResult.UP);
        assertThat(pingThread.get()).isNotEqualTo(Thread.currentThread().getName());
    }

    @Test
    void failedPing_logsTheLibraryMessage() {
        var client = mock(ClamavClient.class);
        doThrow(new CommunicationException(new SocketException("Connection refused"))).when(client).ping();

        assertThat(service(Duration.ofSeconds(2), client).isAvailable()).isFalse();

        // Le message de l'exception de la lib, pas celui de sa cause (« Connection refused »).
        assertThat(logs.lines(Level.WARN)).containsExactly("Antivirus unreachable host=clamd.test port=3310 "
                + "error=Error while communicating with the server");
    }

    @Test
    void failedPing_withoutMessage_logsTheExceptionName() {
        var client = mock(ClamavClient.class);
        doThrow(new IllegalStateException()).when(client).ping();

        assertThat(service(Duration.ofSeconds(2), client).isAvailable()).isFalse();

        assertThat(logs.lines(Level.WARN))
                .containsExactly("Antivirus unreachable host=clamd.test port=3310 error=IllegalStateException");
    }

    @Test
    void pingThatFailsAfterTheTimeout_isSilent() throws InterruptedException {
        // SYN blackholé : le PING échoue bien après le timeout du probe. Rien d'autre que
        // la ligne de timeout ne doit sortir, ni du scanner ni de Reactor.
        var release = new CountDownLatch(1);
        var failed = new CountDownLatch(1);
        var client = mock(ClamavClient.class);
        doAnswer(inv -> {
            try {
                // Sans interruption possible, comme un connect() bloqué.
                while (!release.await(10, TimeUnit.SECONDS)) {
                    Thread.onSpinWait();
                }
            } catch (InterruptedException e) {
                release.await(10, TimeUnit.SECONDS);
            }
            failed.countDown();
            throw new CommunicationException(new SocketException("Connection timed out"));
        }).when(client).ping();

        assertThat(service(Duration.ofMillis(200), client).isAvailable()).isFalse();
        release.countDown();
        assertThat(failed.await(5, TimeUnit.SECONDS)).isTrue();
        // Laisse le temps à l'erreur tardive d'arriver là où elle serait journalisée.
        Thread.sleep(200);

        assertThat(logs.lines(Level.WARN))
                .containsExactly("Antivirus probe timeout host=clamd.test port=3310 timeout=PT0.2S");
        assertThat(logs.lines(Level.ERROR)).isEmpty();
        assertThat(reactorLog.list).isEmpty();
    }

    @Test
    void interruptedReprobe_isDown_logsIt_keepsTheInterruptFlag_andRebuildsTheClient() throws InterruptedException {
        // Arrêt de l'application : le thread du re-probe planifié est interrompu pendant qu'il attend.
        var pinging = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var hang = new AtomicBoolean();
        var client = mock(ClamavClient.class);
        doAnswer(inv -> {
            if (hang.get()) {
                pinging.countDown();
                release.await(10, TimeUnit.SECONDS);
            }
            return null;
        }).when(client).ping();
        var service = service(Duration.ofSeconds(5), client);
        assertThat(service.isAvailable()).isTrue();
        hang.set(true);

        var thrown = new AtomicReference<Throwable>();
        var flag = new AtomicBoolean();
        var reprobe = new Thread(() -> {
            try {
                service.reprobeAvailability();
            } catch (Throwable t) {
                thrown.set(t);
            }
            flag.set(Thread.currentThread().isInterrupted());
        }, "reprobe-test");
        reprobe.start();
        try {
            assertThat(pinging.await(5, TimeUnit.SECONDS)).isTrue();
            reprobe.interrupt();
            reprobe.join(2000);

            // Rendu avant le timeout de 5 s, sans exception, drapeau d'interruption gardé.
            assertThat(reprobe.isAlive()).isFalse();
            assertThat(thrown.get()).isNull();
            assertThat(flag.get()).isTrue();
            assertThat(service.isAvailable()).isFalse();
            assertThat(logs.lines(Level.WARN)).containsExactly("Antivirus probe interrupted host=clamd.test port=3310");
            assertThat(logs.lines(Level.INFO)).containsExactly("Antivirus ready host=clamd.test port=3310",
                    "Antivirus client rebuilt — next probe will retry with a fresh DNS resolution");
        } finally {
            release.countDown();
        }
    }
}
