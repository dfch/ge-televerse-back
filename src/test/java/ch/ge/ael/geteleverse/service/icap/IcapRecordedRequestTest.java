// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.service.ProbeResult;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer;
import ch.ge.ael.geteleverse.testutil.FakeIcapServer.Script;
import ch.ge.ael.geteleverse.testutil.IcapFixtures;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;
import reactor.core.publisher.Mono;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.Trigger.lastChunk;
import static ch.ge.ael.geteleverse.testutil.FakeIcapServer.recorded;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Requêtes de l'application comparées à celles de {@code c-icap-client}
 * enregistrées sur la vraie pile ({@code src/test/resources/fixtures/icap/},
 * constat I4 de la revue) : pour le même fichier, le corps part avec le même
 * découpage, octet pour octet : preview, chunks, {@code 0; ieof} et chunk final.
 *
 * <p>Les en-têtes diffèrent, c'est voulu : l'application envoie un {@code req-hdr},
 * son propre {@code Host} et son propre en-tête HTTP encapsulé. Le {@code Preview}
 * annoncé, lui, est le même : comme {@code c-icap-client}, l'application annonce le
 * {@code Preview} du serveur, ou la taille du fichier quand il est plus petit.</p>
 */
class IcapRecordedRequestTest {

    private static final byte[] CRLF = {'\r', '\n'};
    private static final Pattern BODY_OFFSET = Pattern.compile("\r\nEncapsulated: [^\r]*res-body=(\\d+)\r\n");

    /** Corps chunké d'un {@code RESPMOD} : ce qui suit les en-têtes ICAP et les en-têtes HTTP encapsulés. */
    private static byte[] chunkedBody(byte[] respmod) {
        var text = new String(respmod, StandardCharsets.ISO_8859_1);
        int headers = text.indexOf("\r\n\r\n") + 4;
        var offset = BODY_OFFSET.matcher(text.substring(0, headers));
        assertThat(offset.find()).as("Encapsulated res-body").isTrue();
        return Arrays.copyOfRange(respmod, headers + Integer.parseInt(offset.group(1)), respmod.length);
    }

    /** Le {@code RESPMOD} d'un enregistrement, sans l'{@code OPTIONS} que c-icap-client envoie d'abord. */
    private static byte[] recordedRespmod(String name) {
        var bytes = IcapFixtures.bytes(name + ".request.bin");
        int options = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("\r\n\r\n") + 4;
        return Arrays.copyOfRange(bytes, options, bytes.length);
    }

    /** Lignes de taille et données d'un corps chunké, lu strictement jusqu'à son dernier octet. */
    private record Chunks(List<String> sizeLines, byte[] data) {

        static Chunks of(byte[] body) {
            var lines = new ArrayList<String>();
            var data = new ByteArrayOutputStream();
            int pos = 0;
            while (pos < body.length) {
                int end = pos;
                while (!(body[end] == '\r' && body[end + 1] == '\n')) {
                    end++;
                }
                var line = new String(body, pos, end - pos, StandardCharsets.US_ASCII);
                lines.add(line);
                int size = Integer.parseInt(line.split(";", 2)[0].strip(), 16);
                pos = end + 2;
                data.write(body, pos, size);
                pos += size;
                assertThat(Arrays.copyOfRange(body, pos, pos + 2)).as("CRLF after chunk %s", line).isEqualTo(CRLF);
                pos += 2;
            }
            return new Chunks(lines, data.toByteArray());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"clean-ieof", "clean-continue", "infected-ieof", "infected-continue",
            "no-engine-infected-continue"})
    void body_isFramedLikeCIcapClient_forTheSameFile(String name) {
        var recordedBody = chunkedBody(recordedRespmod(name));
        var recordedChunks = Chunks.of(recordedBody);
        var responses = recorded(name);
        // Le fichier envoyé par c-icap-client. no-engine-infected-continue : le serveur a répondu
        // dès le preview, la requête enregistrée n'en contient pas la suite.
        byte[] file = name.equals("no-engine-infected-continue")
                ? Chunks.of(chunkedBody(recordedRespmod("infected-continue"))).data()
                : recordedChunks.data();

        try (var server = FakeIcapServer.start()) {
            // Probe : OPTIONS enregistré (Preview: 1024), puis le canari vu infecté.
            server.enqueue(Script.options(recorded("options").get(0)));
            server.enqueue(Script.script().replyAndClose(lastChunk(1), recorded("infected-ieof").get(1)));
            // Les réponses enregistrées du RESPMOD, une par chunk final reçu ; [0] est l'OPTIONS.
            var script = Script.script();
            for (int i = 1; i < responses.size(); i++) {
                script = i == responses.size() - 1
                        ? script.replyAndClose(lastChunk(i), responses.get(i))
                        : script.reply(lastChunk(i), responses.get(i));
            }
            server.enqueue(script);
            var scanner = new IcapScanner(
                    new AntivirusProperties(true, null, null, 0, Duration.ofSeconds(2), Duration.ofSeconds(5),
                            DataSize.ofMegabytes(60), FailMode.CLOSED, Duration.ofSeconds(30)),
                    new IcapProperties("127.0.0.1", server.port(), null, false, null, null), new CIcapClamavProfile(), null,
                    new IcapScanner.Limits(null, 8, Duration.ofSeconds(30)));
            assertThat(scanner.probe().block(Duration.ofSeconds(5))).isEqualTo(ProbeResult.UP);

            // Le verdict n'est pas le sujet (no-engine-infected-continue est une panne technique).
            scanner.scan(file, "f.pdf").then().onErrorResume(e -> Mono.empty()).block(Duration.ofSeconds(5));

            var sent = server.connections().getLast().received();
            var sentBody = chunkedBody(sent);
            assertThat(Chunks.of(sentBody).sizeLines()).isEqualTo(recordedChunks.sizeLines());
            assertThat(sentBody).isEqualTo(recordedBody);
            // Même Content-Length dans l'en-tête HTTP encapsulé, même autorisation du 204.
            var sentText = new String(sent, StandardCharsets.ISO_8859_1);
            var recordedText = new String(recordedRespmod(name), StandardCharsets.ISO_8859_1);
            assertThat(recordedText).contains("Allow: 204\r\n", "Content-Length: " + file.length + "\r\n");
            assertThat(sentText).contains("Allow: 204\r\n", "Content-Length: " + file.length + "\r\n");
            // Même Preview annoncé que c-icap-client : la taille du fichier s'il tient dans le preview du serveur.
            var preview = java.util.regex.Pattern.compile("Preview: (\\d+)\r\n");
            var recordedPreview = preview.matcher(recordedText);
            var sentPreview = preview.matcher(sentText);
            assertThat(recordedPreview.find()).isTrue();
            assertThat(sentPreview.find()).isTrue();
            assertThat(sentPreview.group(1)).isEqualTo(recordedPreview.group(1)).isEqualTo(String.valueOf(Math.min(1024, file.length)));
        }
    }
}
