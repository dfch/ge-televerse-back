// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration du moteur antivirus {@code icap} ({@code app.antivirus.engine=icap}).
 *
 * <p>Les délais restent ceux d'{@link AntivirusProperties} : {@code timeout}
 * (connexion et probe) et {@code scan-timeout} (un scan), communs aux deux
 * moteurs. {@code app.antivirus.host}, {@code port} et {@code max-stream-size}
 * ne valent que pour clamd.</p>
 *
 * @param host      nom DNS ou adresse IP du serveur ICAP, une adresse IPv6 entre crochets
 *                  ({@code [::1]}). Obligatoire avec le moteur {@code icap}.
 * @param port      port ICAP, 1344 par défaut (RFC 3507).
 * @param service   chemin du service, {@code avscan} par défaut : sur c-icap, l'alias
 *                  {@code virus_scan?allow204=on&sizelimit=off&mode=simple}. Caractères
 *                  d'URI uniquement : il part tel quel dans la ligne de requête.
 * @param tls       {@code true} pour parler ICAP sur TLS (certificat et nom d'hôte vérifiés).
 * @param sslBundle bundle SSL Spring qui porte les autorités de confiance, {@code trustStore}
 *                  par défaut (le même que le client S3).
 * @param profile   profil fournisseur qui lit les en-têtes d'infection, {@code c-icap-clamav}
 *                  par défaut. Une valeur inconnue fait échouer le démarrage.
 */
@ConfigurationProperties(prefix = "app.antivirus.icap")
public record IcapProperties(
        String host,
        int port,
        String service,
        boolean tls,
        String sslBundle,
        Profile profile
) {

    public IcapProperties {
        if (port <= 0) port = 1344;
        if (service == null || service.isBlank()) service = "avscan";
        if (sslBundle == null || sslBundle.isBlank()) sslBundle = "trustStore";
        if (profile == null) profile = Profile.C_ICAP_CLAMAV;
        // L'hôte part dans la ligne de requête et l'en-tête Host : nom DNS, adresse IPv4, ou
        // adresse IPv6 entre crochets. Sans crochets, « icap://::1:1344/avscan » et
        // « Host: ::1:1344 » sont ambigus : le serveur refuse la requête.
        if (host != null && !host.isBlank() && !host.matches("[A-Za-z0-9._-]+")
                && !host.matches("\\[[0-9A-Fa-f.]*:[0-9A-Fa-f:.]*\\]")) {
            if (host.matches("[0-9A-Fa-f.]*:[0-9A-Fa-f:.]*")) {
                throw new IllegalArgumentException("app.antivirus.icap.host: an IPv6 address must be written in brackets, "
                        + "for example [::1]: " + host);
            }
            throw new IllegalArgumentException("app.antivirus.icap.host is not a host name or IP address: " + host);
        }
        // Le chemin part tel quel dans la ligne de requête ICAP : pas d'espace ni
        // de caractère de contrôle, qui permettraient d'y injecter des en-têtes.
        if (!service.matches("[A-Za-z0-9._~!$&'()*+,;=:@/?%-]+")) {
            throw new IllegalArgumentException("app.antivirus.icap.service contains characters not allowed in a URI: " + service);
        }
    }

    /**
     * Profil fournisseur ICAP ({@code app.antivirus.icap.profile}).
     */
    public enum Profile {
        /** c-icap, service virus_scan, moteur clamd_mod. */
        C_ICAP_CLAMAV
    }
}
