// SPDX-FileCopyrightText: État de Genève
// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.AntivirusProperties.FailMode;
import ch.ge.ael.geteleverse.controller.AntivirusUnavailableException;
import ch.ge.ael.geteleverse.controller.InfectedFileException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import reactor.core.Exceptions;
import reactor.core.publisher.Mono;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Politique du scan antivirus des uploads. Le protocole est délégué au
 * {@link MalwareScanner} choisi par {@code app.antivirus.engine} (clamd par
 * défaut, cf. {@link ClamdScanner}).
 *
 * <p>Cycle de vie :</p>
 * <ul>
 *   <li><b>Démarrage</b> : un probe borné par {@code app.antivirus.timeout}
 *       (par étape avec ICAP : l'{@code OPTIONS}, puis le canari)
 *       initialise l'état de disponibilité.</li>
 *   <li><b>Re-probe périodique</b> : un {@link Scheduled} relance le probe toutes
 *       les {@code app.antivirus.probe-interval} et met à jour la gauge
 *       {@code televerse.av.available} (0/1). Permet d'alerter quand le moteur
 *       tombe sans attendre le prochain scan. Après un re-probe en échec, le
 *       scanner peut reconstruire sa connexion
 *       ({@link MalwareScanner#refreshAfterFailedProbe()}).</li>
 *   <li><b>Scan par upload</b> : {@link #scan(byte[], String)} est appelé depuis
 *       {@code UploadController} juste après {@code bufferFilePart}, avant la
 *       branche image/PDF (un seul appel par upload, indépendant du type).</li>
 * </ul>
 *
 * <p>Politique d'échec (fail-mode) : un scan en erreur technique (moteur
 * injoignable, timeout, erreur protocole) est traité selon
 * {@code app.antivirus.fail-mode}. {@code CLOSED} (défaut prod) lève
 * {@link AntivirusUnavailableException} → 503. {@code OPEN} laisse passer
 * l'upload, erreur journalisée. <b>Une infection avérée reste toujours bloquée</b>
 * indépendamment du fail-mode.</p>
 */
@Service
@Slf4j(topic = "antivirus")
public class AntivirusService {

    private final AntivirusProperties properties;
    private final MalwareScanner scanner;
    private final AtomicInteger availableFlag = new AtomicInteger(0);

    private final Timer scanClean;
    private final Timer scanInfected;
    private final Timer scanError;
    private final DistributionSummary scanBytes;
    private final Counter infections;

    public AntivirusService(AntivirusProperties properties, MeterRegistry meterRegistry, MalwareScanner scanner) {
        this.properties = properties;
        this.scanner = scanner;

        this.scanClean = Timer.builder("televerse.av.scan.duration")
                .description("Durée des scans antivirus par appel.")
                .tag("result", "clean")
                .register(meterRegistry);
        this.scanInfected = Timer.builder("televerse.av.scan.duration")
                .tag("result", "infected")
                .register(meterRegistry);
        this.scanError = Timer.builder("televerse.av.scan.duration")
                .tag("result", "error")
                .register(meterRegistry);
        this.scanBytes = DistributionSummary.builder("televerse.av.scan.bytes")
                .description("Taille des flux soumis au scan antivirus (octets).")
                .baseUnit("bytes")
                .register(meterRegistry);
        this.infections = Counter.builder("televerse.av.infections.total")
                .description("Total des infections détectées (toutes signatures confondues).")
                .register(meterRegistry);
        // Ancrée sur `this` (singleton) plutôt que sur le AtomicInteger directement :
        // Micrometer garde l'argument en WeakReference, ancrer sur le service évite
        // que la weak-ref ne se vide pendant que le champ reste atteignable
        // transitivement (même précaution que GhostscriptService).
        Gauge.builder("televerse.av.available", this, av -> av.availableFlag.doubleValue())
                .description("Disponibilité du moteur antivirus vue par ce pod (0 = down, 1 = up).")
                .register(meterRegistry);

        if (!properties.enabled()) {
            log.info("Antivirus disabled (app.antivirus.enabled=false) — uploads will proceed without AV scan");
            return;
        }
        boolean ready = probe();
        if (ready) {
            log.info("Antivirus ready {}", scanner.describe());
        }
    }

    /**
     * État renvoyé par le dernier probe (initial ou re-probe), ou par le
     * dernier scan. Reflète la gauge {@code televerse.av.available}.
     */
    public boolean isAvailable() {
        return availableFlag.get() == 1;
    }

    /**
     * Scanne un fichier déjà bufferisé en mémoire.
     *
     * @return {@code Mono.empty()} si propre ; {@link Mono#error} avec
     *         {@link InfectedFileException} si une signature est détectée ;
     *         {@link Mono#error} avec {@link AntivirusUnavailableException} si
     *         le moteur est injoignable et {@code fail-mode=CLOSED} ;
     *         {@code Mono.empty()} (erreur journalisée) si {@code fail-mode=OPEN}.
     *         No-op {@code Mono.empty()} si le service est désactivé.
     */
    public Mono<Void> scan(byte[] bytes, String filename) {
        if (!properties.enabled()) {
            return Mono.empty();
        }
        long start = System.nanoTime();
        if (log.isDebugEnabled()) {
            log.debug("AV scan request filename={} bytes={} tail={}", filename, bytes.length, tailAscii(bytes, 80));
        }
        return scanner.scan(bytes, filename)
                .timeout(properties.scanTimeout())
                // Un scanner qui se termine sans verdict n'a rien dit du fichier : panne
                // technique, que le fail-mode décide, jamais un verdict propre.
                .switchIfEmpty(Mono.error(() -> new IllegalStateException("the malware scanner returned no verdict")))
                .flatMap(verdict -> handleVerdict(verdict, bytes, filename, start))
                .onErrorResume(err -> handleError(err, filename, start));
    }

    private Mono<Void> handleVerdict(ScanVerdict verdict, byte[] bytes, String filename, long startNanos) {
        long elapsed = System.nanoTime() - startNanos;
        availableFlag.set(1);
        return switch (verdict) {
            case ScanVerdict.Clean clean -> {
                scanClean.record(elapsed, TimeUnit.NANOSECONDS);
                scanBytes.record(bytes.length);
                yield Mono.empty();
            }
            case ScanVerdict.Infected infected -> {
                scanInfected.record(elapsed, TimeUnit.NANOSECONDS);
                infections.increment();
                if (infected.istag() == null) {
                    log.warn("Malware detected filename={} signatures={}", filename, infected.signatures());
                } else {
                    // ISTag : version des signatures du serveur ICAP, pour l'analyse après coup (REQ-016).
                    log.warn("Malware detected filename={} signatures={} istag={}", filename,
                            infected.signatures(), infected.istag());
                }
                yield Mono.error(new InfectedFileException(filename, infected.signatures()));
            }
        };
    }

    private Mono<Void> handleError(Throwable err, String filename, long startNanos) {
        // Une infection avérée est portée par InfectedFileException : on la propage
        // telle quelle, indépendamment du fail-mode (un virus n'est pas une « panne »).
        if (err instanceof InfectedFileException) {
            return Mono.error(err);
        }
        scanError.record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
        availableFlag.set(0);
        log.error("Antivirus scan failed filename={} error={}", filename, err.getMessage());
        return properties.failMode() == FailMode.CLOSED
                ? Mono.error(new AntivirusUnavailableException(err))
                : Mono.empty();
    }

    /**
     * Re-probe périodique de la disponibilité du moteur. Maintient la gauge
     * {@code televerse.av.available} à jour entre deux uploads — sinon, un
     * moteur tombé n'est détecté qu'au premier upload qui sature derrière.
     * Quand {@code enabled=false}, la méthode existe mais ne fait rien
     * (gauge reste à 0). Après un échec, le scanner reconstruit sa connexion
     * si son protocole en a besoin (cf. {@link ClamdScanner}).
     */
    @Scheduled(fixedDelayString = "${app.antivirus.probe-interval:PT30S}", initialDelayString = "${app.antivirus.probe-interval:PT30S}")
    void reprobeAvailability() {
        if (!properties.enabled()) return;
        if (!probe()) {
            scanner.refreshAfterFailedProbe();
        }
    }

    /**
     * Probe synchrone : tourne au démarrage et sur le thread du re-probe
     * planifié, jamais sur la boucle d'événements. Le scanner borne l'attente
     * par {@code app.antivirus.timeout} (par étape avec ICAP) et journalise
     * lui-même l'échec. Si ce thread est interrompu pendant l'attente (arrêt de
     * l'application), le moteur est vu indisponible, sans exception, et le
     * drapeau d'interruption reste posé.
     */
    private boolean probe() {
        ProbeResult result;
        try {
            result = scanner.probe().onErrorReturn(ProbeResult.DOWN).block();
        } catch (RuntimeException e) {
            if (!(Exceptions.unwrap(e) instanceof InterruptedException)) {
                throw e;
            }
            Thread.currentThread().interrupt();
            log.warn("Antivirus probe interrupted {}", scanner.describe());
            result = ProbeResult.DOWN;
        }
        boolean up = result != null && result.available();
        availableFlag.set(up ? 1 : 0);
        return up;
    }

    /**
     * Représentation ASCII des {@code n} derniers octets (non imprimables remplacés
     * par {@code .}). Permet de vérifier au log la présence d'une signature de test
     * (EICAR notamment) en queue de fichier — avant qu'elle ne soit interceptée par
     * un retraitement front (canvas → ré-encodage JPEG qui tronque l'EOI).
     */
    private static String tailAscii(byte[] bytes, int n) {
        int start = Math.max(0, bytes.length - n);
        var sb = new StringBuilder(bytes.length - start);
        for (int i = start; i < bytes.length; i++) {
            int b = bytes[i] & 0xFF;
            sb.append(b >= 32 && b < 127 ? (char) b : '.');
        }
        return sb.toString();
    }
}
