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

    /** Au moins une signature détectée ; les noms sont dédoublonnés, dans l'ordre de détection. */
    record Infected(Collection<String> signatures) implements ScanVerdict {
        public Infected {
            signatures = List.copyOf(signatures);
        }
    }
}
