// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.config;

import ch.ge.ael.geteleverse.config.IcapProperties.Profile;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code app.antivirus.icap.*} : défauts, validation de ce qui part dans la
 * requête ICAP, profil (REQ-014).
 */
class IcapPropertiesTest {

    private static IcapProperties bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate("app.antivirus.icap", IcapProperties.class);
    }

    @Test
    void defaults() {
        var p = new IcapProperties(null, 0, null, false, null, null);

        assertThat(p.host()).isNull();
        assertThat(p.port()).isEqualTo(1344);
        assertThat(p.service()).isEqualTo("avscan");
        assertThat(p.tls()).isFalse();
        assertThat(p.sslBundle()).isEqualTo("trustStore");
        assertThat(p.profile()).isEqualTo(Profile.C_ICAP_CLAMAV);
    }

    @Test
    void binding_withProfileName() {
        var p = bind(Map.of("app.antivirus.icap.host", "c-icap.av.svc", "app.antivirus.icap.port", "11344",
                "app.antivirus.icap.service", "virus_scan?allow204=on", "app.antivirus.icap.tls", "true",
                "app.antivirus.icap.profile", "c-icap-clamav"));

        assertThat(p.host()).isEqualTo("c-icap.av.svc");
        assertThat(p.port()).isEqualTo(11344);
        assertThat(p.service()).isEqualTo("virus_scan?allow204=on");
        assertThat(p.tls()).isTrue();
        assertThat(p.profile()).isEqualTo(Profile.C_ICAP_CLAMAV);
    }

    /**
     * Lie {@code app.antivirus.icap} depuis le premier document d'{@code application.yml}
     * (profil par défaut), avec {@code overrides} en tête comme des variables
     * d'environnement : une faute dans le nom d'un placeholder ferait échouer ces tests.
     */
    private static IcapProperties bindApplicationYml(Map<String, Object> overrides) throws IOException {
        var docs = new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"));
        var env = new StandardEnvironment();
        env.getPropertySources().addFirst(docs.getFirst());
        env.getPropertySources().addFirst(new MapPropertySource("overrides", overrides));
        return Binder.get(env).bind("app.antivirus.icap", IcapProperties.class).get();
    }

    @Test
    void applicationYml_defaults() throws IOException {
        var p = bindApplicationYml(Map.of());

        assertThat(p.host()).isNullOrEmpty();
        assertThat(p.port()).isEqualTo(1344);
        assertThat(p.service()).isEqualTo("avscan");
        assertThat(p.tls()).isFalse();
        assertThat(p.sslBundle()).isEqualTo("trustStore");
        assertThat(p.profile()).isEqualTo(Profile.C_ICAP_CLAMAV);
    }

    @Test
    void applicationYml_environmentVariables() throws IOException {
        var p = bindApplicationYml(Map.of("ANTIVIRUS_ICAP_HOST", "c-icap.av.svc", "ANTIVIRUS_ICAP_PORT", "11344",
                "ANTIVIRUS_ICAP_SERVICE", "virus_scan", "ANTIVIRUS_ICAP_TLS", "true"));

        assertThat(p.host()).isEqualTo("c-icap.av.svc");
        assertThat(p.port()).isEqualTo(11344);
        assertThat(p.service()).isEqualTo("virus_scan");
        assertThat(p.tls()).isTrue();
    }

    @Test
    void unknownProfile_failsBinding() {
        assertThatThrownBy(() -> bind(Map.of("app.antivirus.icap.profile", "trendmicro")))
                .isInstanceOf(BindException.class);
    }

    @Test
    void serviceWithSpacesOrLineBreaks_isRejected() {
        for (var service : new String[]{"avscan ICAP/1.0\r\nX-Injected: 1", "av scan", "avscan\n"}) {
            assertThatThrownBy(() -> new IcapProperties("h", 0, service, false, null, null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("service");
        }
    }

    @Test
    void hostWithInjectedCharacters_isRejected() {
        for (var host : new String[]{"h\r\nX-Injected: 1", "h/path", "h h"}) {
            assertThatThrownBy(() -> new IcapProperties(host, 0, null, false, null, null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("host");
        }
        assertThat(new IcapProperties("[::1]", 0, null, false, null, null).host()).isEqualTo("[::1]");
        assertThat(new IcapProperties("10.0.0.5", 0, null, false, null, null).host()).isEqualTo("10.0.0.5");
    }

    @Test
    void ipv6Literal_withoutBrackets_isRejected_withBrackets_isAccepted() {
        // Constat R2-6 : sans crochets, « icap://::1:1344/avscan » et « Host: ::1:1344 » sont
        // ambigus et la requête est invalide. L'adresse IPv6 s'écrit entre crochets, comme dans une URI.
        for (var host : new String[]{"::1", "2001:db8::5", "fe80::1"}) {
            assertThatThrownBy(() -> new IcapProperties(host, 0, null, false, null, null)).as(host)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("app.antivirus.icap.host: an IPv6 address must be written in brackets, "
                            + "for example [::1]: " + host);
        }
        for (var host : new String[]{"[::1]", "[2001:db8::5]", "[::ffff:10.0.0.5]"}) {
            assertThat(new IcapProperties(host, 0, null, false, null, null).host()).isEqualTo(host);
        }
        // Un port dans l'hôte, ou des crochets autour d'autre chose qu'une adresse IPv6, est refusé aussi.
        for (var host : new String[]{"c-icap:1344", "[c-icap]", "[::1]:1344", "[::1"}) {
            assertThatThrownBy(() -> new IcapProperties(host, 0, null, false, null, null)).as(host)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("app.antivirus.icap.host");
        }
    }
}
