// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.controller;

import ch.qos.logback.classic.Level;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.PDF;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.file;
import static ch.ge.ael.geteleverse.controller.AntivirusUploadSupport.upload;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code engine=icap}, serveur injoignable (port 1, refusé tout de suite),
 * {@code fail-mode=closed} : {@code 503 ANTIVIRUS_UNAVAILABLE}, rien n'est
 * stocké (feat-1-icap-antivirus ACC-004). Sans pile Docker.
 */
@SpringBootTest(classes = AntivirusUploadSupport.SlimApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {"app.security.enabled=false",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration",
                "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://test.invalid/jwks",
                "app.antivirus.enabled=true", "app.antivirus.timeout=PT3S", "app.antivirus.scan-timeout=PT10S",
                "app.antivirus.engine=icap", "app.antivirus.icap.host=127.0.0.1", "app.antivirus.icap.port=1",
                "app.antivirus.fail-mode=closed"})
class AntivirusUploadIcapUnreachableClosedTest extends AntivirusUploadTestBase {

    @Test
    void upload_isRefusedWith503() throws Exception {
        upload(client, "doc.pdf", file(PDF, 2000)).expectStatus().isEqualTo(503)
                .expectHeader().exists("Retry-After")
                .expectBody().jsonPath("$.error").isEqualTo("ANTIVIRUS_UNAVAILABLE");
        assertNothingStoredOrProcessed();
        assertThat(logs.lines(Level.ERROR)).anySatisfy(l -> assertThat(l).startsWith("Antivirus scan failed filename=doc.pdf"));
    }
}
