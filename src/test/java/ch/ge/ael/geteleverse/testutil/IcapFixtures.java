// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.testutil;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Données communes des tests du moteur ICAP : échanges enregistrés sur c-icap
 * ({@code src/test/resources/fixtures/icap/}), réponses écrites à la main et
 * marqueur de la signature de test de la pile ({@code src/test/docker/icap/}).
 */
public final class IcapFixtures {

    /** Chaîne détectée par la signature de test, n'importe où dans un fichier. */
    public static final String MARKER = "GE-TELEVERSE-ICAP-TEST-MARKER-7f3c9a2e5b1d4068";
    /** Nom sous lequel ClamAV signale {@link #MARKER}. */
    public static final String MARKER_SIGNATURE = "Televerse.Test.IcapMarker.UNOFFICIAL";

    private IcapFixtures() {
    }

    /** Octets bruts d'un fichier enregistré, par exemple {@code clean-ieof.response.bin}. */
    public static byte[] bytes(String file) {
        try (var in = IcapFixtures.class.getResourceAsStream("/fixtures/icap/" + file)) {
            if (in == null) {
                throw new IllegalArgumentException("no fixture " + file);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Réponse ICAP {@code 200} écrite à la main : en-têtes ICAP donnés, en-tête
     * HTTP encapsulé de statut {@code httpStatus}, puis {@code body} tel quel
     * (corps chunké, complet ou non).
     */
    public static String twoHundred(String icapHeaders, int httpStatus, String body) {
        var http = "HTTP/1.1 " + httpStatus + " X\r\n\r\n";
        return "ICAP/1.0 200 OK\r\n" + icapHeaders + "Encapsulated: res-hdr=0, res-body=" + http.length()
                + "\r\n\r\n" + http + body;
    }

    /** {@code content} suivi de {@link #MARKER}. */
    public static byte[] withMarkerAtTheEnd(byte[] content) {
        var marker = MARKER.getBytes(StandardCharsets.US_ASCII);
        var out = new byte[content.length + marker.length];
        System.arraycopy(content, 0, out, 0, content.length);
        System.arraycopy(marker, 0, out, content.length, marker.length);
        return out;
    }
}
