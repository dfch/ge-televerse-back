// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import java.util.Base64;

/**
 * Chaîne de test EICAR de la sonde canari (REQ-017).
 *
 * <p>Gardée encodée en Base64 et décodée à l'exécution : jamais en clair dans
 * le source ni dans le {@code .class} (javac fusionne les constantes concaténées),
 * pour que l'antivirus d'un poste de dev ou d'un pipeline ne mette pas le code
 * en quarantaine.</p>
 */
public final class EicarCanary {

    private static final String ENCODED =
            "WDVPIVAlQEFQWzRcUFpYNTQoUF4pN0NDKTd9JEVJQ0FSLVNUQU5EQVJELUFOVElWSVJVUy1URVNULUZJTEUhJEgrSCo=";

    private EicarCanary() {
    }

    /** Les 68 octets de la chaîne EICAR, nouvelle copie à chaque appel. */
    public static byte[] bytes() {
        return Base64.getDecoder().decode(ENCODED);
    }
}
