// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

/**
 * Valeurs retenues de la dernière réponse {@code OPTIONS} réussie (REQ-008),
 * déjà nettoyées.
 *
 * @param preview        taille du preview annoncé, ou {@code null} sans preview
 * @param istag          {@code ISTag} du service (version des signatures), ou {@code null}
 * @param optionsTtl     {@code Options-TTL} en secondes, ou {@code null}
 * @param maxConnections {@code Max-Connections}, ou {@code null}
 * @param maxSize        {@code Max-Size}, en-tête non standard de certains fournisseurs, ou {@code null}
 */
public record IcapOptions(Integer preview, String istag, Integer optionsTtl, Integer maxConnections, Long maxSize) {

    /** Lit une réponse {@code 200} à {@code OPTIONS}. Une valeur illisible est ignorée. */
    public static IcapOptions of(IcapHeaders headers) {
        return new IcapOptions(
                intValue(headers.first("Preview")),
                IcapText.clean(headers.first("ISTag")),
                intValue(headers.first("Options-TTL")),
                intValue(headers.first("Max-Connections")),
                longValue(headers.first("Max-Size")));
    }

    private static Integer intValue(String v) {
        return v != null && v.strip().matches("\\d{1,9}") ? Integer.valueOf(v.strip()) : null;
    }

    private static Long longValue(String v) {
        return v != null && v.strip().matches("\\d{1,18}") ? Long.valueOf(v.strip()) : null;
    }
}
