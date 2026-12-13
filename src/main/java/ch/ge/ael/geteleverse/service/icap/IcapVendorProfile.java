// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import java.util.List;

/**
 * Ce qui diffère d'un serveur ICAP à l'autre : les en-têtes qui signalent une
 * infection et la façon d'y lire les noms de signatures. Point d'extension
 * pour les moteurs commerciaux (hors périmètre de feat-1-icap-antivirus).
 *
 * <p>Les règles communes du verdict (statuts ICAP, statut HTTP encapsulé, corps
 * complet) sont dans {@link IcapVerdicts}, pas ici.</p>
 */
public interface IcapVendorProfile {

    /** En-têtes dont la seule présence signale une infection. */
    List<String> infectionHeaders();

    /**
     * Noms de signatures lus dans les en-têtes d'infection, sans doublon, dans
     * l'ordre ; liste vide si aucun n'est lisible. Les valeurs ne sont pas
     * encore nettoyées.
     */
    List<String> signatures(IcapHeaders headers);

    /**
     * {@code true} si le serveur, quand il scanne, demande toujours la suite d'un
     * fichier plus grand que le preview par un {@code 100 Continue} avant de
     * rendre un verdict propre. Un verdict propre rendu dès le preview d'un tel
     * fichier est alors une panne technique et non un verdict : le serveur n'a
     * pas lu le fichier.
     *
     * <p>{@code false} par défaut : la RFC 3507 permet à un serveur de répondre
     * {@code 204} d'après le preview seul, ce n'est pas une règle générale.</p>
     */
    default boolean readsWholeFileBeforeClean() {
        return false;
    }

    /**
     * {@code true} si l'{@code ISTag} d'une réponse (valeur brute de l'en-tête, guillemets
     * compris) est celui d'un serveur qui n'a aucun moteur : un verdict propre portant
     * cet {@code ISTag} est alors une panne technique, pas un verdict.
     *
     * <p>{@code false} par défaut : la RFC 3507 ne donne aucun sens au contenu de
     * l'{@code ISTag}.</p>
     */
    default boolean withoutEngine(String istag) {
        return false;
    }
}
