package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.service.ProbeResult;
import ch.ge.ael.geteleverse.service.ScanVerdict;
import ch.ge.ael.geteleverse.testutil.IcapTestEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link IcapScanner} contre la vraie pile c-icap + ClamAV
 * ({@code src/test/docker/icap/}, {@code ICAP_TEST_ENDPOINT}). Couvre le
 * protocole de bout en bout ; le test par l'endpoint d'upload est ACC-007.
 */
class IcapScannerLiveTest {

    private static final String MARKER = "GE-TELEVERSE-ICAP-TEST-MARKER-7f3c9a2e5b1d4068";
    private static final String MARKER_SIGNATURE = "Televerse.Test.IcapMarker.UNOFFICIAL";

    private IcapScanner scanner;

    @BeforeEach
    void setUp() {
        var endpoint = IcapTestEndpoint.require();
        var antivirus = new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(5), Duration.ofSeconds(60),
                DataSize.ofMegabytes(60), null, null);
        var icap = new IcapProperties(endpoint.host(), endpoint.port(), null, false, null, null);
        scanner = new IcapScanner(antivirus, icap, new CIcapClamavProfile(), null,
                new IcapScanner.Limits(DataSize.ofMegabytes(50).toBytes(), 8, Duration.ofSeconds(30)));
    }

    /** Chaîne EICAR décodée à l'exécution : ni fichier EICAR ni constante en clair dans le dépôt. */
    private static byte[] eicar() {
        return EicarCanary.bytes();
    }

    private static byte[] withMarkerAtTheEnd(byte[] content) {
        var marker = MARKER.getBytes(StandardCharsets.US_ASCII);
        var out = new byte[content.length + marker.length];
        System.arraycopy(content, 0, out, 0, content.length);
        System.arraycopy(marker, 0, out, content.length, marker.length);
        return out;
    }

    private static byte[] clean(int size) {
        var bytes = new byte[size];
        new Random(size).nextBytes(bytes);
        return bytes;
    }

    private ScanVerdict scan(byte[] bytes) {
        return scanner.scan(bytes, "f.bin").block(Duration.ofSeconds(60));
    }

    private static void assertInfected(ScanVerdict verdict, String signature) {
        assertThat(verdict).isInstanceOfSatisfying(ScanVerdict.Infected.class, infected -> {
            assertThat(infected.signatures()).containsExactly(signature);
            // ISTag de la réponse, pour le log du verdict (REQ-016).
            assertThat(infected.istag()).startsWith("\"CI0001-");
        });
    }

    @Test
    void probe_readsOptions_andTheCanaryIsDetected() {
        assertThat(scanner.options()).isNull();
        // Avant le premier canari infecté, aucun scan ne part (REQ-017).
        StepVerifier.create(scanner.scan(eicar(), "f.bin"))
                .expectError(IcapProtocolException.class).verify(Duration.ofSeconds(10));

        assertThat(scanner.probe().block(Duration.ofSeconds(10))).isEqualTo(ProbeResult.UP);

        assertThat(scanner.options().preview()).isEqualTo(1024);
        assertThat(scanner.options().istag()).startsWith("\"CI0001-");
        assertThat(scanner.options().optionsTtl()).isEqualTo(3600);
        // Le probe n'est réussi que parce que le canari EICAR revient infecté (REQ-017).
        assertThat(scanner.verified()).isTrue();
    }

    @Test
    void withPreview_ieofAndContinue() {
        scanner.probe().block(Duration.ofSeconds(10));
        // Plus petit que le preview : tout part dans le preview avec « 0; ieof ».
        assertThat(scan(clean(500))).isEqualTo(ScanVerdict.Clean.INSTANCE);
        assertInfected(scan(eicar()), "Eicar-Test-Signature");
        // Plus grand : preview, 100 Continue, puis le reste.
        assertThat(scan(clean(200_000))).isEqualTo(ScanVerdict.Clean.INSTANCE);
        assertInfected(scan(withMarkerAtTheEnd(clean(200_000))), MARKER_SIGNATURE);
    }

    @Test
    void everyAllowedFormat_andAnUnknownType_largerThanThePreview_getAVerdict() {
        // Le profil c-icap refuse un verdict propre rendu dès le preview, sans 100 Continue :
        // le vrai moteur ne répond jamais ainsi, quel que soit le type du fichier.
        scanner.probe().block(Duration.ofSeconds(10));
        var heads = java.util.Map.of(
                "PDF", "%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII),
                "JPEG", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0},
                "PNG", new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'},
                "TIFF", new byte[] {'I', 'I', '*', 0},
                "unknown", new byte[] {1, 2, 3, 4});
        heads.forEach((name, head) -> {
            for (int size : new int[] {1025, 200_000}) {
                var bytes = clean(size);
                System.arraycopy(head, 0, bytes, 0, head.length);
                assertThat(scan(bytes)).as("%s %d clean", name, size).isEqualTo(ScanVerdict.Clean.INSTANCE);
                assertThat(scan(withMarkerAtTheEnd(bytes))).as("%s %d infected", name, size)
                        .isInstanceOfSatisfying(ScanVerdict.Infected.class,
                                v -> assertThat(v.signatures()).containsExactly(MARKER_SIGNATURE));
            }
        });
    }

    @Test
    void markerAtTheEndOfALargeFile() {
        scanner.probe().block(Duration.ofSeconds(10));
        assertInfected(scan(withMarkerAtTheEnd(clean(20 * 1024 * 1024))), MARKER_SIGNATURE);
    }

    @Test
    void emptyFile_isClean() {
        scanner.probe().block(Duration.ofSeconds(10));
        assertThat(scan(new byte[0])).isEqualTo(ScanVerdict.Clean.INSTANCE);
    }
}
