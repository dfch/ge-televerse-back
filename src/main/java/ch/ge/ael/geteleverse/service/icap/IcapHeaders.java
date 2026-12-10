// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * En-têtes ICAP d'une réponse, noms insensibles à la casse, valeurs multiples.
 *
 * <p>Une valeur garde ses lignes : un en-tête replié (lignes de continuation
 * qui commencent par une espace ou une tabulation) reste une liste de lignes.
 * {@code X-Violations-Found} de c-icap a besoin de cette structure, que la
 * concaténation en une seule ligne perdrait.</p>
 */
public final class IcapHeaders {

    private final Map<String, List<List<String>>> values = new LinkedHashMap<>();

    void add(String name, List<String> lines) {
        values.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                .add(List.copyOf(lines));
    }

    /** Première valeur de l'en-tête, lignes jointes par une espace, ou {@code null}. */
    public String first(String name) {
        var all = values.get(name.toLowerCase(Locale.ROOT));
        return all == null ? null : String.join(" ", all.getFirst()).strip();
    }

    /** Toutes les valeurs de l'en-tête, chacune avec ses lignes, dans l'ordre reçu. */
    public List<List<String>> all(String name) {
        // Vue en lecture seule : seul le lecteur de réponses ajoute des en-têtes.
        return Collections.unmodifiableList(values.getOrDefault(name.toLowerCase(Locale.ROOT), Collections.emptyList()));
    }

    public boolean contains(String name) {
        return values.containsKey(name.toLowerCase(Locale.ROOT));
    }
}
