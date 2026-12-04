package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.service.AntivirusService;
import ch.ge.ael.geteleverse.service.ProbeResult;
import ch.ge.ael.geteleverse.testutil.IcapTestEndpoint;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import reactor.test.StepVerifier;

import java.time.Duration;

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
}
