package ch.ge.ael.geteleverse.controller;

import ch.ge.ael.geteleverse.service.GhostscriptService;
import ch.ge.ael.geteleverse.service.PdfService;
import ch.ge.ael.geteleverse.service.SessionService;
import ch.ge.ael.geteleverse.service.StorageService;
import ch.ge.ael.geteleverse.service.ThumbnailCacheService;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.server.reactive.HttpHandler;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.HttpHandlerConnector;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Base des tests de l'antivirus par l'endpoint d'upload : client HTTP, services
 * simulés, journal {@code antivirus} capturé. Voir {@link AntivirusUploadSupport}.
 */
abstract class AntivirusUploadTestBase {

    @MockitoBean SessionService sessionService;
    @MockitoBean StorageService storageService;
    @MockitoBean PdfService pdfService;
    @MockitoBean GhostscriptService ghostscriptService;
    @MockitoBean ThumbnailCacheService thumbnailCache;

    @Autowired HttpHandler httpHandler;

    WebTestClient client;
    private ListAppender<ILoggingEvent> logs;
    private Logger logger;

    @BeforeEach
    void setUpClientAndMocks() throws Exception {
        client = WebTestClient.bindToServer(new HttpHandlerConnector(httpHandler))
                .responseTimeout(Duration.ofSeconds(90)).build();
        AntivirusUploadSupport.stubHappyPath(sessionService, storageService, pdfService, ghostscriptService,
                thumbnailCache);
        logger = (Logger) LoggerFactory.getLogger("antivirus");
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detachLogs() {
        logger.detachAppender(logs);
    }

    List<String> logLines(Level level) {
        return logs.list.stream().filter(e -> e.getLevel() == level).map(ILoggingEvent::getFormattedMessage).toList();
    }

    /** Un fichier refusé n'atteint ni la conversion, ni le stockage, ni la session. */
    void assertNothingStoredOrProcessed() throws Exception {
        verify(pdfService, never()).convertToPdf(any());
        verify(pdfService, never()).splitPdfToPages(any());
        verify(storageService, never()).storePageFromBytes(any(), any(), any(), any());
        verify(sessionService, never()).reservePageId(any());
    }
}
