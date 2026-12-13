// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.testutil.FakeIcapServer;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static ch.ge.ael.geteleverse.testutil.IcapFixtures.ascii;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.bytes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Lecture des réponses ICAP enregistrées sur c-icap
 * ({@code src/test/resources/fixtures/icap/}), puis des cas que le serveur ne
 * produit pas à la demande (corps tronqué, en-têtes trop grands, réponse mal
 * formée). Chaque fichier commence par la réponse à l'{@code OPTIONS} que
 * {@code c-icap-client} envoie avant le {@code RESPMOD}.
 */
class IcapResponseParserTest {

    enum Split { WHOLE, BYTE_BY_BYTE, RANDOM }

    static List<IcapResponse> parse(byte[] bytes, Split split) {
        var parser = new IcapResponseParser();
        var out = new ArrayList<IcapResponse>();
        var random = new Random(7);
        int pos = 0;
        while (pos < bytes.length) {
            int n = switch (split) {
                case WHOLE -> bytes.length;
                case BYTE_BY_BYTE -> 1;
                case RANDOM -> 1 + random.nextInt(300);
            };
            n = Math.min(n, bytes.length - pos);
            var buf = Unpooled.wrappedBuffer(bytes, pos, n);
            parser.feed(buf, out::add);
            assertThat(buf.isReadable()).isFalse();
            pos += n;
        }
        parser.end(out::add);
        return out;
    }

    static List<Integer> statuses(List<IcapResponse> responses) {
        return responses.stream().map(IcapResponse::status).toList();
    }

    @ParameterizedTest
    @EnumSource(Split.class)
    void options(Split split) {
        var r = parse(bytes("options.response.bin"), split);

        assertThat(statuses(r)).containsExactly(200);
        var h = r.getFirst().headers();
        assertThat(h.first("Preview")).isEqualTo("1024");
        assertThat(h.first("Methods")).isEqualTo("RESPMOD, REQMOD");
        assertThat(h.first("ISTag")).startsWith("\"CI0001-");
        assertThat(r.getFirst().httpStatus()).isNull();
        assertThat(r.getFirst().bodyComplete()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(Split.class)
    void cleanWithIeof_is204(Split split) {
        assertThat(statuses(parse(bytes("clean-ieof.response.bin"), split))).containsExactly(200, 204);
    }

    @ParameterizedTest
    @EnumSource(Split.class)
    void cleanAfterContinue_is100Then204(Split split) {
        assertThat(statuses(parse(bytes("clean-continue.response.bin"), split))).containsExactly(200, 100, 204);
    }

    @ParameterizedTest
    @EnumSource(Split.class)
    void infected_isA200WithEncapsulated403_andACompleteBody(Split split) {
        for (var name : List.of("infected-ieof.response.bin", "infected-continue.response.bin")) {
            var r = parse(bytes(name), split);
            var last = r.getLast();

            assertThat(last.status()).as(name).isEqualTo(200);
            assertThat(last.httpStatus()).as(name).isEqualTo(403);
            assertThat(last.bodyComplete()).as(name).isTrue();
            assertThat(last.headers().first("X-Infection-Found"))
                    .isEqualTo("Type=0; Resolution=2; Threat=Televerse.Test.IcapMarker.UNOFFICIAL;");
            // En-tête replié : les lignes de continuation restent séparées.
            assertThat(last.headers().all("X-Violations-Found").getFirst())
                    .containsExactly("1", "-", "Televerse.Test.IcapMarker.UNOFFICIAL", "0", "0");
        }
    }

    @ParameterizedTest
    @EnumSource(Split.class)
    void engineDown_is500(Split split) {
        assertThat(statuses(parse(bytes("engine-down-ieof.response.bin"), split))).containsExactly(200, 500);
        assertThat(statuses(parse(bytes("engine-down-continue.response.bin"), split))).containsExactly(200, 100, 500);
    }

    @Test
    void noEngine_is204_evenForAnInfectedFile() {
        // Pourquoi la sonde canari existe (REQ-017) : ce 204 ne se distingue pas d'un fichier propre.
        assertThat(statuses(parse(bytes("no-engine-infected-ieof.response.bin"), Split.WHOLE)))
                .containsExactly(200, 204);
    }

    @Test
    void noEngine_fileLargerThanThePreview_is204RightAfterThePreview_withoutContinue() {
        // Avec son moteur, c-icap demande d'abord la suite (clean-continue : 200, 100, 204).
        assertThat(statuses(parse(bytes("no-engine-infected-continue.response.bin"), Split.WHOLE)))
                .containsExactly(200, 204);
        // c-icap-client n'a donc envoyé que le preview : la requête s'arrête à son chunk final,
        // avant le marqueur de la fin du fichier.
        var request = new String(bytes("no-engine-infected-continue.request.bin"), StandardCharsets.ISO_8859_1);
        assertThat(request).contains("Preview: 1024\r\n", "Content-Length: 3455\r\n").endsWith("\r\n0\r\n\r\n")
                .doesNotContain("GE-TELEVERSE-ICAP-TEST-MARKER");
    }

    @ParameterizedTest
    @ValueSource(strings = {"options", "clean-ieof", "clean-continue", "infected-ieof", "infected-continue",
            "engine-down-ieof", "engine-down-continue", "no-engine-infected-ieof", "no-engine-infected-continue"})
    void fakeServerSplit_cutsEachRecording_whereThisParserEndsAResponse(String name) {
        // FakeIcapServer découpe les enregistrements sans ce lecteur : les deux doivent
        // trouver les mêmes frontières, sinon le faux serveur rejouerait des morceaux de réponse.
        var whole = bytes(name + ".response.bin");
        var parts = FakeIcapServer.recorded(name);

        assertThat(parts.stream().mapToInt(p -> p.length).sum()).isEqualTo(whole.length);
        assertThat(parts).hasSameSizeAs(parse(whole, Split.WHOLE));
        int at = 0;
        for (var part : parts) {
            assertThat(part).isEqualTo(Arrays.copyOfRange(whole, at, at + part.length));
            at += part.length;
            // Seule, chaque partie est exactement une réponse complète.
            assertThat(parse(part, Split.WHOLE)).singleElement()
                    .satisfies(r -> assertThat(r.bodyComplete()).isTrue());
        }
    }

    @Test
    void truncatedBody_givesAnIncompleteResponse() {
        var bytes = bytes("infected-ieof.response.bin");
        // Sans le chunk final « 0\r\n\r\n ».
        var r = parse(Arrays.copyOf(bytes, bytes.length - 5), Split.WHOLE);

        assertThat(r.getLast().status()).isEqualTo(200);
        assertThat(r.getLast().bodyComplete()).isFalse();
    }

    @Test
    void cleanTwoHundred_withCompleteBody() {
        var r = parse(ascii("ICAP/1.0 200 OK\r\nISTag: \"x\"\r\nEncapsulated: res-hdr=0, res-body=38\r\n\r\n"
                + "HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\n"
                + "3\r\nabc\r\n0\r\n\r\n"), Split.BYTE_BY_BYTE);

        assertThat(r).singleElement().satisfies(x -> {
            assertThat(x.status()).isEqualTo(200);
            assertThat(x.httpStatus()).isEqualTo(200);
            assertThat(x.bodyComplete()).isTrue();
        });
    }

    @ParameterizedTest
    @EnumSource(Split.class)
    void endOfHeaders_isFoundAfterAStrayCarriageReturn(Split split) {
        // « \r\r\n\r\n » : le premier CR n'entame pas la fin des en-têtes, le second oui.
        var r = parse(ascii("ICAP/1.0 204 Unmodified\r\nISTag: \"x\"\r\r\n\r\nICAP/1.0 204 Unmodified\r\n\r\n"), split);

        assertThat(statuses(r)).containsExactly(204, 204);
        assertThat(r.getFirst().headers().first("ISTag")).isEqualTo("\"x\"");
    }

    @Test
    void manyHeaderLines_upToTheLimit_areAllRead() {
        // 16 Ko d'en-têtes en lignes courtes : le cas où le lecteur voit le plus de fins de ligne.
        var sb = new StringBuilder("ICAP/1.0 204 Unmodified\r\n");
        int lines = 0;
        while (sb.length() + 8 <= IcapResponseParser.MAX_HEADER_BYTES - 2) {
            sb.append("X-A: b\r\n");
            lines++;
        }
        int expected = lines;
        var r = parse(ascii(sb + "\r\n"), Split.WHOLE);

        assertThat(expected).isGreaterThan(2000);
        assertThat(r).singleElement().satisfies(x -> assertThat(x.headers().all("X-A")).hasSize(expected));
    }

    @Test
    void closedBeforeAnyByte_isNoResponse() {
        assertThat(parse(new byte[0], Split.WHOLE)).isEmpty();
    }

    @Test
    void closedInTheMiddleOfTheHeaders_isAProtocolError() {
        assertThatThrownBy(() -> parse(ascii("ICAP/1.0 204 Unmodified\r\nISTag:"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class);
    }

    @Test
    void malformedStatusLine_isAProtocolError() {
        assertThatThrownBy(() -> parse(ascii("HTTP/1.1 200 OK\r\n\r\n"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class).hasMessageContaining("status line");
        assertThatThrownBy(() -> parse(ascii("ICAP/1.0 OK\r\n\r\n"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class);
    }

    @Test
    void oversizedIcapHeaders_areRejected() {
        var big = "ICAP/1.0 200 OK\r\nX-Big: " + "a".repeat(IcapResponseParser.MAX_HEADER_BYTES) + "\r\n\r\n";
        assertThatThrownBy(() -> parse(ascii(big), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class).hasMessageContaining("larger than");
    }

    @Test
    void oversizedEncapsulatedHeaders_areRejected() {
        var r = "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=" + IcapResponseParser.MAX_HEADER_BYTES + "\r\n\r\n";
        assertThatThrownBy(() -> parse(ascii(r), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class).hasMessageContaining("encapsulated headers larger");
    }

    @Test
    void largeBody_isSkippedWithoutBeingKept() {
        // 10 Mo de corps en chunks de 1 Mo : lus et jetés.
        var parser = new IcapResponseParser();
        var out = new ArrayList<IcapResponse>();
        parser.feed(Unpooled.wrappedBuffer(ascii(
                "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\nHTTP/1.1 200 OK\r\n\r\n")), out::add);
        var chunk = new byte[1 << 20];
        for (int i = 0; i < 10; i++) {
            parser.feed(Unpooled.wrappedBuffer(ascii("100000\r\n")), out::add);
            parser.feed(Unpooled.wrappedBuffer(chunk), out::add);
            parser.feed(Unpooled.wrappedBuffer(ascii("\r\n")), out::add);
        }
        assertThat(out).isEmpty();
        parser.feed(Unpooled.wrappedBuffer(ascii("0\r\n\r\n")), out::add);

        assertThat(out).singleElement().satisfies(x -> assertThat(x.bodyComplete()).isTrue());
    }

    @Test
    void chunkLongerThanDeclared_isAProtocolError() {
        assertThatThrownBy(() -> parse(ascii("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\n"
                + "HTTP/1.1 200 OK\r\n\r\n" + "2\r\nabc\r\n0\r\n\r\n"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class);
    }

    @Test
    void malformedEncapsulatedHeader_isAProtocolError() {
        assertThatThrownBy(() -> parse(ascii("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=x\r\n\r\n"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class);
        assertThatThrownBy(() -> parse(ascii("ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0\r\n\r\n"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class).hasMessageContaining("body entry");
    }

    // --- Constat G6 de la revue : chaque refus du lecteur, jamais une réponse rendue.

    private static final String HTTP_200 = "HTTP/1.1 200 OK\r\n\r\n";
    private static final String WITH_BODY = "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\n" + HTTP_200;

    /** Réponses mal formées et le texte attendu de l'erreur ; aussi rejouées par {@code IcapScannerTest}. */
    static Stream<Arguments> malformedResponses() {
        return Stream.of(
                Arguments.of("closed inside the encapsulated headers",
                        "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\nHTTP/1.1 200",
                        "connection closed in the middle of the encapsulated headers"),
                Arguments.of("continuation line without a header",
                        "ICAP/1.0 204 Unmodified\r\n\tfolded\r\nISTag: \"x\"\r\n\r\n",
                        "ICAP header continuation without a header"),
                Arguments.of("header line without a colon",
                        "ICAP/1.0 204 Unmodified\r\nISTag \"x\"\r\n\r\n",
                        "malformed ICAP header line: ISTag \"x\""),
                Arguments.of("header line without a name",
                        "ICAP/1.0 204 Unmodified\r\n: x\r\n\r\n",
                        "malformed ICAP header line: : x"),
                Arguments.of("Encapsulated offsets out of order",
                        "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=19, res-body=0\r\n\r\n" + HTTP_200 + "0\r\n\r\n",
                        "Encapsulated offsets not in order: res-hdr=19, res-body=0"),
                Arguments.of("encapsulated status line that is not HTTP",
                        "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=19\r\n\r\nICAP/1.0 200 OK\r\n\r\n0\r\n\r\n",
                        "malformed encapsulated HTTP status line: ICAP/1.0 200 OK"),
                Arguments.of("encapsulated status line without a status",
                        "ICAP/1.0 200 OK\r\nEncapsulated: res-hdr=0, res-body=18\r\n\r\nHTTP/1.1 OK fine\r\n\r\n0\r\n\r\n",
                        "malformed encapsulated HTTP status line: HTTP/1.1 OK fine"),
                Arguments.of("chunk size that is not hexadecimal",
                        WITH_BODY + "xyz\r\nabc\r\n0\r\n\r\n", "malformed chunk size line: xyz"),
                Arguments.of("negative chunk size",
                        WITH_BODY + "-3\r\nabc\r\n0\r\n\r\n", "malformed chunk size line: -3"),
                Arguments.of("empty chunk size line",
                        WITH_BODY + "\r\nabc\r\n0\r\n\r\n", "malformed chunk size line:"),
                Arguments.of("chunk size of 16 hexadecimal digits",
                        WITH_BODY + "1000000000000000\r\nabc", "malformed chunk size line: 1000000000000000"),
                Arguments.of("chunk line over 1024 bytes",
                        WITH_BODY + "3;" + "x".repeat(1100) + "\r\nabc\r\n0\r\n\r\n", "chunk line longer than 1024 bytes"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedResponses")
    void malformedResponse_isAProtocolError_howeverTheBytesArrive(String label, String raw, String message) {
        for (var split : Split.values()) {
            var out = new ArrayList<IcapResponse>();
            assertThatThrownBy(() -> out.addAll(parse(ascii(raw), split))).as(split.name())
                    .isInstanceOf(IcapProtocolException.class).hasMessage(message);
        }
    }

    // --- Constat R2-2 de la seconde revue : une requête par connexion.

    private static List<IcapResponse> parseOneRequest(String raw, java.util.function.Predicate<IcapHeaders> decided) {
        var parser = IcapResponseParser.forOneRequest(decided);
        var out = new ArrayList<IcapResponse>();
        parser.feed(Unpooled.wrappedBuffer(ascii(raw)), out::add);
        parser.end(out::add);
        return out;
    }

    @Test
    void forOneRequest_ignoresTheBytesAfterTheFirstFinalResponse() {
        // Un CRLF CRLF de trop, ou n'importe quoi d'autre, après la réponse finale : ignoré.
        for (var after : List.of("\r\n\r\n", "garbage\r\n\r\n", "ICAP/1.0 500 Server Error\r\n\r\n", "ICAP/1.0 2")) {
            assertThat(statuses(parseOneRequest("ICAP/1.0 100 Continue\r\n\r\nICAP/1.0 204 No Content\r\n\r\n" + after,
                    h -> false))).as(after).containsExactly(100, 204);
            assertThat(parseOneRequest(WITH_BODY + "0\r\n\r\n" + after, h -> false))
                    .singleElement().satisfies(r -> assertThat(r.bodyComplete()).isTrue());
        }
    }

    @Test
    void forOneRequest_givesTheResponseAtItsHeaders_whenTheyDecide() {
        var head = "ICAP/1.0 200 OK\r\nX-Infection-Found: Type=0; Resolution=2; Threat=Win.Test;\r\n"
                + "Encapsulated: res-hdr=0, res-body=19\r\n\r\n";
        // La suite est mal formée, coupée ou absente : la réponse est déjà rendue.
        for (var rest : List.of("HTTP/1", HTTP_200 + "2\r\nabc\r\n", HTTP_200 + "0\r\n\r\n", "")) {
            assertThat(parseOneRequest(head + rest, h -> h.contains("X-Infection-Found"))).as(rest)
                    .singleElement().satisfies(r -> {
                        assertThat(r.status()).isEqualTo(200);
                        assertThat(r.headers().first("X-Infection-Found")).contains("Threat=Win.Test;");
                        assertThat(r.httpStatus()).isNull();
                        assertThat(r.bodyComplete()).isFalse();
                    });
        }
        // Sans en-tête qui décide, la même suite mal formée reste une erreur.
        assertThatThrownBy(() -> parseOneRequest(head.replace("X-Infection-Found", "X-Other") + HTTP_200 + "2\r\nabc\r\n",
                h -> h.contains("X-Infection-Found"))).isInstanceOf(IcapProtocolException.class);
        // Un 100 Continue n'est jamais une réponse finale, même avec un tel en-tête.
        assertThat(statuses(parseOneRequest("ICAP/1.0 100 Continue\r\nX-Infection-Found: x\r\n\r\nICAP/1.0 204 No Content\r\n\r\n",
                h -> h.contains("X-Infection-Found")))).containsExactly(100, 204);
    }

    @Test
    void chunkLine_of1024BytesWithItsCarriageReturn_isAccepted_oneMoreIsRefused() {
        // La borne elle-même : le CR de fin de ligne compte dans les 1024 octets.
        var extension = ";" + "x".repeat(1021);
        assertThat(parse(ascii(WITH_BODY + "3" + extension + "\r\nabc\r\n0\r\n\r\n"), Split.WHOLE))
                .singleElement().satisfies(r -> assertThat(r.bodyComplete()).isTrue());
        assertThatThrownBy(() -> parse(ascii(WITH_BODY + "3" + extension + "x\r\nabc\r\n0\r\n\r\n"), Split.WHOLE))
                .isInstanceOf(IcapProtocolException.class).hasMessage("chunk line longer than 1024 bytes");
    }

}
