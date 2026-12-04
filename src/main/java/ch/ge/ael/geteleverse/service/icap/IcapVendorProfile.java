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

    /** Nom du profil, tel qu'en configuration ({@code app.antivirus.icap.profile}). */
    String name();

    /** En-têtes dont la seule présence signale une infection. */
    List<String> infectionHeaders();

    /**
     * Noms de signatures lus dans les en-têtes d'infection, sans doublon, dans
     * l'ordre ; liste vide si aucun n'est lisible. Les valeurs ne sont pas
     * encore nettoyées.
     */
    List<String> signatures(IcapHeaders headers);
}
