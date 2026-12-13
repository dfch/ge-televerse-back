// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer.Script;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;
import xyz.capybara.clamav.ClamavClient;
import xyz.capybara.clamav.commands.scan.result.ScanResult;

import java.io.InputStream;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.Trigger.lastChunk;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.recorded;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Aucun appel bloquant sur un thread de boucle d'événements
 * (feat-1-icap-antivirus ACC-008, AGENTS.md « Reactive only »). Les threads
 * Netty et {@code parallel} de Reactor sont marqués non bloquants : Reactor y
 * refuse ses propres appels bloquants ({@code block()}, {@code blockFirst()},
 * {@code blockLast()}, {@code toIterable()}...), donc un tel appel caché ferait
 * échouer ces tests. Les noms de threads relevés montrent en plus où tourne
 * chaque étape (appel à clamd sur {@code boundedElastic}, échange ICAP sur les
 * threads Netty).
 *
 * <p>Limite (constat R2-7 de la seconde revue) : une E/S bloquante du JDK
 * ({@code InputStream.read}, {@code Socket.connect}, {@code Thread.sleep},
 * {@code Future.get}...) sur ces threads n'est pas détectée : Reactor ne la voit
 * pas, et la détecter demanderait un agent comme BlockHound, une dépendance de
 * test que ACC-009 exclut. Ce point repose sur la relecture du code.</p>
 */
class AntivirusThreadsTest {

    private static AntivirusProperties props() {
        return new AntivirusProperties(true, null, "h", 1, Duration.ofSeconds(2), Duration.ofSeconds(5),
                DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30));
    }

    @Test
    void clamd_libraryCall_runsOnBoundedElastic_evenWhenSubscribedFromANonBlockingThread() {
        var thread = new AtomicReference<String>();
        var client = mock(ClamavClient.class);
        when(client.scan(any(InputStream.class))).thenAnswer(inv -> {
            thread.set(Thread.currentThread().getName());
            return ScanResult.OK.INSTANCE;
        });
        var service = new AntivirusService(props(), new SimpleMeterRegistry(), new ClamdScanner(props(), () -> client));

        StepVerifier.create(service.scan("x".getBytes(), "f.pdf").subscribeOn(Schedulers.parallel()))
                .verifyComplete();

        assertThat(thread.get()).startsWith("boundedElastic-");
    }

    @Test
    void icap_scan_completesFromANonBlockingThread_onNonBlockingThreadsOnly() {
        try (var server = FakeIcapServer.start()) {
            // Probe réussi d'abord : avant un canari infecté, aucun scan ne part (REQ-017).
            server.enqueue(Script.options(recorded("options").get(0)));
            server.enqueue(Script.script().replyAndClose(lastChunk(1), recorded("infected-ieof").get(1)));
            server.enqueue(Script.script().replyAndClose(lastChunk(1), recorded("clean-ieof").get(1)));
            var scanner = new IcapScanner(props(), new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                    new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
            Set<String> threads = ConcurrentHashMap.newKeySet();

            StepVerifier.create(scanner.scan("x".getBytes(), "f.pdf")
                            .doOnEach(signal -> threads.add(Thread.currentThread().getName()))
                            .subscribeOn(Schedulers.parallel()))
                    .expectNext(ScanVerdict.Clean.INSTANCE)
                    .verifyComplete();

            assertThat(threads).isNotEmpty().allSatisfy(name ->
                    assertThat(name).matches("(reactor-tcp-.*|parallel-.*)"));
        }
    }

    @Test
    void icap_probe_withCanary_completesFromANonBlockingThread_onNonBlockingThreadsOnly() {
        try (var server = FakeIcapServer.start()) {
            server.enqueue(Script.options(recorded("options").get(0)));
            server.enqueue(Script.script().replyAndClose(lastChunk(1), recorded("infected-ieof").get(1)));
            var scanner = new IcapScanner(props(), new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                    new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            Set<String> threads = ConcurrentHashMap.newKeySet();

            // OPTIONS, contrôles et canari s'enchaînent sur ces threads : un block() caché y lèverait.
            StepVerifier.create(scanner.probe()
                            .doOnEach(signal -> threads.add(Thread.currentThread().getName()))
                            .subscribeOn(Schedulers.parallel()))
                    .expectNext(ProbeResult.UP)
                    .verifyComplete();

            assertThat(server.connections()).hasSize(2);
            assertThat(threads).isNotEmpty().allSatisfy(name ->
                    assertThat(name).matches("(reactor-tcp-.*|parallel-.*)"));
        }
    }

    @Test
    void serviceProbe_isSynchronous_andRefusedOnANonBlockingThread() {
        // Le probe d'AntivirusService attend son résultat : il tourne au démarrage et sur le
        // thread du re-probe planifié. Lancé par erreur sur une boucle d'événements, il échoue
        // bruyamment au lieu de la bloquer.
        var scanner = mock(MalwareScanner.class);
        when(scanner.probe()).thenReturn(Mono.just(ProbeResult.UP).delayElement(Duration.ofMillis(50)));
        when(scanner.describe()).thenReturn("mock");
        var service = new AntivirusService(props(), new SimpleMeterRegistry(), scanner);

        var error = new AtomicReference<Throwable>();
        Mono.fromRunnable(service::reprobeAvailability)
                .subscribeOn(Schedulers.parallel())
                .doOnError(error::set)
                .onErrorComplete()
                .block(Duration.ofSeconds(5));

        assertThat(error.get()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("blocking, which is not supported in thread parallel-");
    }
}
