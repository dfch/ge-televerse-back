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
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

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

    private FakeIcapServer server;

    @BeforeEach
    void start() {
        server = FakeIcapServer.start();
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private void probeWithCanary(byte[] canaryReply) {
        server.enqueue(Script.options(OPTIONS));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), canaryReply));
    }

    private AntivirusService service(FailMode failMode, MeterRegistry registry) {
        var props = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(2), Duration.ofSeconds(5),
                DataSize.ofMegabytes(60), failMode, Duration.ofSeconds(30));
        var scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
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
    }

    @Test
    void cleanCanary_failModeClosed_refusesUploads_untilAnInfectedCanary() {
        var registry = new SimpleMeterRegistry();
        probeWithCanary(NO_ENGINE_204);
        var service = service(FailMode.CLOSED, registry);

        assertThat(service.isAvailable()).isFalse();
        assertThat(gauge(registry)).isEqualTo(0.0);
        // Aucune connexion de scan : le refus vient de l'état « ne scanne pas ».
        int before = server.connections().size();
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf"))
                .expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
        assertThat(server.connections()).hasSize(before);

        // Le serveur scanne à nouveau : le re-probe suivant voit le canari infecté.
        probeWithCanary(INFECTED);
        service.reprobeAvailability();
        assertThat(service.isAvailable()).isTrue();
        server.enqueue(Script.script().replyAndClose(lastChunk(1), CLEAN_204));
        StepVerifier.create(service.scan("doc".getBytes(), "f.pdf")).verifyComplete();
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
