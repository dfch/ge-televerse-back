// SPDX-FileCopyrightText: État de Genève
// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Configuration du scan antivirus des uploads. Le moteur est choisi par
 * {@code engine} : {@code clamd} (protocole TCP natif 3310) ou {@code icap}
 * (RFC 3507, réglages dans {@link IcapProperties}).
 *
 * <p>Quand {@code enabled=true}, le moteur est sondé au démarrage puis chaque
 * upload est scanné avant la branche image/PDF. Quand {@code enabled=false}, le
 * service log « disabled » au démarrage et la méthode {@code scan} est un
 * no-op — utile en dev local (pas de moteur antivirus disponible).</p>
 *
 * @param enabled        active la création du client, le probe au démarrage et le scan
 *                       par upload. {@code false} = aucun appel réseau. Profil dev par défaut.
 * @param engine         moteur de scan. {@code CLAMD} par défaut, pour que les déploiements
 *                       existants gardent leur comportement sans changer leur configuration.
 *                       Une valeur inconnue fait échouer le démarrage (liaison de l'enum).
 * @param host           moteur clamd seulement : nom DNS du service clamd. En prod :
 *                       {@code clamav-svc} (même namespace, résolution courte). Surchargeable via
 *                       env var pour pointer un namespace tiers ou un host externe.
 * @param port           moteur clamd seulement : port TCP du démon clamd. Standard 3310.
 * @param timeout        délai max d'un probe (au démarrage et re-probe périodique), pour les
 *                       deux moteurs. clamd : la lib clamav-client n'expose pas de
 *                       connect-timeout, chaque PING est enveloppé dans un
 *                       {@link java.util.concurrent.Future} borné par cette valeur pour ne
 *                       pas figer le pod si clamd est blackholé. ICAP : délai de connexion,
 *                       puis de l'{@code OPTIONS} et du canari. <b>Ne pas augmenter</b> sans
 *                       raison : un probe qui dépasse quelques secondes signale un vrai
 *                       problème côté moteur ou réseau.
 * @param scanTimeout    délai max d'un scan, pour les deux moteurs. Doit couvrir le
 *                       worst-case : envoi d'un fichier au plafond d'upload sur TCP + temps
 *                       de scan côté moteur. Distinct de {@code timeout} car un probe reste
 *                       rapide alors qu'un scan de 10–50 MB prend plusieurs secondes.
 * @param maxStreamSize  moteur clamd seulement : taille max d'un flux scanné. <b>Doit rester
 *                       ≥ {@code app.limits.multipart-ceiling}</b> sinon clamd tronque
 *                       silencieusement le stream → faux négatif (erreur journalisée au
 *                       démarrage).
 * @param failMode       politique en cas de scan en échec (moteur injoignable, timeout,
 *                       erreur protocole, serveur ICAP qui ne scanne pas). {@code CLOSED} =
 *                       refuse l'upload (503). {@code OPEN} = laisse passer (erreur journalisée).
 *                       Défaut prod = CLOSED.
 * @param probeInterval  période entre deux probes de disponibilité après le démarrage.
 *                       Alimente la gauge {@code televerse.av.available} (0/1).
 */
@ConfigurationProperties(prefix = "app.antivirus")
public record AntivirusProperties(
        boolean enabled,
        Engine engine,
        String host,
        int port,
        Duration timeout,
        Duration scanTimeout,
        DataSize maxStreamSize,
        FailMode failMode,
        Duration probeInterval
) {

    public AntivirusProperties {
        if (engine == null) engine = Engine.CLAMD;
        if (host == null || host.isBlank()) host = "clamav-svc";
        if (port <= 0) port = 3310;
        if (timeout == null) timeout = Duration.ofSeconds(5);
        if (scanTimeout == null) scanTimeout = Duration.ofSeconds(30);
        if (maxStreamSize == null) maxStreamSize = DataSize.ofMegabytes(60);
        if (failMode == null) failMode = FailMode.CLOSED;
        if (probeInterval == null) probeInterval = Duration.ofSeconds(30);
    }

    /**
     * Moteur de scan antivirus ({@code app.antivirus.engine}).
     */
    public enum Engine {
        /** Démon clamd, protocole INSTREAM TCP natif. */
        CLAMD,
        /** Serveur ICAP (RFC 3507), cf. {@link IcapProperties}. */
        ICAP
    }

    /**
     * Politique de gestion d'un scan en échec côté moteur (injoignable, timeout,
     * erreur protocole — <b>pas</b> une infection, qui reste toujours bloquée).
     */
    public enum FailMode {
        /** Refuse l'upload : 503 ANTIVIRUS_UNAVAILABLE. Défaut prod : on préfère refuser plutôt que stocker non scanné. */
        CLOSED,
        /** Laisse passer l'upload, erreur journalisée. Réservé aux environnements où l'AV est best-effort. */
        OPEN
    }
}
