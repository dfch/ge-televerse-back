// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.controller;

import ch.ge.ael.geteleverse.service.GhostscriptService;
import ch.ge.ael.geteleverse.service.PdfService;
import ch.ge.ael.geteleverse.service.SessionService;
import ch.ge.ael.geteleverse.service.StorageService;
import ch.ge.ael.geteleverse.service.ThumbnailCacheService;
import ch.ge.ael.geteleverse.testutil.AntivirusLogCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.server.reactive.HttpHandler;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.HttpHandlerConnector;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;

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
    AntivirusLogCapture logs;

    @BeforeEach
    void setUpClientAndMocks() throws Exception {
        client = WebTestClient.bindToServer(new HttpHandlerConnector(httpHandler))
                .responseTimeout(Duration.ofSeconds(90)).build();
        AntivirusUploadSupport.stubHappyPath(sessionService, storageService, pdfService, ghostscriptService,
                thumbnailCache);
        logs = AntivirusLogCapture.start();
    }

    @AfterEach
    void detachLogs() {
        logs.close();
    }

    /** Un fichier refusé n'atteint ni la conversion, ni le stockage, ni la session. */
    void assertNothingStoredOrProcessed() throws Exception {
        verify(pdfService, never()).convertToPdf(any());
        verify(pdfService, never()).splitPdfToPages(any());
        verify(storageService, never()).storePageFromBytes(any(), any(), any(), any());
        verify(sessionService, never()).reservePageId(any());
    }
}
