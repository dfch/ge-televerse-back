// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.config;

import ch.ge.ael.geteleverse.config.AntivirusProperties.Engine;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Valeurs de {@code app.antivirus.*} figées avant l'ajout de {@code engine}
 * (feat-1-icap-antivirus Task 105.130) : défauts du record, valeurs de
 * {@code application.yml} et surcharge par variables d'environnement ; puis
 * le choix du moteur (Task 110.120).
 */
class AntivirusPropertiesTest {

    @Test
    void recordDefaults_whenNothingIsSet() {
        var p = new AntivirusProperties(false, null, null, 0, null, null, null, null, null);

        assertThat(p.enabled()).isFalse();
        assertThat(p.engine()).isEqualTo(Engine.CLAMD);
        assertThat(p.host()).isEqualTo("clamav-svc");
        assertThat(p.port()).isEqualTo(3310);
        assertThat(p.timeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(p.scanTimeout()).isEqualTo(Duration.ofSeconds(30));
        assertThat(p.maxStreamSize()).isEqualTo(DataSize.ofMegabytes(60));
        assertThat(p.failMode()).isEqualTo(FailMode.CLOSED);
        assertThat(p.probeInterval()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void blankHost_fallsBackToDefault() {
        assertThat(new AntivirusProperties(true, null, "  ", 0, null, null, null, null, null).host())
                .isEqualTo("clamav-svc");
    }

    @Test
    void applicationYml_defaultProfile() throws IOException {
        var p = bind(Map.of());

        assertThat(p.enabled()).isTrue();
        assertThat(p.host()).isEqualTo("clamav-svc");
        assertThat(p.port()).isEqualTo(3310);
        assertThat(p.timeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(p.scanTimeout()).isEqualTo(Duration.ofSeconds(30));
        assertThat(p.maxStreamSize()).isEqualTo(DataSize.ofMegabytes(60));
        assertThat(p.failMode()).isEqualTo(FailMode.CLOSED);
        assertThat(p.probeInterval()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void applicationYml_environmentVariablesOverrideHostAndPort() throws IOException {
        var p = bind(Map.of("ANTIVIRUS_HOST", "clamav.other-ns.svc", "ANTIVIRUS_PORT", "13310"));

        assertThat(p.host()).isEqualTo("clamav.other-ns.svc");
        assertThat(p.port()).isEqualTo(13310);
    }

    @Test
    void applicationYml_failModeOpen_bindsCaseInsensitively() throws IOException {
        assertThat(bind(Map.of("app.antivirus.fail-mode", "open")).failMode()).isEqualTo(FailMode.OPEN);
    }

    @Test
    void engine_defaultsToClamd_inApplicationYml() throws IOException {
        assertThat(bind(Map.of()).engine()).isEqualTo(Engine.CLAMD);
    }

    @Test
    void engine_environmentVariableSelectsClamd() throws IOException {
        assertThat(bind(Map.of("ANTIVIRUS_ENGINE", "clamd")).engine()).isEqualTo(Engine.CLAMD);
    }

    @Test
    void engine_environmentVariableSelectsIcap() throws IOException {
        assertThat(bind(Map.of("ANTIVIRUS_ENGINE", "icap")).engine()).isEqualTo(Engine.ICAP);
    }

    @Test
    void engine_unknownValue_failsBinding() {
        // Pas de repli silencieux sur clamd : une faute de frappe doit arrêter le démarrage.
        assertThatThrownBy(() -> bind(Map.of("ANTIVIRUS_ENGINE", "clamdd")))
                .isInstanceOf(BindException.class)
                .rootCause().hasMessageContaining("clamdd");
    }

    /**
     * Lie {@code app.antivirus} depuis le premier document d'{@code application.yml}
     * (profil par défaut, sans le document du profil dev), avec {@code overrides}
     * en tête comme le seraient des variables d'environnement.
     */
    private static AntivirusProperties bind(Map<String, Object> overrides) throws IOException {
        var docs = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        PropertySource<?> defaultProfile = docs.getFirst();
        var env = new StandardEnvironment();
        env.getPropertySources().addFirst(defaultProfile);
        env.getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
        return Binder.get(env).bind("app.antivirus", AntivirusProperties.class).get();
    }
}
