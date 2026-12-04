package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.EicarCanary;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer.Script;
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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.Trigger.lastChunk;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.recorded;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sonde canari EICAR (REQ-017) contre le faux serveur : feat-1-icap-antivirus
 * ACC-020, partie faux serveur (la partie vraie pile est {@code IcapNoEngineLiveTest}).
 */
class IcapCanaryTest {

    private static final byte[] OPTIONS = recorded("options").get(0);
    private static final byte[] INFECTED = recorded("infected-ieof").get(1);
    // Réponse de c-icap démarré sans moteur, même pour un fichier infecté.
    private static final byte[] NO_ENGINE_204 = recorded("no-engine-infected-ieof").get(1);
    private static final byte[] CLEAN_204 = recorded("clean-ieof").get(1);
    // 500 de c-icap quand clamd tombe pendant qu'il tourne : panne technique, pas un verdict.
    private static final byte[] SERVER_ERROR = recorded("engine-down-ieof").get(1);

    private FakeIcapServer server;
    private IcapScanner scanner;
    private ListAppender<ILoggingEvent> logs;
    private Logger logger;

    @BeforeEach
    void start() {
        server = FakeIcapServer.start();
        logger = (Logger) LoggerFactory.getLogger("antivirus");
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void stop() {
        logger.detachAppender(logs);
        server.close();
    }

    private List<String> lines(Level level) {
        return logs.list.stream().filter(e -> e.getLevel() == level).map(ILoggingEvent::getFormattedMessage).toList();
    }

    private void probeWithCanary(byte[] canaryReply) {
        server.enqueue(Script.options(OPTIONS));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), canaryReply));
    }

    private AntivirusService service(FailMode failMode, MeterRegistry registry) {
        return service(failMode, registry, Duration.ofSeconds(2));
    }

    private AntivirusService service(FailMode failMode, MeterRegistry registry, Duration timeout) {
        var props = new AntivirusProperties(true, null, null, 0, timeout, Duration.ofSeconds(5),
                DataSize.ofMegabytes(60), failMode, Duration.ofSeconds(30));
        scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
        return new AntivirusService(props, registry, scanner);
    }

    private static double gauge(MeterRegistry r) {
        return r.get("televerse.av.available").gauge().value();
    }

    private static long scans(MeterRegistry r) {
        return r.get("televerse.av.scan.duration").timers().stream().mapToLong(t -> t.count()).sum();
    }

    @Test
    void infectedCanary_keepsTheServiceAvailable_andUploadsAreScanned() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(INFECTED);
        var service = service(FailMode.CLOSED, registry);

        assertThat(service.isAvailable()).isTrue();
        assertThat(gauge(registry)).isEqualTo(1.0);
        // Le canari a bien envoyé EICAR, dans le preview, avec « 0; ieof ».
        assertThat(server.connections().get(1).receivedText())
                .contains(new String(EicarCanary.bytes(), StandardCharsets.ISO_8859_1) + "\r\n0; ieof\r\n\r\n");

        server.enqueue(Script.script().replyAndClose(lastChunk(1), CLEAN_204));
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf")).verifyComplete();
        // « detected again » ne sort qu'après un canari propre.
        assertThat(lines(Level.INFO)).noneMatch(l -> l.startsWith("Antivirus canary"));
    }

    @Test
    void cleanCanary_failModeClosed_refusesUploads_untilAnInfectedCanary() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(NO_ENGINE_204);
        var service = service(FailMode.CLOSED, registry);

        assertThat(service.isAvailable()).isFalse();
        assertThat(gauge(registry)).isEqualTo(0.0);
        // Ligne figée : l'exploitation peut alerter dessus (ACC-020).
        assertThat(lines(Level.ERROR)).contains(("Antivirus canary found clean host=127.0.0.1 port=%d — the ICAP "
                + "server lets files through without scanning (engine missing?); uploads are refused as unavailable")
                .formatted(server.port()));
        // Aucune connexion de scan : le refus vient de l'état « ne scanne pas ».
        int before = server.connections().size();
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf"))
                .expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
        assertThat(server.connections()).hasSize(before);

        // Le serveur scanne à nouveau : le re-probe suivant voit le canari infecté.
        probeWithCanary(INFECTED);
        service.reprobeAvailability();
        assertThat(service.isAvailable()).isTrue();
        assertThat(lines(Level.INFO)).contains(("Antivirus canary detected again host=127.0.0.1 port=%d — uploads "
                + "are scanned again").formatted(server.port()));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), CLEAN_204));
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf")).verifyComplete();
    }

    // REQ-017 : un serveur jamais vérifié ne rend pas de verdict propre.

    @Test
    void startupCanaryWithoutVerdict_refusesUploads_untilAnInfectedCanary() {
        var registry = new SimpleMeterRegistry();
        // Démarrage : l'OPTIONS répond, le canari tombe en panne technique.
        probeWithCanary(SERVER_ERROR);
        var service = service(FailMode.CLOSED, registry);
        assertThat(service.isAvailable()).isFalse();
        assertThat(scanner.verified()).isFalse();
        assertThat(scanner.notScanning()).isFalse();

        int before = server.connections().size();
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf"))
                .expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
        assertThat(server.connections()).hasSize(before);
        assertThat(lines(Level.ERROR)).contains("Antivirus scan failed filename=f.pdf error=the ICAP server is not "
                + "verified yet (no infected EICAR canary since startup)");

        probeWithCanary(INFECTED);
        service.reprobeAvailability();
        assertThat(service.isAvailable()).isTrue();
        server.enqueue(Script.script().replyAndClose(lastChunk(1), CLEAN_204));
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf")).verifyComplete();
    }

    // REQ-017 : une panne technique du canari fait échouer le probe sans changer l'état « ne scanne pas ».

    @Test
    void canaryTimeout_failsTheProbe_butUploadsAreStillScanned() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(INFECTED);
        var service = service(FailMode.CLOSED, registry, Duration.ofMillis(500));
        assertThat(service.isAvailable()).isTrue();

        // Re-probe : l'OPTIONS répond, le canari reste sans réponse.
        server.enqueue(Script.options(OPTIONS));
        server.enqueue(Script.script());
        service.reprobeAvailability();

        assertThat(service.isAvailable()).isFalse();
        assertThat(gauge(registry)).isEqualTo(0.0);
        assertThat(scanner.notScanning()).isFalse();
        assertThat(lines(Level.WARN)).contains(
                "Antivirus canary timeout host=127.0.0.1 port=%d timeout=PT0.5S".formatted(server.port()));
        // Un canari sans verdict ne dit pas que le serveur laisse passer : l'upload suivant est scanné.
        server.enqueue(Script.script().replyAndClose(lastChunk(1), CLEAN_204));
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf")).verifyComplete();
    }

    @Test
    void canaryTechnicalFailure_afterACleanCanary_keepsUploadsRefused() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(NO_ENGINE_204);
        var service = service(FailMode.CLOSED, registry);
        assertThat(scanner.notScanning()).isTrue();

        probeWithCanary(SERVER_ERROR);
        service.reprobeAvailability();

        assertThat(service.isAvailable()).isFalse();
        assertThat(scanner.notScanning()).isTrue();
        assertThat(lines(Level.WARN)).anySatisfy(l -> assertThat(l)
                .startsWith("Antivirus canary failed host=127.0.0.1 port=" + server.port())
                .contains("ICAP status 500"));
        int before = server.connections().size();
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf"))
                .expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
        assertThat(server.connections()).hasSize(before);
    }

    @Test
    void cleanCanary_failModeOpen_letsUploadsThrough() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(NO_ENGINE_204);
        var service = service(FailMode.OPEN, registry);

        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf")).verifyComplete();
        assertThat(service.isAvailable()).isFalse();
    }

    @Test
    void canary_changesNoScanMeter() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(INFECTED);
        var service = service(FailMode.CLOSED, registry);
        probeWithCanary(NO_ENGINE_204);
        service.reprobeAvailability();

        assertThat(scans(registry)).isZero();
        assertThat(registry.get("televerse.av.infections.total").counter().count()).isZero();
        assertThat(registry.get("televerse.av.scan.bytes").summary().count()).isZero();
    }
}
