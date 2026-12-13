// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import xyz.capybara.clamav.ClamavClient;
import xyz.capybara.clamav.commands.scan.result.ScanResult;

import java.io.ByteArrayInputStream;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Scan via le démon clamd, protocole INSTREAM TCP natif (moteur {@code clamd}).
 *
 * <ul>
 *   <li><b>Probe</b> : un PING borné par {@code app.antivirus.timeout}. La lib
 *       {@code clamav-client} n'expose pas de connect-timeout dans ses
 *       constructeurs : un firewall qui blackhole les SYN (pas de RST) figerait
 *       le thread jusqu'au timeout TCP système (~75 s). Le PING est donc
 *       enveloppé dans un {@link CompletableFuture} borné, sans bloquer le
 *       thread qui souscrit au probe.</li>
 *   <li><b>Reconstruction du client</b> : la lib gèle l'IP résolue dans un
 *       {@link java.net.InetSocketAddress} à la construction et ne ré-interroge
 *       jamais le DNS. Un pod clamd qui revient sur une nouvelle endpoint (ou un
 *       conntrack obsolète côté node) resterait sinon coincé. Après un re-probe
 *       en échec, {@link #refreshAfterFailedProbe()} recrée le client, ce qui
 *       force une nouvelle résolution DNS au probe suivant.</li>
 *   <li><b>Scan</b> : appel bloquant de la lib, déporté sur
 *       {@code boundedElastic} pour ne pas occuper la boucle d'événements.</li>
 * </ul>
 */
@Slf4j(topic = "antivirus")
public class ClamdScanner implements MalwareScanner {

    private final AntivirusProperties properties;
    private final Supplier<ClamavClient> clientFactory;
    private volatile ClamavClient client;

    public ClamdScanner(AntivirusProperties properties) {
        this(properties, properties.enabled()
                ? () -> new ClamavClient(properties.host(), properties.port())
                : () -> null);
    }

    /**
     * Constructeur de test : chaque appel au factory peut rendre un client
     * différent, ce qui rend la reconstruction du client observable.
     */
    ClamdScanner(AntivirusProperties properties, Supplier<ClamavClient> clientFactory) {
        this.properties = properties;
        this.clientFactory = clientFactory;
        this.client = clientFactory.get();
    }

    @Override
    public Mono<ScanVerdict> scan(byte[] bytes, String filename) {
        return Mono.fromCallable(() -> client.scan(new ByteArrayInputStream(bytes)))
                .subscribeOn(Schedulers.boundedElastic())
                .doOnNext(result -> log.debug("AV scan response filename={} result={}", filename, result))
                .flatMap(ClamdScanner::toVerdict);
    }

    private static Mono<ScanVerdict> toVerdict(ScanResult result) {
        if (result instanceof ScanResult.OK) {
            return Mono.just(ScanVerdict.Clean.INSTANCE);
        }
        if (result instanceof ScanResult.VirusFound vf) {
            return Mono.just(new ScanVerdict.Infected(flatten(vf.getFoundViruses().values())));
        }
        // ScanResult est scellé (OK / VirusFound), mais on garde un fallback défensif
        // pour un éventuel ajout futur dans la lib : traité comme une panne technique.
        return Mono.error(new IllegalStateException("Unexpected scan result: " + result));
    }

    /**
     * PING borné par {@code app.antivirus.timeout}. Le thread qui souscrit n'est
     * pas bloqué : le PING tourne dans le {@link CompletableFuture}, comme avant,
     * et le timeout l'abandonne sans attendre sa fin (une erreur qui arrive
     * après est ignorée). Journalise l'échec avec l'hôte et le port.
     * L'interruption du thread qui attend le résultat est traitée par
     * {@link AntivirusService}, qui est celui qui attend.
     */
    @Override
    public Mono<ProbeResult> probe() {
        var host = properties.host();
        var port = properties.port();
        var timeout = properties.timeout();
        return Mono.fromFuture(() -> CompletableFuture.runAsync(client::ping))
                .thenReturn(ProbeResult.UP)
                .onErrorResume(e -> {
                    log.warn("Antivirus unreachable host={} port={} error={}", host, port, message(e));
                    return Mono.just(ProbeResult.DOWN);
                })
                .timeout(timeout)
                .onErrorResume(TimeoutException.class, e -> {
                    log.warn("Antivirus probe timeout host={} port={} timeout={}", host, port, timeout);
                    return Mono.just(ProbeResult.DOWN);
                });
    }

    @Override
    public void refreshAfterFailedProbe() {
        var fresh = clientFactory.get();
        if (fresh != null) {
            this.client = fresh;
            log.info("Antivirus client rebuilt — next probe will retry with a fresh DNS resolution");
        }
    }

    @Override
    public String describe() {
        return "host=%s port=%d".formatted(properties.host(), properties.port());
    }

    /**
     * Aplatit la {@code Map<streamName, Collection<signature>>} retournée par
     * clamd en une suite de signatures sans doublon. INSTREAM a quasi toujours
     * une seule entrée (clé « stream »), mais on traite le cas général.
     */
    private static Collection<String> flatten(Collection<? extends Collection<String>> values) {
        Set<String> out = new LinkedHashSet<>();
        for (Collection<String> v : values) out.addAll(v);
        return out;
    }

    /** Message de l'erreur du PING, sans l'enveloppe que le {@link CompletableFuture} peut lui ajouter. */
    private static String message(Throwable t) {
        var cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
        var msg = cause.getMessage();
        return msg != null ? msg : cause.getClass().getSimpleName();
    }
}
