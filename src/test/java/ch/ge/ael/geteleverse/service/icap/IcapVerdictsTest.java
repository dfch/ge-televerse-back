// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.service.ScanVerdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static ch.ge.ael.geteleverse.service.icap.IcapResponseParserTest.Split.WHOLE;
import static ch.ge.ael.geteleverse.service.icap.IcapResponseParserTest.parse;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.ascii;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.bytes;
import static ch.ge.ael.geteleverse.testutil.IcapFixtures.twoHundred;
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
        return parse(ascii(raw), WHOLE).getLast();
    }

    @Test
    void recorded_clean_is204Clean() {
        assertThat(verdict(parse(bytes("clean-ieof.response.bin"), WHOLE).getLast()))
                .isEqualTo(ScanVerdict.Clean.INSTANCE);
        assertThat(verdict(parse(bytes("clean-continue.response.bin"), WHOLE).getLast()))
                .isEqualTo(ScanVerdict.Clean.INSTANCE);
    }

    @Test
    void recorded_infected_namesTheSignatureOnce() {
        for (var name : List.of("infected-ieof.response.bin", "infected-continue.response.bin")) {
            // X-Infection-Found et X-Violations-Found nomment la même menace : une seule fois.
            assertThat(verdict(parse(bytes(name), WHOLE).getLast()))
                    .isEqualTo(new ScanVerdict.Infected(List.of("Televerse.Test.IcapMarker.UNOFFICIAL")));
        }
    }

    @Test
    void cIcapProfile_knowsTheIstagOfAServerWithoutEngine_fromTheRecordings() {
        // Constat R2-1 : l'ISTag des réponses d'un c-icap démarré sans clamd, pas celui d'un c-icap avec moteur.
        for (var name : List.of("no-engine-infected-ieof", "no-engine-infected-continue")) {
            assertThat(profile.withoutEngine(parse(bytes(name + ".response.bin"), WHOLE).getLast().headers().first("ISTag")))
                    .as(name).isTrue();
        }
        for (var name : List.of("options", "clean-ieof", "clean-continue", "infected-ieof")) {
            assertThat(profile.withoutEngine(parse(bytes(name + ".response.bin"), WHOLE).getLast().headers().first("ISTag")))
                    .as(name).isFalse();
        }
        assertThat(profile.withoutEngine("CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA")).isTrue();
        assertThat(profile.withoutEngine(null)).isFalse();
        assertThat(profile.withoutEngine("\"CI0001-1B2M2Y8AsgTpgAmY7PhCfgAB\"")).isFalse();
        // Le profil par défaut ne donne aucun sens à l'ISTag (RFC 3507).
        assertThat(new IcapVendorProfile() {
            @Override
            public List<String> infectionHeaders() {
                return List.of();
            }

            @Override
            public List<String> signatures(IcapHeaders headers) {
                return List.of();
            }
        }.withoutEngine("\"CI0001-1B2M2Y8AsgTpgAmY7PhCfgAA\"")).isFalse();
    }

    @Test
    void recorded_engineDown_isATechnicalFailure() {
        var r = parse(bytes("engine-down-ieof.response.bin"), WHOLE).getLast();
        assertThatThrownBy(() -> verdict(r)).isInstanceOf(IcapProtocolException.class).hasMessageContaining("500");
    }

    @Test
    void noContent_withAnInfectionHeaderOfTheProfile_isInfected() {
        // Constat R2-4 : l'en-tête d'infection compte avant le raccourci du 204 (c-icap ne répond
        // pas ainsi, mais un 204 qui annonce une infection n'est pas un verdict propre).
        assertThat(verdict(response("ICAP/1.0 204 No Content\r\n"
                + "X-Infection-Found: Type=0; Resolution=2; Threat=Win.Test;\r\nEncapsulated: null-body=0\r\n\r\n")))
                .isEqualTo(new ScanVerdict.Infected(List.of("Win.Test")));
        assertThat(verdict(response("ICAP/1.0 204 No Content\r\nX-Virus-ID: Win.Test\r\n\r\n")))
                .isEqualTo(new ScanVerdict.Infected(List.of("Win.Test")));
        assertThat(verdict(response("ICAP/1.0 204 No Content\r\nX-Violations-Found: 1\r\n" + ONE_VIOLATION + "\r\n")))
                .isEqualTo(new ScanVerdict.Infected(List.of("Sig.One")));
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
