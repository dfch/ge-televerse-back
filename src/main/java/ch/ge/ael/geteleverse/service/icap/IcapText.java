// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

/**
 * Nettoyage des valeurs reçues du serveur ICAP (noms de signatures, ISTag,
 * texte d'erreur) avant de les journaliser ou de les mettre dans une
 * exception : un serveur compromis ou mal configuré ne doit pas pouvoir
 * forger de lignes de log ni en gonfler la taille (REQ-011).
 */
public final class IcapText {

    /** Longueur maximale d'une valeur nettoyée. */
    public static final int MAX_LENGTH = 256;

    private IcapText() {
    }

    /**
     * Retire les caractères de contrôle (dont CR, LF, TAB, NUL) et tronque à
     * {@link #MAX_LENGTH} caractères. {@code null} reste {@code null}.
     */
    public static String clean(String value) {
        if (value == null) {
            return null;
        }
        var sb = new StringBuilder(Math.min(value.length(), MAX_LENGTH));
        for (int i = 0; i < value.length() && sb.length() < MAX_LENGTH; i++) {
            char c = value.charAt(i);
            if (!Character.isISOControl(c)) {
                sb.append(c);
            }
        }
        return sb.toString().strip();
    }
}
