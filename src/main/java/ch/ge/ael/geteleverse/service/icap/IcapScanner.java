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
import java.util.concurrent.atomic.AtomicReference;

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
 *       (REQ-003).</li>
 *   <li><b>Fin</b> : la connexion est fermée dans tous les cas, annulation et
 *       timeout compris (le timeout du scan est posé par {@code AntivirusService}).</li>
 * </ul>
 * <p>Tout reste non bloquant : aucun appel de cette classe n'attend sur la
 * boucle d'événements.</p>
 */
@Slf4j(topic = "antivirus")
public class IcapScanner implements MalwareScanner {

    private final AntivirusProperties antivirus;
    private final IcapProperties icap;
    private final IcapVendorProfile profile;
    private final IcapRequestEncoder encoder;
    private final TcpClient client;
    private final AtomicReference<IcapOptions> options = new AtomicReference<>();

    /**
     * @param sslContext contexte TLS, ou {@code null} sans TLS
     */
    public IcapScanner(AntivirusProperties antivirus, IcapProperties icap, IcapVendorProfile profile,
                       SslContext sslContext) {
        if (icap.host() == null || icap.host().isBlank()) {
            throw new IllegalArgumentException("app.antivirus.icap.host is required with app.antivirus.engine=icap");
        }
        this.antivirus = antivirus;
        this.icap = icap;
        this.profile = profile;
        this.encoder = new IcapRequestEncoder(icap.host(), icap.port(), icap.service());
        var tcp = TcpClient.newConnection()
                .host(icap.host())
                .port(icap.port())
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) antivirus.timeout().toMillis());
        if (sslContext != null) {
            tcp = tcp.secure(spec -> spec.sslContext(sslContext)
                    // Vérifie que le certificat est bien celui de l'hôte configuré (REQ-015).
                    .handlerConfigurator(handler -> {
                        var params = handler.engine().getSSLParameters();
                        params.setEndpointIdentificationAlgorithm("HTTPS");
                        handler.engine().setSSLParameters(params);
                    }));
        }
        this.client = tcp;
    }

    /**
     * Contexte TLS client à partir des autorités de confiance d'un bundle SSL Spring.
     */
    public static SslContext sslContext(SslBundle bundle) {
        try {
            return SslContextBuilder.forClient()
                    .trustManager(bundle.getManagers().getTrustManagerFactory())
                    .build();
        } catch (SSLException e) {
            throw new IllegalStateException("cannot build the TLS context of the ICAP client", e);
        }
    }

    @Override
    public Mono<ScanVerdict> scan(byte[] bytes, String filename) {
        var opts = options.get();
        Integer preview = opts == null ? null : opts.preview();
        int length = bytes.length;
        var head = new ArrayList<ByteBuf>();
        var rest = new ArrayList<ByteBuf>();
        head.add(encoder.respmodHead(preview, length));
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
        return exchange(head, rest, awaitContinue)
                .doOnNext(r -> log.debug("ICAP scan response filename={} status={} httpStatus={} complete={}",
                        filename, r.status(), r.httpStatus(), r.bodyComplete()))
                .map(r -> IcapVerdicts.of(r, profile));
    }

    @Override
    public Mono<ProbeResult> probe() {
        var host = icap.host();
        var port = icap.port();
        var timeout = antivirus.timeout();
        return exchange(List.of(encoder.options()), List.of(), false)
                .timeout(timeout)
                .map(r -> {
                    if (r.status() != 200) {
                        log.warn("Antivirus unreachable host={} port={} error=ICAP status {}", host, port, r.status());
                        return ProbeResult.DOWN;
                    }
                    var methods = r.headers().first("Methods");
                    if (methods != null && !methods.toUpperCase(java.util.Locale.ROOT).contains("RESPMOD")) {
                        log.warn("Antivirus unreachable host={} port={} error=service does not support RESPMOD: {}",
                                host, port, IcapText.clean(methods));
                        return ProbeResult.DOWN;
                    }
                    options.set(IcapOptions.of(r.headers()));
                    return ProbeResult.UP;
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
     * Une requête sur une connexion neuve, jusqu'à la première réponse finale
     * (un {@code 100 Continue} déclenche l'envoi de {@code rest}). La connexion
     * est fermée à la fin, sur erreur et sur annulation.
     */
    private Mono<IcapResponse> exchange(List<ByteBuf> head, List<ByteBuf> rest, boolean awaitContinue) {
        return Mono.usingWhen(
                client.connect(),
                conn -> exchange(conn, head, rest, awaitContinue),
                IcapScanner::close,
                (conn, err) -> close(conn),
                IcapScanner::close);
    }

    private static Mono<IcapResponse> exchange(Connection conn, List<ByteBuf> head, List<ByteBuf> rest,
                                               boolean awaitContinue) {
        var parser = new IcapResponseParser();
        Sinks.Empty<Void> continued = Sinks.empty();

        // map est appelé dans onNext, avant que Reactor Netty ne libère le tampon reçu.
        Mono<IcapResponse> finalResponse = conn.inbound().receive()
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
                        continued.tryEmitEmpty();
                        return false;
                    }
                    return true;
                })
                .next()
                .switchIfEmpty(Mono.error(() -> new IcapProtocolException("connection closed without an ICAP response")));

        Mono<Void> send = conn.outbound().send(Flux.fromIterable(head)).then()
                .then(awaitContinue
                        ? continued.asMono().then(conn.outbound().send(Flux.fromIterable(rest)).then())
                        : Mono.empty())
                // Une réponse finale peut arriver avant la fin de l'envoi, et le serveur
                // fermer la connexion : l'erreur d'écriture qui suit n'est pas une panne,
                // la réponse (ou son absence) décide.
                .onErrorResume(e -> Mono.never());

        return Flux.merge(send.then(Mono.<IcapResponse>empty()), finalResponse).next();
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
