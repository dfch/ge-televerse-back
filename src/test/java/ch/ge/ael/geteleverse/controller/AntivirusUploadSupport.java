package ch.ge.ael.geteleverse.controller;

import ch.ge.ael.geteleverse.config.AdmissionConfig;
import ch.ge.ael.geteleverse.config.AntivirusConfiguration;
import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AppSecurityProperties;
import ch.ge.ael.geteleverse.config.CorsProperties;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.config.LimitsProperties;
import ch.ge.ael.geteleverse.config.SecurityConfiguration;
import ch.ge.ael.geteleverse.config.SessionCreateProperties;
import ch.ge.ael.geteleverse.config.UploadAdmissionProperties;
import ch.ge.ael.geteleverse.config.UploadFormatProperties;
import ch.ge.ael.geteleverse.model.PageInfo;
import ch.ge.ael.geteleverse.model.SizeProfile;
import ch.ge.ael.geteleverse.model.UploadSession;
import ch.ge.ael.geteleverse.service.AntivirusService;
import ch.ge.ael.geteleverse.service.GhostscriptService;
import ch.ge.ael.geteleverse.service.PdfService;
import ch.ge.ael.geteleverse.service.SessionService;
import ch.ge.ael.geteleverse.service.StorageService;
import ch.ge.ael.geteleverse.service.ThumbnailCacheService;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

/**
 * Outillage des tests de l'antivirus par l'endpoint d'upload
 * (feat-1-icap-antivirus ACC-004, ACC-007).
 *
 * <p>Contexte réduit, comme {@code DocumentControllerTest} et
 * {@code MultipartLimitsTest} : réels, la couche HTTP (codec multipart et ses
 * limites), {@code UploadController}, {@code GlobalExceptionHandler} et toute la
 * chaîne antivirus ({@code AntivirusConfiguration}, {@code AntivirusService},
 * le scanner) ; simulés, la session (Hazelcast), le stockage (S3) et le
 * traitement PDF ou image (natifs OpenCV), qu'un fichier refusé ne doit jamais
 * atteindre. {@code bufferFilePart} lit vraiment la part multipart : le scanner
 * reçoit les octets venus par HTTP.</p>
 */
final class AntivirusUploadSupport {

    private AntivirusUploadSupport() {
    }

    @SpringBootApplication(scanBasePackages = "ch.ge.ael.geteleverse.fake-package")
    @EnableConfigurationProperties({AntivirusProperties.class, IcapProperties.class, LimitsProperties.class,
            UploadAdmissionProperties.class, UploadFormatProperties.class, AppSecurityProperties.class,
            CorsProperties.class, SessionCreateProperties.class})
    @Import({UploadController.class, GlobalExceptionHandler.class, SecurityConfiguration.class,
            AntivirusConfiguration.class, AntivirusService.class})
    static class SlimApp {

        @Bean(AdmissionConfig.UPLOAD_BULKHEAD)
        Bulkhead uploadBulkhead() {
            return Bulkhead.of("upload-test", BulkheadConfig.custom().maxConcurrentCalls(8)
                    .maxWaitDuration(Duration.ofSeconds(5)).build());
        }

        @Bean
        DistributionSummary uploadRawBytes(MeterRegistry registry) {
            return DistributionSummary.builder("televerse.upload.raw.bytes").register(registry);
        }
    }

    /** Propriétés communes : sécurité coupée, antivirus actif. */
    static final String[] PROPERTIES = {
            "app.security.enabled=false",
            "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration",
            "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=https://test.invalid/jwks",
            "app.antivirus.enabled=true",
            "app.antivirus.timeout=PT3S",
            "app.antivirus.scan-timeout=PT60S"
    };

    /**
     * Simule une session XL vide et un traitement qui réussit : un fichier que
     * l'antivirus laisse passer reçoit un {@code 200}.
     */
    static void stubHappyPath(SessionService sessions, StorageService storage, PdfService pdf,
                              GhostscriptService ghostscript, ThumbnailCacheService thumbnails) throws Exception {
        var session = UploadSession.create(SizeProfile.XL, Duration.ofMinutes(15));
        lenient().when(sessions.getSessionAsync(anyString())).thenReturn(Mono.just(session));
        lenient().when(sessions.reservePageId(anyString())).thenReturn(Mono.just(new SessionService.Reservation(
                session.nextPageId(), session.nextPageKey(), session.nextThumbnailKey(), 1)));
        lenient().when(storage.bufferFilePart(any())).thenAnswer(inv -> DataBufferUtils
                .join(inv.<FilePart>getArgument(0).content())
                .map(buffer -> {
                    var bytes = new byte[buffer.readableByteCount()];
                    buffer.read(bytes);
                    DataBufferUtils.release(buffer);
                    return bytes;
                }));
        lenient().when(pdf.convertToPdf(any())).thenReturn("%PDF-1.4 converted".getBytes());
        lenient().when(pdf.countPdfPages(any())).thenReturn(1);
        lenient().when(pdf.splitPdfToPages(any())).thenAnswer(inv -> List.of(inv.<byte[]>getArgument(0)));
        lenient().when(ghostscript.isAvailable()).thenReturn(false);
        lenient().when(ghostscript.recompressPdfIfNeeded(any())).thenAnswer(inv -> Mono.just(inv.<byte[]>getArgument(0)));
        lenient().when(storage.storePageFromBytes(anyString(), anyString(), any(), anyString()))
                .thenAnswer(inv -> Mono.just(new StorageService.StorePageResult(
                        inv.getArgument(0), inv.getArgument(1), 1024L)));
        lenient().when(sessions.attachPage(anyString(), any(), anyInt(), anyLong()))
                .thenAnswer(inv -> attached(session, inv.getArgument(1)));
        lenient().when(sessions.attachPage(anyString(), any(), anyInt(), anyLong(), anyBoolean()))
                .thenAnswer(inv -> attached(session, inv.getArgument(1)));
        lenient().when(thumbnails.delete(any())).thenReturn(Mono.empty());
    }

    private static Mono<SessionService.AttachResult> attached(UploadSession session, PageInfo page) {
        return Mono.just(new SessionService.AttachResult(true,
                session.withAddedPage(page).withRenewedExpiry(Duration.ofMinutes(15))));
    }

    /** {@code POST /api/upload/tok} avec un seul fichier. */
    static WebTestClient.ResponseSpec upload(WebTestClient client, String filename, byte[] content) {
        var body = new MultipartBodyBuilder();
        body.part("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return filename;
            }
        }).contentType(MediaType.APPLICATION_OCTET_STREAM);
        return client.post().uri("/api/upload/tok")
                .body(BodyInserters.fromMultipartData(body.build()))
                .exchange();
    }

    static byte[] concat(byte[]... parts) {
        int n = 0;
        for (var p : parts) {
            n += p.length;
        }
        var out = new byte[n];
        int pos = 0;
        for (var p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    /** Contenu déterministe de {@code size} octets après l'en-tête {@code magic}. */
    static byte[] file(byte[] magic, int size) {
        var body = new byte[Math.max(0, size - magic.length)];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) ('a' + i % 26);
        }
        return concat(magic, body);
    }

    static final byte[] PDF = "%PDF-1.4\n".getBytes();
    static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 0x10, 'J', 'F', 'I', 'F', 0};
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    static final byte[] TIFF = {'I', 'I', '*', 0};
    static final byte[] UNKNOWN = {0, 1, 2, 3, 4, 5, 6, 7};
}
