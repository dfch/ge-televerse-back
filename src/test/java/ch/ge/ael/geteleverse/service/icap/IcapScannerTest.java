// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import ch.ge.ael.geteleverse.service.AntivirusService;
import ch.ge.ael.geteleverse.service.ProbeResult;
import ch.ge.ael.geteleverse.service.ScanVerdict;
import ch.ge.ael.geteleverse.testutil.AntivirusLogCapture;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer.Script;
import ch.ge.ael.geteleverse.testutil.TestCertificates;
import ch.qos.logback.classic.Level;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.util.unit.DataSize;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.Trigger.headers;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.Trigger.lastChunk;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.recorded;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.MARKER_SIGNATURE;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.ascii;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.twoHundred;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link IcapScanner} contre le faux serveur ICAP en processus
 * (feat-1-icap-antivirus Task 140.100 : ACC-003, ACC-005, ACC-006, ACC-011,
 * ACC-012, ACC-018, ACC-019). Les réponses de c-icap sont celles enregistrées
 * sur la vraie pile ; seuls les cas que c-icap ne produit pas à la demande sont
 * écrits à la main.
 */
class IcapScannerTest {

    // Réponses enregistrées : [0] = OPTIONS, puis celles du RESPMOD.
    private static final byte[] OPTIONS = recorded("options").get(0);
    private static final byte[] CONTINUE = recorded("clean-continue").get(1);
    private static final byte[] NO_CONTENT = recorded("clean-ieof").get(1);
    private static final byte[] INFECTED = recorded("infected-ieof").get(1);
    // c-icap démarré sans clamd, fichier plus grand que le preview : 204 sans 100 Continue.
    private static final byte[] NO_ENGINE_LARGE = recorded("no-engine-infected-continue").get(1);
    private static final byte[] SERVER_ERROR = recorded("engine-down-ieof").get(1);
    // OPTIONS sans Preview : après le probe de vérification, un scan envoie le fichier entier.
    private static final byte[] OPTIONS_NO_PREVIEW =
            new String(OPTIONS, StandardCharsets.ISO_8859_1).replace("Preview: 1024\r\n", "")
                    .getBytes(StandardCharsets.ISO_8859_1);

    private FakeIcapServer server;
    private AntivirusLogCapture logs;

    @BeforeEach
    void setUp() {
        server = FakeIcapServer.start();
        logs = AntivirusLogCapture.start();
    }

    @AfterEach
    void tearDown() {
        logs.close();
        server.close();
    }

    // --- Outils.

    private static AntivirusProperties antivirus(FailMode failMode, Duration scanTimeout) {
        return new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(2), scanTimeout,
                DataSize.ofMegabytes(60), failMode, Duration.ofSeconds(30));
    }

    private IcapScanner scanner(String host, int port, io.netty.handler.ssl.SslContext ssl) {
        return new IcapScanner(antivirus(FailMode.CLOSED, Duration.ofSeconds(5)),
                new IcapProperties(host, port, null, ssl != null, null, null), new CIcapClamavProfile(), ssl,
                new IcapScanner.Limits(DataSize.ofMegabytes(50).toBytes(), 8, Duration.ofSeconds(30)));
    }

    private IcapScanner scanner() {
        return scanner("127.0.0.1", server.port(), null);
    }

    /**
     * Le scanner refuse tout scan avant un canari infecté (REQ-017) : un probe
     * réussi le vérifie. Ses scripts passent devant ceux déjà en file, et son
     * OPTIONS n'annonce pas de Preview.
     */
    private static IcapScanner verified(FakeIcapServer on, IcapScanner scanner) {
        on.enqueueFirst(Script.script().replyAndClose(lastChunk(1), INFECTED));
        on.enqueueFirst(Script.options(OPTIONS_NO_PREVIEW));
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        return scanner;
    }

    private IcapScanner verifiedScanner() {
        return verified(server, scanner());
    }

    /** Contenu ASCII déterministe, sans motif de fin de chunk. */
    private static byte[] content(int size) {
        var b = new byte[size];
        for (int i = 0; i < size; i++) {
            b[i] = (byte) ('a' + i % 26);
        }
        return b;
    }

    /** Scripts d'un probe réussi : OPTIONS, puis le canari EICAR vu infecté. */
    private void enqueueProbe(byte[] options) {
        server.enqueue(Script.options(options));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), INFECTED));
    }

    private ScanVerdict scan(IcapScanner scanner, byte[] bytes) {
        return scanner.scan(bytes, "f.pdf").block(Duration.ofSeconds(10));
    }

    // --- ACC-003 : verdicts.

    @Test
    void clean204_withIeof_afterProbe() {
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));

        assertThat(scan(scanner, content(500))).isEqualTo(ScanVerdict.Clean.INSTANCE);

        var request = server.connections().getLast().receivedText();
        // Fichier plus petit que le preview du serveur (1024) : le Preview annoncé est sa taille.
        assertThat(request).contains("Preview: 500\r\n", "Allow: 204\r\n").endsWith("\r\n0; ieof\r\n\r\n");
    }

    @Test
    void clean_after100Continue_sendsTheRestOfTheFile() {
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        scanner.probe().block(Duration.ofSeconds(5));
        server.enqueue(Script.script().reply(lastChunk(1), CONTINUE).replyAndClose(lastChunk(2), NO_CONTENT));
        var payload = content(5000);

        assertThat(scan(scanner, payload)).isEqualTo(ScanVerdict.Clean.INSTANCE);

        var request = server.connections().getLast().receivedText();
        assertThat(request).contains("Preview: 1024\r\n", "\r\n400\r\n");
        // Preview de 1024 octets, puis le reste : 3976 = 0xf88.
        assertThat(request).contains("\r\n0\r\n\r\nf88\r\n").endsWith(new String(payload, 1024, 3976, StandardCharsets.ISO_8859_1)
                + "\r\n0\r\n\r\n");
    }

    // --- Constat I2 : c-icap sans moteur, fichier plus grand que le preview.

    @Test
    void clean204_rightAfterThePreview_withoutContinue_isATechnicalFailure_forCIcap() {
        // Réponse enregistrée d'un c-icap démarré sans clamd : 204 dès le preview. Avec son
        // moteur, c-icap demande d'abord la suite par un 100 Continue (clean-continue).
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_ENGINE_LARGE));

        StepVerifier.create(scanner.scan(content(5000), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class)
                        .hasMessage("ICAP status 204 right after the preview, without 100 Continue: "
                                + "the ICAP server did not read the file (engine missing, file type not scanned or size limit?)"))
                .verify(Duration.ofSeconds(5));

        // Seul le preview est parti : le serveur n'a jamais vu la suite du fichier.
        var request = server.connections().getLast().receivedText();
        assertThat(request).contains("Preview: 1024\r\n").endsWith(
                new String(content(5000), 0, 1024, StandardCharsets.ISO_8859_1) + "\r\n0\r\n\r\n");
        // Même effet qu'un canari propre : l'upload suivant, même petit, est refusé sans connexion.
        assertThat(scanner.notScanning()).isTrue();
        assertThat(logs.lines(Level.ERROR)).contains(("Antivirus answered clean without reading the file host=127.0.0.1 "
                + "port=%d — the ICAP server lets files through without scanning (engine missing, file type "
                + "not scanned or size limit?); uploads are refused as unavailable").formatted(server.port()));
        int before = server.connections().size();
        StepVerifier.create(scanner.scan(content(100), "f.pdf"))
                .expectError(IcapProtocolException.class).verify(Duration.ofSeconds(5));
        assertThat(server.connections()).hasSize(before);

        // Un canari infecté rouvre.
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));
        assertThat(scan(scanner, content(100))).isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void clean204_rightAfterThePreview_refusesTheUpload_orLetsItThroughByFailMode() {
        for (var failMode : FailMode.values()) {
            var scanner = new IcapScanner(antivirus(failMode, Duration.ofSeconds(5)),
                    new IcapProperties("127.0.0.1", server.port(), null, false, null, null), new CIcapClamavProfile(), null,
                    new IcapScanner.Limits(DataSize.ofMegabytes(50).toBytes(), 8, Duration.ofSeconds(30)));
            enqueueProbe(OPTIONS);
            var service = new AntivirusService(antivirus(failMode, Duration.ofSeconds(5)), new SimpleMeterRegistry(), scanner);
            assertThat(service.isAvailable()).isTrue();
            server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_ENGINE_LARGE));

            var upload = StepVerifier.create(service.scan(content(5000), "f.pdf"));
            if (failMode == FailMode.CLOSED) {
                upload.expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
            } else {
                upload.expectComplete().verify(Duration.ofSeconds(5));
            }
            assertThat(logs.lines(Level.ERROR)).as(failMode.name()).last().asString()
                    .startsWith("Antivirus scan failed filename=f.pdf error=ICAP status 204 right after the preview");
        }
    }

    @Test
    void clean200_rightAfterThePreview_withoutContinue_isATechnicalFailure_forCIcap() {
        // Constat R2-7 : la règle vaut pour tout verdict propre, pas seulement pour un 204. Un 200
        // propre (statut encapsulé 200, corps complet) rendu dès le preview vient aussi d'un
        // serveur qui n'a pas lu le fichier.
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred("", 200, "5\r\nhello\r\n0\r\n\r\n"))));

        StepVerifier.create(scanner.scan(content(5000), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class)
                        .hasMessageStartingWith("ICAP status 200 right after the preview, without 100 Continue"))
                .verify(Duration.ofSeconds(5));
        assertThat(scanner.notScanning()).isTrue();
    }

    // --- Constat R2-1 : l'ISTag d'un c-icap sans moteur (réponses enregistrées sans clamd).

    @Test
    void clean204_withTheIstagOfAServerWithoutEngine_isATechnicalFailure_andSetsNotScanning() {
        // Un fichier qui tient dans le preview part en entier : pas de 100 Continue à attendre.
        // Ce 204 enregistré porte l'ISTag d'un c-icap sans moteur, qui ne change jamais.
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), recorded("no-engine-infected-ieof").get(1)));

        StepVerifier.create(scanner.scan(content(1024), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class)
                        .hasMessage("ICAP status 204 with the ISTag of a server without engine "
                                + "(\"CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA\"): the ICAP server did not scan the file"))
                .verify(Duration.ofSeconds(5));
        assertThat(scanner.notScanning()).isTrue();
        assertThat(logs.lines(Level.ERROR)).contains(("Antivirus answered clean with the ISTag of a server without engine "
                + "host=127.0.0.1 port=%d istag=\"CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA\" — uploads are refused as unavailable "
                + "until an infected canary").formatted(server.port()));

        // Comme après un canari propre : l'upload suivant est refusé sans connexion...
        int before = server.connections().size();
        StepVerifier.create(scanner.scan(content(100), "f.pdf"))
                .expectError(IcapProtocolException.class).verify(Duration.ofSeconds(5));
        assertThat(server.connections()).hasSize(before);
        // ... jusqu'à un canari infecté, et un 204 d'une instance avec moteur reste propre.
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));
        assertThat(scan(scanner, content(100))).isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void cleanWithTheIstagOfAServerWithoutEngine_refusesTheUpload_orLetsItThroughByFailMode() {
        for (var failMode : FailMode.values()) {
            var props = antivirus(failMode, Duration.ofSeconds(5));
            var scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                    new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            enqueueProbe(OPTIONS);
            var service = new AntivirusService(props, new SimpleMeterRegistry(), scanner);
            // 200 propre écrit à la main, sous le même ISTag : la règle ne dépend pas du statut.
            server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred(
                    "ISTag: \"CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA\"\r\n", 200, "5\r\nhello\r\n0\r\n\r\n"))));

            var upload = StepVerifier.create(service.scan(content(100), "f.pdf"));
            if (failMode == FailMode.CLOSED) {
                upload.expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
            } else {
                upload.expectComplete().verify(Duration.ofSeconds(5));
            }
            assertThat(scanner.notScanning()).as(failMode.name()).isTrue();
        }
    }

    @Test
    void infectedWithTheIstagOfAServerWithoutEngine_staysInfected() {
        // La règle ne touche qu'un verdict propre.
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred(
                "ISTag: \"CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA\"\r\nX-Virus-ID: Sig.A\r\n", 403, "0\r\n\r\n"))));
        assertThat(((ScanVerdict.Infected) scan(verifiedScanner(), content(10))).signatures()).containsExactly("Sig.A");
    }

    @Test
    void infected_rightAfterThePreview_withoutContinue_staysInfected() {
        // La règle ne touche qu'un verdict propre : une infection annoncée dès le preview reste une infection.
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        scanner.probe().block(Duration.ofSeconds(5));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), INFECTED));

        assertThat(((ScanVerdict.Infected) scan(scanner, content(5000))).signatures()).containsExactly(MARKER_SIGNATURE);
    }

    @Test
    void clean204_rightAfterThePreview_isClean_forAProfileThatAllowsIt() {
        // RFC 3507 : un serveur peut décider d'après le preview seul. La règle est celle du profil c-icap.
        var lenient = new IcapVendorProfile() {
            @Override
            public List<String> infectionHeaders() {
                return List.of();
            }

            @Override
            public List<String> signatures(IcapHeaders headers) {
                return List.of();
            }
        };
        var scanner = new IcapScanner(antivirus(FailMode.CLOSED, Duration.ofSeconds(5)),
                new IcapProperties("127.0.0.1", server.port(), null, false, null, null), lenient, null,
                new IcapScanner.Limits(DataSize.ofMegabytes(50).toBytes(), 8, Duration.ofSeconds(30)));
        // Le canari revient infecté par le statut HTTP encapsulé 403, sans en-tête de profil.
        enqueueProbe(OPTIONS);
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_ENGINE_LARGE));

        assertThat(scan(scanner, content(5000))).isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void clean200_encapsulated200_completeBody() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred("", 200, "5\r\nhello\r\n0\r\n\r\n"))));
        assertThat(scan(verifiedScanner(), content(100))).isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void infected_recorded_namesTheSignature_andCarriesTheIstag() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), INFECTED));

        assertThat(scan(verifiedScanner(), content(100))).isInstanceOfSatisfying(ScanVerdict.Infected.class, v -> {
            assertThat(v.signatures()).containsExactly(MARKER_SIGNATURE);
            assertThat(v.istag()).startsWith("\"CI0001-");
        });
    }

    @Test
    void infected_foldedViolationsOnly() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred(
                "X-Violations-Found: 2\r\n\t-\r\n\tSig.One\r\n\t0\r\n\t0\r\n\t-\r\n\tSig.Two\r\n\t0\r\n\t0\r\n",
                403, "0\r\n\r\n"))));
        assertThat(((ScanVerdict.Infected) scan(verifiedScanner(), content(10))).signatures()).containsExactly("Sig.One", "Sig.Two");
    }

    @Test
    void infected_encapsulated403_withoutHeader_isUnknown() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred("", 403, "0\r\n\r\n"))));
        assertThat(((ScanVerdict.Infected) scan(verifiedScanner(), content(10))).signatures()).containsExactly("UNKNOWN");
    }

    @Test
    void infected_unparsableHeader_isUnknown() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1),
                ascii(twoHundred("X-Infection-Found: ???\r\n", 200, "0\r\n\r\n"))));
        assertThat(((ScanVerdict.Infected) scan(verifiedScanner(), content(10))).signatures()).containsExactly("UNKNOWN");
    }

    @Test
    void truncatedBody_isATechnicalFailure() {
        // Le serveur ferme au milieu du corps : forme d'un envoi partiel interrompu.
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(twoHundred("", 200, "5\r\nhel"))));
        StepVerifier.create(verifiedScanner().scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class).hasMessageContaining("truncated"))
                .verify(Duration.ofSeconds(5));
    }

    // --- Constat R2-2 de la seconde revue : une infection annoncée reste une infection (REQ-005),
    // quoi qui suive dans la réponse, et quel que soit le fail-mode.

    private static final String HTTP_403 = "HTTP/1.0 403 Forbidden\r\n\r\n";
    private static final String INFECTED_HEAD = "ICAP/1.0 200 OK\r\nISTag: \"t\"\r\n"
            + "X-Infection-Found: Type=0; Resolution=2; Threat=Win.Test.Real;\r\n"
            + "Encapsulated: res-hdr=0, res-body=" + HTTP_403.length() + "\r\n\r\n";

    static Stream<Arguments> infectedThenMalformed() {
        return Stream.of(
                Arguments.of("chunk longer than its declared size", INFECTED_HEAD + HTTP_403 + "2\r\nabc\r\n0\r\n\r\n"),
                Arguments.of("closed inside the encapsulated headers", INFECTED_HEAD + "HTTP/1.0 403"),
                Arguments.of("unreadable encapsulated status line",
                        INFECTED_HEAD.replace("res-body=" + HTTP_403.length(), "res-body=8") + "HTTP/1\r\n0\r\n\r\n"),
                Arguments.of("closed in the middle of the body", INFECTED_HEAD + HTTP_403 + "5\r\nab"),
                Arguments.of("stray CRLF CRLF after the response, in the same write",
                        INFECTED_HEAD + HTTP_403 + "3\r\nabc\r\n0\r\n\r\n\r\n\r\n"),
                Arguments.of("other bytes after the response, in the same write",
                        INFECTED_HEAD + HTTP_403 + "0\r\n\r\nnot an ICAP response\r\n\r\n"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("infectedThenMalformed")
    void infectionHeader_thenAnythingElse_isInfected_inBothFailModes(String label, String raw) {
        for (var failMode : FailMode.values()) {
            var props = antivirus(failMode, Duration.ofSeconds(5));
            var scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                    new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            enqueueProbe(OPTIONS);
            var service = new AntivirusService(props, new SimpleMeterRegistry(), scanner);
            server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(raw)));

            StepVerifier.create(service.scan(content(4), "f.pdf"))
                    .expectErrorSatisfies(e -> assertThat(e).as(failMode.name())
                            .isInstanceOfSatisfying(InfectedFileException.class,
                                    i -> assertThat(i.signatures()).containsExactly("Win.Test.Real")))
                    .verify(Duration.ofSeconds(5));
        }
    }

    @Test
    void earlyFinalResponse_duringTheUpload_isUsed() {
        // Sans preview, 8 Mo : le serveur répond dès les en-têtes, pendant l'envoi.
        server.enqueue(Script.script().reply(headers(), INFECTED));
        assertThat(((ScanVerdict.Infected) scan(verifiedScanner(), content(8 * 1024 * 1024))).signatures())
                .containsExactly(MARKER_SIGNATURE);
        // Le client ferme dès la réponse finale, sans finir l'envoi.
    }

    @Test
    void earlyFinalResponse_thenServerClose_isNeverClean() {
        // Le serveur répond puis ferme avec des données non lues : TCP peut envoyer un reset
        // qui efface la réponse côté client. Infecté ou panne technique, jamais propre.
        server.enqueue(Script.script().replyAndClose(headers(), INFECTED));
        Object outcome = verifiedScanner().scan(content(8 * 1024 * 1024), "f.pdf")
                .map(Object.class::cast)
                .onErrorResume(e -> reactor.core.publisher.Mono.just(e))
                .block(Duration.ofSeconds(10));
        assertThat(outcome).isNotEqualTo(ScanVerdict.Clean.INSTANCE)
                .satisfiesAnyOf(o -> assertThat(o).isInstanceOf(ScanVerdict.Infected.class),
                        o -> assertThat(o).isInstanceOf(Throwable.class));
    }

    @Test
    void serverWithoutPreview_scanSendsTheWholeFile() {
        var options = new String(OPTIONS, StandardCharsets.ISO_8859_1).replace("Preview: 1024\r\n", "");
        var scanner = scanner();
        enqueueProbe(ascii(options));
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
        assertThat(scanner.options().preview()).isNull();
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));

        assertThat(scan(scanner, content(5000))).isEqualTo(ScanVerdict.Clean.INSTANCE);
        var request = server.connections().getLast().receivedText();
        assertThat(request).doesNotContain("Preview:").contains("Allow: 204\r\n", "\r\n1388\r\n").endsWith("\r\n0\r\n\r\n");
    }

    @Test
    void serverError_recorded500_isATechnicalFailure() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), SERVER_ERROR));
        StepVerifier.create(verifiedScanner().scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("ICAP status 500"))
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void malformedStatusLine_isATechnicalFailure() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii("HTTP/1.1 204 No Content\r\n\r\n")));
        StepVerifier.create(verifiedScanner().scan(content(10), "f.pdf"))
                .expectError(IcapProtocolException.class).verify(Duration.ofSeconds(5));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ch.ge.ael.geteleverse.service.icap.IcapResponseParserTest#malformedResponses")
    void malformedResponse_isATechnicalFailure_neverAVerdict(String label, String raw, String message) {
        // Constat G6 : chaque refus du lecteur arrive au scan comme une panne, que le fail-mode décide.
        server.enqueue(Script.script().replyAndClose(lastChunk(1), ascii(raw)));
        StepVerifier.create(verifiedScanner().scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class).hasMessage(message))
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void oversizedHeaders_areATechnicalFailure() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1),
                ascii("ICAP/1.0 204 No Content\r\nX-Big: " + "a".repeat(20_000) + "\r\n\r\n")));
        StepVerifier.create(verifiedScanner().scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("larger than"))
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void closedWithoutResponse_isATechnicalFailure() {
        server.enqueue(Script.script().closeWhen(lastChunk(1)));
        StepVerifier.create(verifiedScanner().scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("without an ICAP response"))
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void connectionRefused_scanFails_andProbeIsDown() {
        // Serveur vérifié, puis arrêté : son port refuse la connexion.
        IcapScanner scanner;
        try (var gone = FakeIcapServer.start()) {
            scanner = verified(gone, scanner("127.0.0.1", gone.port(), null));
        }

        StepVerifier.create(scanner.scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).hasMessageContaining("Connection refused"))
                .verify(Duration.ofSeconds(5));
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.DOWN);
        assertThat(logs.lines(Level.WARN)).anySatisfy(l -> assertThat(l).startsWith("Antivirus unreachable host=127.0.0.1"));
    }

    @Test
    void scanTimeout_givesUnavailable_andClosesTheConnection() throws InterruptedException {
        // Serveur muet : le timeout du scan (AntivirusService) annule et la connexion se ferme.
        var props = antivirus(FailMode.CLOSED, Duration.ofMillis(300));
        var scanner = new IcapScanner(props, new IcapProperties("127.0.0.1", server.port(), null, false, null, null),
                new CIcapClamavProfile(), null, new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
        // Probe de démarrage du service réussi (OPTIONS, canari infecté), puis un scan sans réponse.
        server.enqueue(Script.options(OPTIONS_NO_PREVIEW));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), INFECTED));
        server.enqueue(Script.script());
        var service = new AntivirusService(props, new SimpleMeterRegistry(), scanner);

        StepVerifier.create(service.scan(content(10), "f.pdf"))
                .expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));

        assertThat(server.connections()).hasSize(3);
        assertThat(server.connections().get(2).awaitClosed(Duration.ofSeconds(5))).isTrue();
    }

    @Test
    void optionsNotOk_isDown_withoutCanary() {
        server.enqueue(Script.options(SERVER_ERROR));

        assertThat(scanner().probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.DOWN);
        assertThat(server.connections()).hasSize(1);
        assertThat(logs.lines(Level.WARN)).contains(
                "Antivirus unreachable host=127.0.0.1 port=%d error=ICAP status 500".formatted(server.port()));
    }

    @Test
    void serviceWithoutRespmod_isDown_withoutCanary() {
        var options = new String(OPTIONS, StandardCharsets.ISO_8859_1)
                .replace("Methods: RESPMOD, REQMOD\r\n", "Methods: REQMOD\r\n");
        server.enqueue(Script.options(ascii(options)));

        assertThat(scanner().probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.DOWN);
        assertThat(server.connections()).hasSize(1);
        assertThat(logs.lines(Level.WARN)).contains("Antivirus unreachable host=127.0.0.1 port=%d "
                .formatted(server.port()) + "error=service does not support RESPMOD: REQMOD");
    }

    @Test
    void probeTimeout_isDown_andClosesTheConnection() throws InterruptedException {
        server.enqueue(Script.script());
        assertThat(scanner().probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.DOWN);
        assertThat(server.connections().getFirst().awaitClosed(Duration.ofSeconds(5))).isTrue();
        assertThat(logs.lines(Level.WARN)).anySatisfy(l -> assertThat(l).startsWith("Antivirus probe timeout host=127.0.0.1"));
    }

    // --- Un second abonnement envoie une requête complète : les tampons sont construits à l'abonnement.

    @Test
    void scan_subscribedTwice_sendsTheSameRequestTwice() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));
        var scan = verifiedScanner().scan(content(100), "f.pdf");

        assertThat(scan.block(Duration.ofSeconds(5))).isEqualTo(ScanVerdict.Clean.INSTANCE);
        assertThat(scan.block(Duration.ofSeconds(5))).isEqualTo(ScanVerdict.Clean.INSTANCE);
        // Connexions 0 et 1 : le probe de vérification.
        assertThat(server.connections()).hasSize(4);
        assertThat(server.connections().get(3).received()).isEqualTo(server.connections().get(2).received());
    }

    // --- ACC-005 : le nom de fichier n'atteint pas le serveur.

    @Test
    void filename_neverReachesTheServer() {
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));

        verifiedScanner().scan(content(10), "evil\r\nX-Injected: 1 é ü.pdf").block(Duration.ofSeconds(5));

        var request = server.connections().getLast().received();
        var text = new String(request, StandardCharsets.ISO_8859_1);
        assertThat(text).doesNotContain("evil", "X-Injected", ".pdf");
        for (byte b : request) {
            assertThat(b & 0xff).as("non-ASCII byte sent").isLessThan(0x80);
        }
    }

    // --- ACC-006 : valeurs du serveur nettoyées dans le log et l'exception.

    @Test
    void serverValues_areCleanedInTheLogAndTheException() {
        var hostile = "Evil\u0007\u001b[31mName" + "x".repeat(400);
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        var service = new AntivirusService(antivirus(FailMode.CLOSED, Duration.ofSeconds(5)), new SimpleMeterRegistry(), scanner);
        server.enqueue(Script.script().replyAndClose(lastChunk(1),
                ascii(twoHundred("ISTag: \"t\u0001ag\"\r\nX-Virus-ID: " + hostile + "\r\n", 403, "0\r\n\r\n"))));

        StepVerifier.create(service.scan(content(10), "f.pdf"))
                .expectErrorSatisfies(e -> {
                    var infected = (InfectedFileException) e;
                    var name = infected.signatures().iterator().next();
                    assertThat(name).startsWith("Evil[31mName").hasSize(IcapText.MAX_LENGTH);
                    assertThat(infected.getMessage().chars()).noneMatch(Character::isISOControl);
                })
                .verify(Duration.ofSeconds(5));

        var line = logs.lines(Level.WARN).stream().filter(l -> l.startsWith("Malware detected")).findFirst().orElseThrow();
        assertThat(line.chars()).noneMatch(Character::isISOControl);
        assertThat(line).contains("istag=\"tag\"").doesNotContain("x".repeat(300));
    }

    // --- ACC-011 : TLS.

    @Test
    void tls_trustedCertificateForTheHost_works(@TempDir Path dir) {
        var identity = TestCertificates.generate(dir, "localhost", "dns:localhost,ip:127.0.0.1");
        try (var tls = FakeIcapServer.startTls(identity.serverContext())) {
            tls.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));
            var scanner = verified(tls,
                    scanner("localhost", tls.port(), IcapScanner.sslContext(TestCertificates.trusting(identity.certificate()))));

            assertThat(scan(scanner, content(10))).isEqualTo(ScanVerdict.Clean.INSTANCE);
        }
    }

    @Test
    void tls_untrustedCertificate_isATechnicalFailure(@TempDir Path dir) {
        var identity = TestCertificates.generate(dir, "localhost", "dns:localhost,ip:127.0.0.1");
        var other = TestCertificates.generate(dir, "other", "dns:localhost");
        try (var tls = FakeIcapServer.startTls(identity.serverContext())) {
            var scanner = scanner("localhost", tls.port(), IcapScanner.sslContext(TestCertificates.trusting(other.certificate())));

            assertTlsProbeFailure(scanner, "unable to find valid certification path");
        }
    }

    @Test
    void tls_wrongHostName_isATechnicalFailure(@TempDir Path dir) {
        // Certificat de confiance, mais émis pour un autre nom que celui du serveur configuré.
        var identity = TestCertificates.generate(dir, "elsewhere", "dns:other.test");
        try (var tls = FakeIcapServer.startTls(identity.serverContext())) {
            var scanner = scanner("localhost", tls.port(), IcapScanner.sslContext(TestCertificates.trusting(identity.certificate())));

            assertTlsProbeFailure(scanner, "No subject alternative DNS name matching localhost");
        }
    }

    /**
     * Échec TLS : le probe est en échec et journalise la raison, et le serveur
     * reste non vérifié, donc aucun scan ne part.
     */
    private void assertTlsProbeFailure(IcapScanner scanner, String reason) {
        assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.DOWN);
        assertThat(logs.lines(Level.WARN)).anySatisfy(l -> assertThat(l)
                .startsWith("Antivirus unreachable host=localhost").contains(reason));
        assertThat(scanner.verified()).isFalse();
    }

    // --- Constat R2-6 : adresse IPv6 entre crochets.

    @Test
    void ipv6Literal_inBrackets_reachesTheServer() {
        FakeIcapServer v6;
        try {
            v6 = FakeIcapServer.startOn("::1");
        } catch (RuntimeException e) {
            Assumptions.abort("no IPv6 loopback on this machine: " + e.getMessage());
            return;
        }
        try (v6) {
            v6.enqueue(Script.options(OPTIONS));
            v6.enqueue(Script.script().replyAndClose(lastChunk(1), INFECTED));
            var scanner = scanner("[::1]", v6.port(), null);

            assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);
            assertThat(v6.connections().getFirst().receivedText())
                    .startsWith("OPTIONS icap://[::1]:%d/avscan ICAP/1.0\r\n".formatted(v6.port()))
                    .contains("Host: [::1]:%d\r\n".formatted(v6.port()));
        }
    }

    // --- ACC-012 : une connexion neuve par requête.

    @Test
    void newConnection_forEachScanAndProbe() {
        var scanner = scanner();
        enqueueProbe(OPTIONS);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));
        enqueueProbe(OPTIONS);
        server.enqueue(Script.script().replyAndClose(lastChunk(1), NO_CONTENT));

        scanner.probe().block(Duration.ofSeconds(5));
        scan(scanner, content(10));
        scanner.probe().block(Duration.ofSeconds(5));
        scan(scanner, content(10));

        // Probe = OPTIONS + canari ; scan = RESPMOD : six connexions, une requête chacune.
        assertThat(server.connections()).hasSize(6);
        assertThat(server.connections()).extracting(c -> c.receivedText().split(" ", 2)[0])
                .containsExactly("OPTIONS", "RESPMOD", "RESPMOD", "OPTIONS", "RESPMOD", "RESPMOD");
        assertThat(server.connections()).allSatisfy(c ->
                assertThat(c.receivedText().split("ICAP/1.0\r\n", -1)).hasSize(2));
    }

    // --- ACC-018 : contrôles des valeurs OPTIONS, une fois par changement.

    @Test
    void optionsChecks_areLoggedOncePerChange() {
        var options = new String(OPTIONS, StandardCharsets.ISO_8859_1).replace("Options-TTL: 3600\r\n",
                "Options-TTL: 10\r\nMax-Connections: 2\r\nMax-Size: 1048576\r\n");
        var scanner = scanner();
        enqueueProbe(ascii(options));
        enqueueProbe(ascii(options));

        scanner.probe().block(Duration.ofSeconds(5));
        scanner.probe().block(Duration.ofSeconds(5));

        assertThat(logs.lines(Level.ERROR)).containsExactly("ICAP server Max-Size=1048576 is below "
                + "app.limits.multipart-ceiling=52428800: the end of large files may not be scanned");
        assertThat(logs.lines(Level.WARN)).containsExactly(
                "ICAP server Max-Connections=2 is below app.admission.upload.max-concurrent=8",
                "ICAP server Options-TTL=10s is shorter than app.antivirus.probe-interval=PT30S");
    }

    // --- REQ-017 et ACC-019 : aucun scan avant un canari infecté, puis le Preview annoncé.

    @Test
    void beforeTheFirstInfectedCanary_scansAreRefusedWithoutAConnection_thenTheAnnouncedPreview() {
        var scanner = scanner();
        StepVerifier.create(scanner.scan(content(100), "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(e).isInstanceOf(IcapProtocolException.class)
                        .hasMessage("the ICAP server is not verified yet (no infected EICAR canary since startup)"))
                .verify(Duration.ofSeconds(5));
        assertThat(server.connections()).isEmpty();

        var options = new String(OPTIONS, StandardCharsets.ISO_8859_1).replace("Preview: 1024", "Preview: 10");
        enqueueProbe(ascii(options));
        scanner.probe().block(Duration.ofSeconds(5));
        server.enqueue(Script.script().reply(lastChunk(1), CONTINUE).replyAndClose(lastChunk(2), NO_CONTENT));
        scan(scanner, content(100));

        var after = server.connections().getLast().receivedText();
        assertThat(after).contains("Preview: 10\r\n", "\r\na\r\nabcdefghij\r\n0\r\n\r\n");
    }

    // Garde-fou : le contenu de test ne contient pas de fin de chunk, sinon les déclencheurs se tromperaient.
    @Test
    void testContent_hasNoChunkTerminator() {
        assertThat(new String(content(100_000), StandardCharsets.ISO_8859_1)).doesNotContain("\r\n0");
        assertThat(Arrays.equals(content(3), ascii("abc"))).isTrue();
    }
}
