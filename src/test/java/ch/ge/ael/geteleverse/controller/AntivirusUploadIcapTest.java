package ch.ge.ael.geteleverse.controller;

import ch.ge.ael.geteleverse.service.icap.EicarCanary;
import ch.ge.ael.geteleverse.testutil.IcapTestEndpoint;
import ch.qos.logback.classic.Level;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.JPEG;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.PDF;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.PNG;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.TIFF;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.UNKNOWN;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.concat;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.file;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.upload;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/**
 * Antivirus ICAP par l'endpoint d'upload, contre la vraie pile c-icap + ClamAV
 * ({@code src/test/docker/icap/}, {@code ICAP_TEST_ENDPOINT}) : feat-1-icap-antivirus
 * ACC-007. Sauté sans pile, sauf avec {@code -Dicap.it.required=true} (ACC-017).
 */
@SpringBootTest(classes = AntivirusUploadSupport.SlimApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {"app.security.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration",
                "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://test.invalid/jwks",
                "app.antivirus.enabled=true", "app.antivirus.timeout=PT3S", "app.antivirus.scan-timeout=PT60S",
                "app.antivirus.engine=icap"})
class AntivirusUploadIcapTest extends AntivirusUploadTestBase {

    private static final byte[] MARKER = "GE-TELEVERSE-ICAP-TEST-MARKER-7f3c9a2e5b1d4068".getBytes(StandardCharsets.US_ASCII);
    private static final String MARKER_SIGNATURE = "Televerse.Test.IcapMarker.UNOFFICIAL";

    /**
     * Par test et non en {@code @BeforeAll} : un abandon de classe n'apparaît pas
     * comme « sauté » dans le rapport Surefire, les tests y disparaissent.
     */
    @BeforeEach
    void requireStack() {
        IcapTestEndpoint.require();
    }

    /**
     * Sans pile, un point de connexion fermé (port 1) laisse le contexte démarrer ;
     * chaque test est ensuite sauté par {@link #requireStack()}.
     */
    @DynamicPropertySource
    static void icapEndpoint(DynamicPropertyRegistry registry) {
        var endpoint = System.getenv(IcapTestEndpoint.ENV);
        boolean set = endpoint != null && endpoint.lastIndexOf(':') > 0;
        registry.add("app.antivirus.icap.host", () -> set ? endpoint.substring(0, endpoint.lastIndexOf(':')) : "127.0.0.1");
        registry.add("app.antivirus.icap.port", () -> set ? endpoint.substring(endpoint.lastIndexOf(':') + 1) : "1");
    }

    static Stream<Arguments> formats() {
        return Stream.of(
                Arguments.of("doc.pdf", PDF),
                Arguments.of("photo.jpg", JPEG),
                Arguments.of("scan.png", PNG),
                Arguments.of("scan.tiff", TIFF),
                // Extension autorisée, contenu qu'aucun type de c-icap ne reconnaît.
                Arguments.of("unknown.jpg", UNKNOWN));
    }

    private void assertInfected(String filename, byte[] content, String signature) throws Exception {
        // Valeur numérique : Spring 7 a deux constantes pour 422 (UNPROCESSABLE_ENTITY, UNPROCESSABLE_CONTENT).
        upload(client, filename, content).expectStatus().value(status -> assertThat(status).isEqualTo(422))
                .expectBody().jsonPath("$.error").isEqualTo("INFECTED_FILE");
        assertThat(logLines(Level.WARN)).anySatisfy(l -> assertThat(l)
                .startsWith("Malware detected filename=" + filename + " signatures=[" + signature + "] istag=\"CI0001-"));
        assertNothingStoredOrProcessed();
    }

    @Test
    void eicarFile_isRejected() throws Exception {
        assertInfected("eicar.pdf", EicarCanary.bytes(), "Eicar-Test-Signature");
    }

    @ParameterizedTest
    @MethodSource("formats")
    void markerAtTheEnd_ofEachFormat_isRejected(String filename, byte[] magic) throws Exception {
        assertInfected(filename, concat(file(magic, 20_000), MARKER), MARKER_SIGNATURE);
    }

    @Test
    void markerAtTheEnd_ofAFileJustBelowTheCeiling_isRejected() throws Exception {
        // app.limits.multipart-ceiling = 50 Mo (application.yml) : 64 Ko sous le plafond.
        int size = 50 * 1024 * 1024 - 64 * 1024 - MARKER.length;
        assertInfected("big.pdf", concat(file(PDF, size), MARKER), MARKER_SIGNATURE);
    }

    @ParameterizedTest
    @MethodSource("formats")
    void cleanFile_ofEachFormat_isAccepted(String filename, byte[] magic) throws Exception {
        upload(client, filename, file(magic, 20_000)).expectStatus().isOk();
        verify(storageService, atLeastOnce()).storePageFromBytes(any(), any(), any(), any());
        assertThat(logLines(Level.WARN)).noneMatch(l -> l.startsWith("Malware detected"));
    }
}
