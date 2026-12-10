// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.service.ScanVerdict;

import java.util.List;

/**
 * Verdict d'une réponse finale à un {@code RESPMOD} (REQ-004, REQ-005), d'après
 * le statut ICAP, les en-têtes d'infection du profil et le statut HTTP
 * encapsulé, jamais d'après le contenu du corps :
 * <ul>
 *   <li>{@code 200} ou {@code 204} avec un en-tête d'infection du profil :
 *       infecté (l'en-tête compte avant le statut, constat R2-4 de la seconde
 *       revue) ;</li>
 *   <li>{@code 204} : propre ;</li>
 *   <li>{@code 200} dont le statut HTTP encapsulé n'est pas {@code 200} (page de
 *       blocage {@code 403}, redirection) : infecté ;</li>
 *   <li>{@code 200}, statut encapsulé {@code 200}, sans en-tête d'infection et
 *       corps complet : propre ;</li>
 *   <li>tout le reste (corps tronqué, absence d'en-tête HTTP encapsulé, autre
 *       statut ICAP) : panne technique, {@link IcapProtocolException}.</li>
 * </ul>
 * <p>Un verdict infecté ne dépend pas du corps : un {@code 200} infecté reste
 * infecté même tronqué. Un en-tête d'infection présent mais illisible donne la
 * signature {@code UNKNOWN}, jamais un verdict propre.</p>
 */
public final class IcapVerdicts {

    /** Signature retenue quand l'infection est certaine mais son nom illisible. */
    public static final String UNKNOWN = "UNKNOWN";

    private IcapVerdicts() {
    }

    public static ScanVerdict of(IcapResponse response, IcapVendorProfile profile) {
        boolean answered = response.status() == 200 || response.status() == 204;
        if (!answered) {
            throw new IcapProtocolException("ICAP status " + response.status());
        }
        boolean infectionHeader = profile.infectionHeaders().stream().anyMatch(response.headers()::contains);
        boolean blocked = response.status() == 200 && response.httpStatus() != null && response.httpStatus() != 200;
        if (infectionHeader || blocked) {
            var names = profile.signatures(response.headers()).stream()
                    .map(IcapText::clean)
                    .filter(s -> s != null && !s.isEmpty())
                    .distinct()
                    .toList();
            return new ScanVerdict.Infected(names.isEmpty() ? List.of(UNKNOWN) : names);
        }
        if (response.status() == 204) {
            return ScanVerdict.Clean.INSTANCE;
        }
        if (response.httpStatus() == null) {
            throw new IcapProtocolException("ICAP 200 without an encapsulated HTTP response header");
        }
        if (!response.bodyComplete()) {
            throw new IcapProtocolException("ICAP 200 with a truncated body");
        }
        return ScanVerdict.Clean.INSTANCE;
    }
}
