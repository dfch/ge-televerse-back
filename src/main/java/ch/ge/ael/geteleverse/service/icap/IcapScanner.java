// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import ch.ge.ael.geteleverse.config.AntivirusProperties;
import ch.ge.ael.geteleverse.config.IcapProperties;
import ch.ge.ael.geteleverse.service.MalwareScanner;
import ch.ge.ael.geteleverse.service.ProbeResult;
import ch.ge.ael.geteleverse.service.ScanVerdict;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelOption;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ssl.SslBundle;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.Connection;
import reactor.netty.tcp.TcpClient;

import javax.net.ssl.SSLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * Scan via un serveur ICAP (RFC 3507), moteur {@code icap}.
 *
 * <ul>
 *   <li><b>Connexion</b> : une connexion neuve par requête, sans pool
 *       ({@link TcpClient#newConnection()}) : le nom d'hôte est résolu à nouveau
 *       une fois le TTL DNS écoulé, sans reconstruction de client comme pour
 *       clamd. Le délai de connexion est {@code app.antivirus.timeout}.</li>
 *   <li><b>Probe</b> : {@code OPTIONS}, borné par {@code app.antivirus.timeout}.
 *       Les valeurs de la réponse ({@code Preview}, {@code ISTag}, ...) servent aux
 *       scans suivants (REQ-008).</li>
 *   <li><b>Scan</b> : {@code RESPMOD} avec {@code Allow: 204}, et un preview si le
 *       dernier {@code OPTIONS} en a annoncé un ; sinon le fichier entier. La
 *       réponse est lue pendant l'envoi : une réponse finale reçue avant la fin
 *       de l'envoi est retenue, et l'erreur d'écriture qui suit est ignorée
 *       (REQ-003). Avec le profil c-icap, un verdict propre rendu dès le preview
 *       d'un fichier plus grand que lui, sans {@code 100 Continue}, est une panne
 *       technique : le serveur n'a pas lu le fichier
 *       ({@link IcapVendorProfile#readsWholeFileBeforeClean()}).</li>
 *   <li><b>Fin</b> : la connexion est fermée dans tous les cas, annulation et
 *       timeout compris (le timeout du scan est posé par {@code AntivirusService}).</li>
 *   <li><b>Sonde canari</b> (REQ-017) : après un {@code OPTIONS} réussi, le probe
 *       scanne la chaîne EICAR et n'est réussi que si le verdict est infecté. Un
 *       {@code OPTIONS} ne prouve que le service répond : un c-icap démarré sans
 *       moteur répond, et laisse tout passer en {@code 204}. Tant qu'aucun canari
 *       n'est revenu infecté depuis le démarrage, et après un canari propre, les
 *       scans d'upload sont des pannes techniques (le fail-mode décide) : un
 *       serveur jamais vérifié ne rend pas de verdict propre. Le canari ne
 *       passe pas par {@code AntivirusService} : ni métrique de scan, ni log de
 *       malware.</li>
 *   <li><b>ISTag sans moteur</b> (profil c-icap) : un verdict propre qui porte
 *       l'{@code ISTag} d'un c-icap sans moteur est une panne technique et met le
 *       scanner dans l'état « ne scanne pas »
 *       ({@link IcapVendorProfile#withoutEngine(String)}). Il vaut aussi quand
 *       plusieurs instances sont derrière l'adresse : le canari, lui, ne voit
 *       qu'une instance par probe, et un canari infecté venu d'une autre rouvrirait
 *       les scans.</li>
 *   <li><b>Limite</b> : un serveur qui cesse de scanner d'une autre façon, sans
 *       que son {@code ISTag} le montre, rend des verdicts propres jusqu'au probe
 *       suivant. Avec une seule instance derrière l'adresse, c'est au plus
 *       {@code app.antivirus.probe-interval} plus la durée du probe (au plus deux
 *       fois {@code app.antivirus.timeout}), et seulement pour les fichiers qui
 *       tiennent dans le preview : les plus grands sont refusés comme une panne
 *       (point « Scan »). Avec plusieurs instances, la borne ne tient pas : un
 *       canari infecté venu d'une autre instance rouvre les scans. La sonde
 *       canari du déploiement (readiness et liveness) retire une telle instance.</li>
 * </ul>
 * <p>Tout reste non bloquant : aucun appel de cette classe n'attend sur la
 * boucle d'événements.</p>
 */
@Slf4j(topic = "antivirus")
public final class IcapScanner implements MalwareScanner {

    private final AntivirusProperties antivirus;
    private final IcapProperties icap;
    private final IcapVendorProfile profile;
    private final IcapRequestEncoder encoder;
    private final TcpClient client;
    private final Limits limits;
    private final AtomicReference<IcapOptions> options = new AtomicReference<>();
    private volatile CanaryState canaryState = CanaryState.UNVERIFIED;

    /** Ce que la sonde canari sait du serveur (REQ-017). */
    private enum CanaryState {
        /** Aucun canari infecté depuis le démarrage : rien ne prouve que le serveur scanne. */
        UNVERIFIED,
        /** Dernier canari infecté : le serveur scanne. */
        SCANNING,
        /** Dernier canari propre : le serveur laisse passer sans scanner. */
        NOT_SCANNING
    }

    /**
     * Valeurs de l'application auxquelles les en-têtes {@code OPTIONS} sont comparés.
     *
     * @param multipartCeiling {@code app.limits.multipart-ceiling} en octets, ou {@code null}
     * @param maxConcurrent    {@code app.admission.upload.max-concurrent}
     * @param probeInterval    {@code app.antivirus.probe-interval}
     */
    public record Limits(Long multipartCeiling, int maxConcurrent, java.time.Duration probeInterval) {
    }

    /**
     * @param sslContext contexte TLS, ou {@code null} sans TLS
     */
    public IcapScanner(AntivirusProperties antivirus, IcapProperties icap, IcapVendorProfile profile,
                       SslContext sslContext, Limits limits) {
        boolean noHost = icap.host() == null || icap.host().isBlank();
        if (noHost && antivirus.enabled()) {
            throw new IllegalArgumentException("app.antivirus.icap.host is required with app.antivirus.engine=icap");
        }
        this.antivirus = antivirus;
        this.icap = icap;
        this.profile = profile;
        this.limits = limits;
        this.encoder = new IcapRequestEncoder(icap.host(), icap.port(), icap.service());
        var tcp = TcpClient.newConnection()
                // Antivirus désactivé sans hôte : le scanner existe mais n'est jamais appelé.
                .host(noHost ? "localhost" : icap.host())
                .port(icap.port())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) antivirus.timeout().toMillis());
        if (sslContext != null) {
            tcp = tcp.secure(spec -> spec.sslContext(sslContext));
        }
        this.client = tcp;
    }

    /**
     * Contexte TLS client à partir des autorités de confiance d'un bundle SSL Spring.
     * Le nom d'hôte est vérifié (REQ-015). Netty 4.2 le fait déjà par défaut, mais
     * ce défaut se désactive pour toute la JVM par une propriété système : il est
     * donc posé ici explicitement.
     */
    public static SslContext sslContext(SslBundle bundle) {
        try {
            return SslContextBuilder.forClient()
                    .trustManager(bundle.getManagers().getTrustManagerFactory())
                    .endpointIdentificationAlgorithm("HTTPS")
                    .build();
        } catch (SSLException e) {
            throw new IllegalStateException("cannot build the TLS context of the ICAP client", e);
        }
    }

    @Override
    public Mono<ScanVerdict> scan(byte[] bytes, String filename) {
        // État du canari lu à l'abonnement, pas à l'assemblage du Mono.
        return Mono.defer(() -> switch (canaryState) {
            case SCANNING -> respmod(bytes, filename, true);
            case UNVERIFIED -> Mono.<ScanVerdict>error(new IcapProtocolException(
                    "the ICAP server is not verified yet (no infected EICAR canary since startup)"));
            case NOT_SCANNING -> Mono.<ScanVerdict>error(new IcapProtocolException(
                    "the ICAP server lets files through without scanning (EICAR canary found clean)"));
        });
    }

    /**
     * Les tampons de la requête sont construits à chaque abonnement : l'envoi les
     * libère, et un second abonnement (un {@code retry}) enverrait sinon des
     * tampons déjà libérés.
     */
    private Mono<ScanVerdict> respmod(byte[] bytes, String filename, boolean upload) {
        return Mono.defer(() -> respmodNow(bytes, filename, upload));
    }

    /**
     * @param upload {@code false} pour le canari, dont le verdict propre a déjà son
     *               propre traitement (état « ne scanne pas » et log du canari)
     */
    private Mono<ScanVerdict> respmodNow(byte[] bytes, String filename, boolean upload) {
        var opts = options.get();
        Integer preview = opts == null ? null : opts.preview();
        int length = bytes.length;
        var head = new ArrayList<ByteBuf>();
        var rest = new ArrayList<ByteBuf>();
        // Preview annoncé : ce qui part vraiment en preview, comme c-icap-client. Un fichier
        // plus petit que le preview du serveur annonce sa propre taille.
        head.add(encoder.respmodHead(preview == null ? null : Math.min(preview, length), length));
        boolean awaitContinue;
        if (preview == null) {
            head.addAll(IcapRequestEncoder.chunks(bytes, 0, length));
            head.add(IcapRequestEncoder.lastChunk());
            awaitContinue = false;
        } else if (length <= preview) {
            head.addAll(IcapRequestEncoder.chunks(bytes, 0, length));
            head.add(IcapRequestEncoder.lastChunkIeof());
            awaitContinue = false;
        } else {
            head.addAll(IcapRequestEncoder.chunks(bytes, 0, preview));
            head.add(IcapRequestEncoder.lastChunk());
            rest.addAll(IcapRequestEncoder.chunks(bytes, preview, length));
            rest.add(IcapRequestEncoder.lastChunk());
            awaitContinue = true;
        }
        return exchange(head, rest, awaitContinue, this::announcesInfection)
                .doOnNext(a -> log.debug("ICAP scan response filename={} status={} httpStatus={} complete={} continued={}",
                        filename, a.response().status(), a.response().httpStatus(), a.response().bodyComplete(),
                        a.continued()))
                .map(a -> {
                    var r = a.response();
                    var verdict = IcapVerdicts.of(r, profile);
                    if (verdict instanceof ScanVerdict.Infected infected) {
                        return infected.withIstag(IcapText.clean(r.headers().first("ISTag")));
                    }
                    // Seul le preview est parti et le serveur n'a pas demandé la suite : pour un
                    // profil dont le moteur lit toujours tout le fichier, ce verdict propre vient
                    // d'un serveur qui n'a pas scanné.
                    if (awaitContinue && !a.continued() && profile.readsWholeFileBeforeClean()) {
                        // Même constat qu'un canari propre : le serveur ne scanne pas. Les uploads
                        // suivants, petits fichiers compris, sont refusés sans attendre le prochain
                        // probe ; un canari infecté rouvre.
                        if (canaryState != CanaryState.NOT_SCANNING) {
                            canaryState = CanaryState.NOT_SCANNING;
                            log.error("Antivirus answered clean without reading the file host={} port={} — the ICAP "
                                    + "server lets files through without scanning (engine missing, file type not "
                                    + "scanned or size limit?); uploads are refused as unavailable", icap.host(), icap.port());
                        }
                        throw new IcapProtocolException("ICAP status " + r.status() + " right after the preview, without "
                                + "100 Continue: the ICAP server did not read the file (engine missing, file type not scanned or size limit?)");
                    }
                    // ISTag d'un serveur sans moteur (constat R2-1) : derrière une même adresse,
                    // cette instance peut répondre entre deux canaris infectés venus d'une autre.
                    var istag = r.headers().first("ISTag");
                    if (upload && profile.withoutEngine(istag)) {
                        if (canaryState != CanaryState.NOT_SCANNING) {
                            canaryState = CanaryState.NOT_SCANNING;
                            log.error("Antivirus answered clean with the ISTag of a server without engine host={} port={} "
                                    + "istag={} — uploads are refused as unavailable until an infected canary",
                                    icap.host(), icap.port(), IcapText.clean(istag));
                        }
                        throw new IcapProtocolException("ICAP status " + r.status() + " with the ISTag of a server without "
                                + "engine (" + IcapText.clean(istag) + "): the ICAP server did not scan the file");
                    }
                    return verdict;
                });
    }

    @Override
    public Mono<ProbeResult> probe() {
        var host = icap.host();
        var port = icap.port();
        var timeout = antivirus.timeout();
        return Mono.defer(() -> exchange(List.of(encoder.options()), List.of(), false, headers -> false))
                .map(Answer::response)
                .timeout(timeout)
                .flatMap(r -> {
                    if (r.status() != 200) {
                        log.warn("Antivirus unreachable host={} port={} error=ICAP status {}", host, port, r.status());
                        return Mono.just(ProbeResult.DOWN);
                    }
                    var methods = r.headers().first("Methods");
                    if (methods != null && !methods.toUpperCase(java.util.Locale.ROOT).contains("RESPMOD")) {
                        log.warn("Antivirus unreachable host={} port={} error=service does not support RESPMOD: {}",
                                host, port, IcapText.clean(methods));
                        return Mono.just(ProbeResult.DOWN);
                    }
                    var fresh = IcapOptions.of(r.headers());
                    var previous = options.getAndSet(fresh);
                    checkOptions(previous, fresh);
                    return canary();
                })
                .onErrorResume(TimeoutException.class, e -> {
                    log.warn("Antivirus probe timeout host={} port={} timeout={}", host, port, timeout);
                    return Mono.just(ProbeResult.DOWN);
                })
                .onErrorResume(e -> {
                    log.warn("Antivirus unreachable host={} port={} error={}", host, port, message(e));
                    return Mono.just(ProbeResult.DOWN);
                });
    }

    /**
     * Scanne EICAR, borné par {@code app.antivirus.timeout}. Infecté : le serveur
     * scanne. Propre : il laisse passer sans scanner, et les uploads sont refusés
     * comme une panne jusqu'au prochain canari infecté. Panne technique : probe
     * en échec, sans changer cet état (un serveur jamais vérifié le reste).
     */
    private Mono<ProbeResult> canary() {
        return respmod(EicarCanary.bytes(), "eicar-canary", false)
                .timeout(antivirus.timeout())
                .map(verdict -> {
                    if (verdict instanceof ScanVerdict.Infected) {
                        if (canaryState == CanaryState.NOT_SCANNING) {
                            log.info("Antivirus canary detected again host={} port={} — uploads are scanned again",
                                    icap.host(), icap.port());
                        }
                        canaryState = CanaryState.SCANNING;
                        return ProbeResult.UP;
                    }
                    canaryState = CanaryState.NOT_SCANNING;
                    log.error("Antivirus canary found clean host={} port={} — the ICAP server lets files through "
                            + "without scanning (engine missing?); uploads are refused as unavailable", icap.host(), icap.port());
                    return ProbeResult.DOWN;
                })
                .onErrorResume(TimeoutException.class, e -> {
                    log.warn("Antivirus canary timeout host={} port={} timeout={}", icap.host(), icap.port(), antivirus.timeout());
                    return Mono.just(ProbeResult.DOWN);
                })
                .onErrorResume(e -> {
                    log.warn("Antivirus canary failed host={} port={} error={}", icap.host(), icap.port(), message(e));
                    return Mono.just(ProbeResult.DOWN);
                });
    }

    /**
     * Compare les valeurs d'{@code OPTIONS} aux réglages de l'application (REQ-008,
     * REQ-009, REQ-016). Journalisé quand une valeur change, pas à chaque probe.
     */
    private void checkOptions(IcapOptions previous, IcapOptions fresh) {
        var ceiling = limits.multipartCeiling();
        if (fresh.maxSize() != null && ceiling != null && fresh.maxSize() < ceiling
                && (previous == null || !fresh.maxSize().equals(previous.maxSize()))) {
            // En-tête non standard : vérification de complément, la protection est le contrat REQ-009.
            log.error("ICAP server Max-Size={} is below app.limits.multipart-ceiling={}: the end of large files "
                    + "may not be scanned", fresh.maxSize(), ceiling);
        }
        if (fresh.maxConnections() != null && fresh.maxConnections() < limits.maxConcurrent()
                && (previous == null || !fresh.maxConnections().equals(previous.maxConnections()))) {
            log.warn("ICAP server Max-Connections={} is below app.admission.upload.max-concurrent={}",
                    fresh.maxConnections(), limits.maxConcurrent());
        }
        var interval = limits.probeInterval();
        if (fresh.optionsTtl() != null && interval != null && fresh.optionsTtl() < interval.toSeconds()
                && (previous == null || !fresh.optionsTtl().equals(previous.optionsTtl()))) {
            log.warn("ICAP server Options-TTL={}s is shorter than app.antivirus.probe-interval={}",
                    fresh.optionsTtl(), interval);
        }
        if (previous == null || !java.util.Objects.equals(previous.istag(), fresh.istag())) {
            log.info("ICAP service options preview={} istag={} options-ttl={} max-connections={}",
                    fresh.preview(), fresh.istag(), fresh.optionsTtl(), fresh.maxConnections());
        }
    }

    /**
     * Un en-tête d'infection du profil suffit au verdict (REQ-005) : la réponse est
     * retenue dès ses en-têtes ICAP, et rien de ce qui suit ne la change en panne.
     */
    private boolean announcesInfection(IcapHeaders headers) {
        return profile.infectionHeaders().stream().anyMatch(headers::contains);
    }

    /** {@code true} si le dernier canari a été vu propre. */
    public boolean notScanning() {
        return canaryState == CanaryState.NOT_SCANNING;
    }

    /** {@code true} si le dernier canari est revenu infecté : les scans d'upload partent. */
    public boolean verified() {
        return canaryState == CanaryState.SCANNING;
    }

    /**
     * Valeurs du dernier {@code OPTIONS} réussi, ou {@code null} avant le premier.
     */
    public IcapOptions options() {
        return options.get();
    }

    @Override
    public String describe() {
        return "host=%s port=%d service=%s tls=%s".formatted(icap.host(), icap.port(), icap.service(), icap.tls());
    }

    /**
     * Réponse finale d'un échange.
     *
     * @param continued {@code true} si un {@code 100 Continue} l'a précédée
     */
    private record Answer(IcapResponse response, boolean continued) {
    }

    /**
     * Une requête sur une connexion neuve, jusqu'à la première réponse finale
     * (un {@code 100 Continue} déclenche l'envoi de {@code rest}) ; ce qui la suit
     * est ignoré. Une réponse finale dont les en-têtes ICAP vérifient
     * {@code decided} est retenue dès ces en-têtes. La connexion est fermée à la
     * fin, sur erreur et sur annulation.
     */
    private Mono<Answer> exchange(List<ByteBuf> head, List<ByteBuf> rest, boolean awaitContinue,
                                  Predicate<IcapHeaders> decided) {
        return Mono.usingWhen(
                client.connect(),
                conn -> exchange(conn, head, rest, awaitContinue, decided),
                IcapScanner::close,
                (conn, err) -> close(conn),
                IcapScanner::close);
    }

    private static Mono<Answer> exchange(Connection conn, List<ByteBuf> head, List<ByteBuf> rest,
                                         boolean awaitContinue, Predicate<IcapHeaders> decided) {
        var parser = IcapResponseParser.forOneRequest(decided);
        Sinks.Empty<Void> continued = Sinks.empty();
        var sawContinue = new AtomicBoolean();

        // map est appelé dans onNext, avant que Reactor Netty ne libère le tampon reçu.
        Mono<Answer> finalResponse = conn.inbound().receive()
                .map(buf -> {
                    var out = new ArrayList<IcapResponse>();
                    parser.feed(buf, out::add);
                    return out;
                })
                .concatWith(Flux.defer(() -> {
                    var out = new ArrayList<IcapResponse>();
                    parser.end(out::add);
                    return Mono.just(out);
                }))
                .concatMapIterable(list -> list)
                .filter(r -> {
                    if (r.status() == 100) {
                        sawContinue.set(true);
                        continued.tryEmitEmpty();
                        return false;
                    }
                    return true;
                })
                .next()
                .map(r -> new Answer(r, sawContinue.get()))
                .switchIfEmpty(Mono.error(() -> new IcapProtocolException("connection closed without an ICAP response")));

        Mono<Void> send = conn.outbound().send(Flux.fromIterable(head)).then()
                .then(awaitContinue
                        ? continued.asMono().then(conn.outbound().send(Flux.fromIterable(rest)).then())
                        : Mono.empty())
                // Une réponse finale peut arriver avant la fin de l'envoi, et le serveur
                // fermer la connexion : l'erreur d'écriture qui suit n'est pas une panne,
                // la réponse (ou son absence) décide. Une vraie panne d'écriture ne se
                // voit sinon qu'au timeout du scan.
                .onErrorResume(e -> {
                    log.debug("ICAP request write ended early error={}", message(e));
                    return Mono.never();
                });

        return Flux.merge(send.then(Mono.<Answer>empty()), finalResponse).next();
    }

    private static Mono<Void> close(Connection conn) {
        return Mono.fromRunnable(conn::dispose);
    }

    private static String message(Throwable e) {
        var cause = e.getCause() != null && e.getMessage() == null ? e.getCause() : e;
        var msg = cause.getMessage();
        return IcapText.clean(msg != null ? msg : cause.getClass().getSimpleName());
    }
}
