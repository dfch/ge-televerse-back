// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import java.util.Collection;
import java.util.List;

/**
 * Verdict d'un scan antivirus. Une panne technique n'est pas un verdict : elle
 * passe par l'erreur du {@code Mono} de {@link MalwareScanner#scan}.
 */
public sealed interface ScanVerdict {

    /** Aucune signature détectée. */
    record Clean() implements ScanVerdict {
        public static final Clean INSTANCE = new Clean();
    }

    /**
     * Au moins une signature détectée ; les noms sont dédoublonnés, dans l'ordre de détection.
     *
     * @param istag {@code ISTag} de la réponse ICAP (version du service et des signatures),
     *              déjà nettoyé, ou {@code null} (clamd n'en a pas)
     */
    record Infected(Collection<String> signatures, String istag) implements ScanVerdict {
        public Infected {
            signatures = List.copyOf(signatures);
        }

        public Infected(Collection<String> signatures) {
            this(signatures, null);
        }

        public Infected withIstag(String istag) {
            return new Infected(signatures, istag);
        }
    }
}
