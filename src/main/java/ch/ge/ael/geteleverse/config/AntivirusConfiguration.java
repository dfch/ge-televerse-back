package ch.ge.ael.geteleverse.config;

import ch.ge.ael.geteleverse.service.ClamdScanner;
import ch.ge.ael.geteleverse.service.MalwareScanner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Choisit le {@link MalwareScanner} selon {@code app.antivirus.engine}. Le
 * {@code switch} sur l'enum garantit à la compilation qu'un nouveau moteur
 * a son scanner.
 */
@Configuration
public class AntivirusConfiguration {

    @Bean
    MalwareScanner malwareScanner(AntivirusProperties properties) {
        return switch (properties.engine()) {
            case CLAMD -> new ClamdScanner(properties);
        };
    }
}
