// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.config;

import ch.ge.ael.geteleverse.service.ClamdScanner;
import ch.ge.ael.geteleverse.service.MalwareScanner;
import ch.ge.ael.geteleverse.service.icap.CIcapClamavProfile;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import ch.ge.ael.geteleverse.service.icap.IcapVendorProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Choisit le {@link MalwareScanner} selon {@code app.antivirus.engine}. Le
 * {@code switch} sur l'enum garantit à la compilation qu'un nouveau moteur
 * a son scanner.
 */
@Configuration
@Slf4j(topic = "antivirus")
public class AntivirusConfiguration {

    @Bean
    MalwareScanner malwareScanner(AntivirusProperties properties, IcapProperties icap, LimitsProperties limits,
                                  UploadAdmissionProperties admission, ObjectProvider<SslBundles> sslBundles) {
        var ceiling = limits.multipartCeiling() != null ? limits.multipartCeiling().toBytes() : null;
        MalwareScanner scanner = switch (properties.engine()) {
            case CLAMD -> {
                checkClamdStreamSize(properties, ceiling);
                yield new ClamdScanner(properties);
            }
            case ICAP -> new IcapScanner(properties, icap, profile(icap.profile()),
                    icap.tls() ? IcapScanner.sslContext(sslBundles.getObject().getBundle(icap.sslBundle())) : null,
                    new IcapScanner.Limits(ceiling, admission.maxConcurrent(), properties.probeInterval()));
        };
        log.info("Antivirus engine={} enabled={} {}", properties.engine().name().toLowerCase(java.util.Locale.ROOT),
                properties.enabled(), scanner.describe());
        return scanner;
    }

    private static IcapVendorProfile profile(IcapProperties.Profile profile) {
        return switch (profile) {
            case C_ICAP_CLAMAV -> new CIcapClamavProfile();
        };
    }

    /**
     * {@code max-stream-size} n'est pas envoyé à clamd : il documente le
     * {@code StreamMaxLength} de {@code clamd.conf}. En dessous du plafond
     * d'upload, clamd tronque le flux en silence et rend un faux négatif
     * (REQ-018). Erreur journalisée sans bloquer le démarrage, pour ne pas
     * changer le comportement des déploiements clamd existants.
     */
    private static void checkClamdStreamSize(AntivirusProperties properties, Long ceiling) {
        if (properties.enabled() && ceiling != null && properties.maxStreamSize().toBytes() < ceiling) {
            log.error("app.antivirus.max-stream-size={} is below app.limits.multipart-ceiling={} bytes: clamd "
                    + "(StreamMaxLength) may truncate large uploads and miss malware at their end",
                    properties.maxStreamSize(), ceiling);
        }
    }
}
