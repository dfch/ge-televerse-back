package ch.ge.ael.geteleverse.config;

import ch.ge.ael.geteleverse.config.IcapProperties.Profile;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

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
}
