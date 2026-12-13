// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.util.unit.DataSize;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Politique d'{@link AntivirusService} avec un {@link MalwareScanner} simulé,
 * sans réseau ni protocole (feat-1-icap-antivirus ACC-015) : la même pour les
 * deux moteurs. Pour chaque fail-mode, un verdict propre, un verdict infecté,
 * une panne technique et un scan qui dépasse {@code scan-timeout} ; on vérifie
 * le résultat, l'exception, les métriques et la gauge.
 */
class AntivirusServicePolicyTest {

    private static final byte[] PAYLOAD = "content".getBytes();

    private static AntivirusProperties props(FailMode failMode) {
        return new AntivirusProperties(true, null, "h", 1, Duration.ofSeconds(1), Duration.ofMillis(200),
                DataSize.ofMegabytes(60), failMode, Duration.ofSeconds(30));
    }

    private record Fixture(AntivirusService service, MeterRegistry registry) {
        long timer(String result) {
            return registry.get("televerse.av.scan.duration").tag("result", result).timer().count();
        }

        double infections() {
            return registry.get("televerse.av.infections.total").counter().count();
        }

        double gauge() {
            return registry.get("televerse.av.available").gauge().value();
        }
    }

    private static Fixture fixture(FailMode failMode, Mono<ScanVerdict> verdict) {
        var scanner = mock(MalwareScanner.class);
        when(scanner.probe()).thenReturn(Mono.just(ProbeResult.UP));
        when(scanner.describe()).thenReturn("mock");
        when(scanner.scan(any(), any())).thenReturn(verdict);
        var registry = new SimpleMeterRegistry();
        return new Fixture(new AntivirusService(props(failMode), registry, scanner), registry);
    }

    @ParameterizedTest
    @EnumSource(FailMode.class)
    void clean(FailMode failMode) {
        var f = fixture(failMode, Mono.just(ScanVerdict.Clean.INSTANCE));

        StepVerifier.create(f.service().scan(PAYLOAD, "f.pdf")).verifyComplete();

        assertThat(f.timer("clean")).isEqualTo(1);
        assertThat(f.timer("error")).isZero();
        assertThat(f.registry().get("televerse.av.scan.bytes").summary().totalAmount()).isEqualTo(PAYLOAD.length);
        assertThat(f.gauge()).isEqualTo(1.0);
    }

    @ParameterizedTest
    @EnumSource(FailMode.class)
    void infected_isBlocked_inBothModes(FailMode failMode) {
        var f = fixture(failMode, Mono.just(new ScanVerdict.Infected(List.of("Sig.A"), "\"tag\"")));

        StepVerifier.create(f.service().scan(PAYLOAD, "f.pdf"))
                .expectErrorSatisfies(e -> assertThat(((InfectedFileException) e).signatures()).containsExactly("Sig.A"))
                .verify();

        assertThat(f.timer("infected")).isEqualTo(1);
        assertThat(f.infections()).isEqualTo(1.0);
        assertThat(f.gauge()).isEqualTo(1.0);
    }

    @ParameterizedTest
    @EnumSource(FailMode.class)
    void technicalFailure_followsTheFailMode(FailMode failMode) {
        var f = fixture(failMode, Mono.error(new IOException("refused")));

        var result = StepVerifier.create(f.service().scan(PAYLOAD, "f.pdf"));
        if (failMode == FailMode.CLOSED) {
            result.expectError(AntivirusUnavailableException.class).verify();
        } else {
            result.verifyComplete();
        }

        assertThat(f.timer("error")).isEqualTo(1);
        assertThat(f.infections()).isZero();
        assertThat(f.gauge()).isEqualTo(0.0);
    }

    @ParameterizedTest
    @EnumSource(FailMode.class)
    void noVerdict_isATechnicalFailure_thatFollowsTheFailMode(FailMode failMode) {
        // Constat R2-5 : un scanner qui se termine sans verdict n'a rien dit du fichier. Ce n'est
        // pas un verdict propre : panne technique, comptée et journalisée comme les autres.
        var f = fixture(failMode, Mono.empty());

        var result = StepVerifier.create(f.service().scan(PAYLOAD, "f.pdf"));
        if (failMode == FailMode.CLOSED) {
            result.expectErrorSatisfies(e -> assertThat(e).isInstanceOf(AntivirusUnavailableException.class)
                    .cause().hasMessage("the malware scanner returned no verdict")).verify();
        } else {
            result.verifyComplete();
        }

        assertThat(f.timer("clean")).isZero();
        assertThat(f.timer("error")).isEqualTo(1);
        assertThat(f.gauge()).isEqualTo(0.0);
    }

    @ParameterizedTest
    @EnumSource(FailMode.class)
    void scanTimeout_followsTheFailMode(FailMode failMode) {
        var f = fixture(failMode, Mono.never());

        var result = StepVerifier.create(f.service().scan(PAYLOAD, "f.pdf"));
        if (failMode == FailMode.CLOSED) {
            result.expectError(AntivirusUnavailableException.class).verify(Duration.ofSeconds(5));
        } else {
            result.expectComplete().verify(Duration.ofSeconds(5));
        }

        assertThat(f.timer("error")).isEqualTo(1);
        assertThat(f.gauge()).isEqualTo(0.0);
    }
}
