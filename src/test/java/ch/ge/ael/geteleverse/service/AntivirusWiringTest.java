// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusConfiguration;
import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.config.LimitsProperties;
import ch.ge.ael.geteleverse.config.UploadAdmissionProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Câblage Spring d'{@link AntivirusService} figé avant le refactor
 * (feat-1-icap-antivirus Task 105.130) : avec {@code enabled=true} et la
 * configuration par défaut, le bean est créé avec le client clamd, le probe
 * de démarrage tourne, et le re-probe est planifié à {@code probe-interval}.
 * Le port 1 refuse la connexion tout de suite : pas besoin de clamd.
 */
@SpringBootTest(classes = AntivirusWiringTest.App.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "app.antivirus.enabled=true",
                "app.antivirus.host=127.0.0.1",
                "app.antivirus.port=1",
                "app.antivirus.timeout=PT2S"
        })
class AntivirusWiringTest {

    @SpringBootApplication(scanBasePackages = "ch.ge.ael.geteleverse.fake-package")
    @EnableScheduling
    @EnableConfigurationProperties({AntivirusProperties.class, IcapProperties.class, LimitsProperties.class,
            UploadAdmissionProperties.class})
    @Import({AntivirusConfiguration.class, AntivirusService.class})
    static class App {}

    @Autowired AntivirusService service;
    @Autowired AntivirusProperties properties;
    @Autowired MalwareScanner scanner;
    @Autowired ScheduledTaskHolder scheduledTasks;

    @Test
    void beanIsCreated_withClamdSettings_andStartupProbeHasRun() {
        assertThat(properties.enabled()).isTrue();
        assertThat(properties.host()).isEqualTo("127.0.0.1");
        assertThat(properties.port()).isEqualTo(1);
        // Moteur par défaut : clamd (Task 110.120).
        assertThat(scanner).isInstanceOf(ClamdScanner.class);
        assertThat(scanner.describe()).isEqualTo("host=127.0.0.1 port=1");
        // Le probe de démarrage a tourné contre un port fermé.
        assertThat(service.isAvailable()).isFalse();
    }

    @Test
    void reprobe_isScheduled_withFixedDelayOfProbeInterval() {
        var reprobes = scheduledTasks.getScheduledTasks().stream()
                .map(t -> t.getTask())
                .filter(t -> t.getRunnable().toString().contains("AntivirusService.reprobeAvailability"))
                .toList();

        assertThat(reprobes).singleElement().satisfies(task -> {
            assertThat(task).isInstanceOf(FixedDelayTask.class);
            var fixed = (FixedDelayTask) task;
            assertThat(fixed.getIntervalDuration()).isEqualTo(Duration.ofSeconds(30));
            assertThat(fixed.getInitialDelayDuration()).isEqualTo(Duration.ofSeconds(30));
        });
    }
}
