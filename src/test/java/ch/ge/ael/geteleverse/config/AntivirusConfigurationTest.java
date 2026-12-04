package ch.ge.ael.geteleverse.config;

import ch.ge.ael.geteleverse.service.ClamdScanner;
import ch.ge.ael.geteleverse.service.MalwareScanner;
import ch.ge.ael.geteleverse.service.icap.IcapScanner;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Choix du scanner selon {@code app.antivirus.engine} (feat-1-icap-antivirus
 * Task 130.100), log du moteur au démarrage (Task 130.130) et erreur de
 * démarrage de REQ-018 (ACC-022).
 */
class AntivirusConfigurationTest {

    @Configuration
    @EnableConfigurationProperties({AntivirusProperties.class, IcapProperties.class, LimitsProperties.class,
            UploadAdmissionProperties.class})
    static class Props {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Props.class, AntivirusConfiguration.class)
            .withPropertyValues("app.limits.multipart-ceiling=50MB");

    private ListAppender<ILoggingEvent> logs;
    private Logger logger;

    @BeforeEach
    void attach() {
        logger = (Logger) LoggerFactory.getLogger("antivirus");
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(logs);
    }

    private List<String> lines(Level level) {
        return logs.list.stream().filter(e -> e.getLevel() == level).map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void defaultEngine_isClamd() {
        runner.withPropertyValues("app.antivirus.enabled=true", "app.antivirus.host=clamd.test")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(MalwareScanner.class)).isInstanceOf(ClamdScanner.class);
                    assertThat(lines(Level.INFO)).contains("Antivirus engine=clamd enabled=true host=clamd.test port=3310");
                });
    }

    @Test
    void engineIcap_givesTheIcapScanner() {
        runner.withPropertyValues("app.antivirus.enabled=true", "app.antivirus.engine=icap",
                        "app.antivirus.icap.host=icap.test")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(MalwareScanner.class)).isInstanceOf(IcapScanner.class);
                    assertThat(lines(Level.INFO)).contains(
                            "Antivirus engine=icap enabled=true host=icap.test port=1344 service=avscan tls=false");
                });
    }

    @Test
    void engineIcap_withoutHost_failsStartup() {
        runner.withPropertyValues("app.antivirus.enabled=true", "app.antivirus.engine=icap")
                .run(ctx -> assertThat(ctx).hasFailed().getFailure()
                        .rootCause().hasMessageContaining("app.antivirus.icap.host is required"));
    }

    @Test
    void engineIcap_withoutHost_startsWhenAntivirusIsDisabled() {
        runner.withPropertyValues("app.antivirus.enabled=false", "app.antivirus.engine=icap")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void unknownEngine_failsStartup() {
        runner.withPropertyValues("app.antivirus.engine=kaspersky")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void clamdStreamSizeBelowCeiling_logsAnError_butStarts() {
        runner.withPropertyValues("app.antivirus.enabled=true", "app.antivirus.max-stream-size=40MB")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(lines(Level.ERROR)).singleElement().asString()
                            .startsWith("app.antivirus.max-stream-size=41943040B is below app.limits.multipart-ceiling=52428800 bytes");
                });
    }

    @Test
    void clamdStreamSizeAtOrAboveCeiling_logsNoError() {
        runner.withPropertyValues("app.antivirus.enabled=true", "app.antivirus.max-stream-size=60MB")
                .run(ctx -> assertThat(lines(Level.ERROR)).isEmpty());
    }
}
