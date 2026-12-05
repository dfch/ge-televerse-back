package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.service.ScanVerdict;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static ch.ge.ael.geteleverse.service.icap.IcapResponseParserTest.Split.WHOLE;
import static ch.ge.ael.geteleverse.service.icap.IcapResponseParserTest.fixture;
import static ch.ge.ael.geteleverse.service.icap.IcapResponseParserTest.parse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Règles du verdict (REQ-004) et lecture des signatures c-icap (REQ-005),
 * sur les réponses enregistrées puis sur des réponses construites.
 */
class IcapVerdictsTest {

    private final IcapVendorProfile profile = new CIcapClamavProfile();

    private ScanVerdict verdict(IcapResponse r) {
        return IcapVerdicts.of(r, profile);
    }

    private static IcapResponse response(String raw) {
        var parser = new IcapResponseParser();
        var out = new ArrayList<IcapResponse>();
        parser.feed(Unpooled.wrappedBuffer(raw.getBytes(StandardCharsets.ISO_8859_1)), out::add);
        parser.end(out::add);
        return out.getLast();
    }

    private static String twoHundred(String icapHeaders, int httpStatus, String body) {
        var http = "HTTP/1.1 " + httpStatus + " X\r\n\r\n";
        return "ICAP/1.0 200 OK\r\n" + icapHeaders
                + "Encapsulated: res-hdr=0, res-body=" + http.length() + "\r\n\r\n" + http + body;
    }

    @Test
    void recorded_clean_is204Clean() throws IOException {
        assertThat(verdict(parse(fixture("clean-ieof.response.bin"), WHOLE).getLast()))
                .isEqualTo(ScanVerdict.Clean.INSTANCE);
        assertThat(verdict(parse(fixture("clean-continue.response.bin"), WHOLE).getLast()))
                .isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void recorded_infected_namesTheSignatureOnce() throws IOException {
        for (var name : List.of("infected-ieof.response.bin", "infected-continue.response.bin")) {
            // X-Infection-Found et X-Violations-Found nomment la même menace : une seule fois.
            assertThat(verdict(parse(fixture(name), WHOLE).getLast()))
                    .isEqualTo(new ScanVerdict.Infected(List.of("Televerse.Test.IcapMarker.UNOFFICIAL")));
        }
    }

    @Test
    void recorded_engineDown_isATechnicalFailure() throws IOException {
        var r = parse(fixture("engine-down-ieof.response.bin"), WHOLE).getLast();
        assertThatThrownBy(() -> verdict(r)).isInstanceOf(IcapProtocolException.class).hasMessageContaining("500");
    }

    @Test
    void twoHundred_encapsulated200_noInfectionHeader_completeBody_isClean() {
        assertThat(verdict(response(twoHundred("", 200, "3\r\nabc\r\n0\r\n\r\n"))))
                .isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void twoHundred_truncatedBody_withoutInfectionHeader_isATechnicalFailure() {
        // Forme d'un c-icap qui interrompt un envoi partiel après avoir trouvé un virus.
        assertThatThrownBy(() -> verdict(response(twoHundred("", 200, "3\r\nabc\r\n"))))
                .isInstanceOf(IcapProtocolException.class).hasMessageContaining("truncated");
    }

    @Test
    void twoHundred_encapsulated403_withoutHeader_isInfected_unknown() {
        assertThat(verdict(response(twoHundred("", 403, "0\r\n\r\n"))))
                .isEqualTo(new ScanVerdict.Infected(List.of(IcapVerdicts.UNKNOWN)));
    }

    @Test
    void twoHundred_redirect_isInfected() {
        assertThat(verdict(response(twoHundred("", 307, "0\r\n\r\n")))).isInstanceOf(ScanVerdict.Infected.class);
    }

    @Test
    void infectionHeader_wins_evenWithEncapsulated200_andTruncatedBody() {
        var r = response(twoHundred("X-Infection-Found: Type=0; Resolution=2; Threat=Win.Test;\r\n", 200, "3\r\nab"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of("Win.Test")));
    }

    @Test
    void unparsableInfectionHeader_isInfected_unknown() {
        var r = response(twoHundred("X-Infection-Found: garbage\r\n", 200, "0\r\n\r\n"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of(IcapVerdicts.UNKNOWN)));
    }

    @Test
    void foldedViolations_withSeveralThreats() {
        var r = response(twoHundred("X-Violations-Found: 2\r\n\t-\r\n\tSig.One\r\n\t0\r\n\t0\r\n"
                + "\t-\r\n\tSig.Two\r\n\t0\r\n\t0\r\n", 403, "0\r\n\r\n"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of("Sig.One", "Sig.Two")));
    }

    // --- Constat G6 de la revue : nombre de X-Violations-Found illisible ou trop grand.

    private static final String ONE_VIOLATION = "\t-\r\n\tSig.One\r\n\t0\r\n\t0\r\n";

    @ParameterizedTest
    @ValueSource(strings = {"abc", "", "-1", "1.5", "0x1", "99999", "99999999999", "0"})
    void violations_withAnUnreadableOrTooLargeCount_isInfected_unknown(String count) {
        // L'en-tête est là : infecté, même si aucun nom n'en sort. Jamais propre, jamais une exception.
        for (int httpStatus : new int[] {200, 403}) {
            var r = response(twoHundred("X-Violations-Found: " + count + "\r\n" + ONE_VIOLATION, httpStatus, "0\r\n\r\n"));
            assertThat(verdict(r)).as("count=%s http=%d", count, httpStatus)
                    .isEqualTo(new ScanVerdict.Infected(List.of(IcapVerdicts.UNKNOWN)));
        }
    }

    @Test
    void violations_withAnUnreadableCount_keepsTheNameOfTheOtherHeader() {
        var r = response(twoHundred("X-Infection-Found: Type=0; Resolution=2; Threat=Win.Test;\r\n"
                + "X-Violations-Found: abc\r\n" + ONE_VIOLATION, 403, "0\r\n\r\n"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of("Win.Test")));
    }

    @Test
    void violations_withACountLargerThanTheLines_readsTheLinesThatAreThere() {
        var r = response(twoHundred("X-Violations-Found: 9999\r\n" + ONE_VIOLATION, 403, "0\r\n\r\n"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of("Sig.One")));
    }

    @Test
    void violations_withoutAThreatName_isInfected_unknown() {
        var r = response(twoHundred("X-Violations-Found: 1\r\n\t-\r\n\t-\r\n\t0\r\n\t0\r\n", 200, "0\r\n\r\n"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of(IcapVerdicts.UNKNOWN)));
    }

    @Test
    void virusIdHeader_isRead() {
        var r = response(twoHundred("X-Virus-ID: Some.Virus\r\n", 403, "0\r\n\r\n"));
        assertThat(verdict(r)).isEqualTo(new ScanVerdict.Infected(List.of("Some.Virus")));
    }

    @Test
    void signatureNames_areCleanedAndShortened() {
        var longName = "Evil\u0007Name" + "x".repeat(400);
        var r = response(twoHundred("X-Virus-ID: " + longName + "\r\n", 403, "0\r\n\r\n"));
        var names = ((ScanVerdict.Infected) verdict(r)).signatures();
        assertThat(names).singleElement().satisfies(n -> {
            assertThat(n).startsWith("EvilName").hasSize(IcapText.MAX_LENGTH);
            assertThat(n.chars()).noneMatch(Character::isISOControl);
        });
    }

    @Test
    void twoHundred_withoutEncapsulatedHttpHeader_isATechnicalFailure() {
        assertThatThrownBy(() -> verdict(response("ICAP/1.0 200 OK\r\nEncapsulated: null-body=0\r\n\r\n")))
                .isInstanceOf(IcapProtocolException.class);
    }

    @Test
    void otherStatuses_areTechnicalFailures() {
        for (var raw : List.of("ICAP/1.0 404 Not Found\r\n\r\n", "ICAP/1.0 503 Busy\r\n\r\n",
                "ICAP/1.0 400 Bad Request\r\n\r\n")) {
            assertThatThrownBy(() -> verdict(response(raw))).isInstanceOf(IcapProtocolException.class);
        }
    }
}
