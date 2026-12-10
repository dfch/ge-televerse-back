// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.testutil;

import io.netty.handler.ssl.SslContext;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.DisposableServer;
import reactor.netty.NettyInbound;
import reactor.netty.NettyOutbound;
import reactor.netty.tcp.TcpServer;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Faux serveur ICAP en processus pour les tests d'{@code IcapScanner}
 * (feat-1-icap-antivirus Task 140.100).
 *
 * <p>Chaque connexion acceptée prend le script suivant de la file ({@link #enqueue}) ;
 * sans script, la connexion est fermée tout de suite. Un script est une suite
 * d'étapes : quand les octets reçus vérifient une condition ({@link Trigger}),
 * envoyer une réponse, éventuellement après un délai, puis éventuellement fermer.
 * Les réponses viennent en principe des échanges enregistrés sur c-icap
 * ({@link #recorded}), pour que le client et le faux serveur ne partagent pas
 * la même lecture de la RFC 3507. Pour la même raison, cette classe n'utilise
 * aucune classe du client ICAP de l'application.</p>
 *
 * <p>Le serveur garde, par connexion, les octets reçus et la fermeture par le
 * client ({@link Connection}).</p>
 */
public final class FakeIcapServer implements AutoCloseable {

    private final DisposableServer server;
    private final ConcurrentLinkedDeque<Script> scripts = new ConcurrentLinkedDeque<>();
    private final List<Connection> connections = new CopyOnWriteArrayList<>();

    private FakeIcapServer(String bindHost, SslContext sslContext) {
        var tcp = TcpServer.create().host(bindHost).port(0).handle(this::handle);
        if (sslContext != null) {
            tcp = tcp.secure(spec -> spec.sslContext(sslContext));
        }
        this.server = tcp.bindNow(Duration.ofSeconds(5));
    }

    public static FakeIcapServer start() {
        return new FakeIcapServer("127.0.0.1", null);
    }

    /** Serveur sur une autre adresse locale, par exemple {@code ::1} pour IPv6. */
    public static FakeIcapServer startOn(String bindHost) {
        return new FakeIcapServer(bindHost, null);
    }

    public static FakeIcapServer startTls(SslContext serverContext) {
        return new FakeIcapServer("127.0.0.1", serverContext);
    }

    public int port() {
        return server.port();
    }

    /** Ajoute le script de la prochaine connexion. */
    public FakeIcapServer enqueue(Script script) {
        scripts.add(script);
        return this;
    }

    /** Place le script en tête de file : servi avant ceux déjà en file. */
    public FakeIcapServer enqueueFirst(Script script) {
        scripts.addFirst(script);
        return this;
    }

    public List<Connection> connections() {
        return Collections.unmodifiableList(connections);
    }

    @Override
    public void close() {
        server.disposeNow(Duration.ofSeconds(5));
    }

    // --- Une connexion.

    /** Ce que le serveur a vu d'une connexion. */
    public static final class Connection {
        private final ByteArrayOutputStream received = new ByteArrayOutputStream();
        private final CountDownLatch clientClosed = new CountDownLatch(1);

        public synchronized byte[] received() {
            return received.toByteArray();
        }

        public String receivedText() {
            return new String(received(), StandardCharsets.ISO_8859_1);
        }

        /**
         * Attend la fermeture de la connexion. Avec un script qui ne ferme jamais
         * (serveur muet), seule une fermeture par le client y mène.
         */
        public boolean awaitClosed(Duration timeout) throws InterruptedException {
            return clientClosed.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
        }

        synchronized void append(byte[] bytes) {
            received.write(bytes, 0, bytes.length);
        }
    }

    private Mono<Void> handle(NettyInbound in, NettyOutbound out) {
        var conn = new Connection();
        connections.add(conn);
        var script = scripts.poll();
        Sinks.Many<byte[]> outSink = Sinks.many().unicast().onBackpressureBuffer();
        if (script == null) {
            outSink.tryEmitComplete();
            return out.sendByteArray(outSink.asFlux()).then();
        }
        var runner = new Runner(script, conn, outSink);
        // La fin de la lecture n'est pas un signal fiable (l'abonnement est libéré quand
        // l'envoi se termine) : on suit la fermeture de la connexion elle-même.
        in.withConnection(c -> c.onDispose(conn.clientClosed::countDown));
        Disposable reading = in.receive().asByteArray()
                .subscribe(bytes -> {
                    conn.append(bytes);
                    runner.advance();
                }, err -> { }, () -> { });
        runner.advance();
        return out.sendByteArray(outSink.asFlux()).then()
                .doFinally(s -> reading.dispose());
    }

    /** Déroule les étapes d'un script au fil des octets reçus. */
    private static final class Runner {
        private final Script script;
        private final Connection conn;
        private final Sinks.Many<byte[]> out;
        private int next;

        Runner(Script script, Connection conn, Sinks.Many<byte[]> out) {
            this.script = script;
            this.conn = conn;
            this.out = out;
        }

        synchronized void advance() {
            while (next < script.steps.size()) {
                var step = script.steps.get(next);
                if (!step.when.test(conn.received())) {
                    return;
                }
                next++;
                if (step.delay.isZero()) {
                    emit(step);
                } else {
                    Mono.delay(step.delay).subscribe(x -> emit(step));
                }
            }
        }

        private void emit(Step step) {
            var failure = Sinks.EmitFailureHandler.busyLooping(Duration.ofSeconds(2));
            if (step.response != null && step.response.length > 0) {
                out.emitNext(step.response, failure);
            }
            if (step.close) {
                out.emitComplete(failure);
            }
        }
    }

    // --- Scripts.

    private record Step(Trigger when, byte[] response, Duration delay, boolean close) {
    }

    /** Suite d'étapes d'une connexion. Sans étape finale qui ferme, la connexion reste ouverte. */
    public static final class Script {
        private final List<Step> steps = new ArrayList<>();

        public static Script script() {
            return new Script();
        }

        public Script reply(Trigger when, byte[] response) {
            steps.add(new Step(when, response, Duration.ZERO, false));
            return this;
        }

        public Script replyAfter(Trigger when, Duration delay, byte[] response) {
            steps.add(new Step(when, response, delay, false));
            return this;
        }

        public Script replyAndClose(Trigger when, byte[] response) {
            steps.add(new Step(when, response, Duration.ZERO, true));
            return this;
        }

        public Script closeWhen(Trigger when) {
            steps.add(new Step(when, null, Duration.ZERO, true));
            return this;
        }

        /** Réponse à un {@code OPTIONS} : une seule étape après les en-têtes. */
        public static Script options(byte[] response) {
            return script().reply(Trigger.headers(), response);
        }
    }

    /** Condition sur les octets reçus d'une connexion. */
    @FunctionalInterface
    public interface Trigger extends Predicate<byte[]> {

        /** Dès la connexion. */
        static Trigger immediately() {
            return b -> true;
        }

        /** Les en-têtes ICAP de la requête sont reçus (première ligne vide). */
        static Trigger headers() {
            return b -> indexOf(b, CRLFCRLF, 0) >= 0;
        }

        /**
         * Le {@code n}-ième chunk final est reçu ({@code 0\r\n\r\n} ou {@code 0; ieof\r\n\r\n}) :
         * 1 = fin du preview ou du corps sans preview, 2 = fin du corps après un {@code 100 Continue}.
         */
        static Trigger lastChunk(int n) {
            return b -> count(b, LAST_CHUNK) + count(b, LAST_CHUNK_IEOF) >= n;
        }

        /** Au moins {@code n} octets reçus. */
        static Trigger bytes(int n) {
            return b -> b.length >= n;
        }
    }

    private static final byte[] CRLFCRLF = "\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LAST_CHUNK = "\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LAST_CHUNK_IEOF = "\r\n0; ieof\r\n\r\n".getBytes(StandardCharsets.US_ASCII);

    private static int indexOf(byte[] data, byte[] pattern, int from) {
        for (int i = from; i <= data.length - pattern.length; i++) {
            if (matchesAt(data, pattern, i)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matchesAt(byte[] data, byte[] pattern, int at) {
        for (int j = 0; j < pattern.length; j++) {
            if (data[at + j] != pattern[j]) {
                return false;
            }
        }
        return true;
    }

    private static int count(byte[] data, byte[] pattern) {
        int n = 0;
        int i = indexOf(data, pattern, 0);
        while (i >= 0) {
            n++;
            i = indexOf(data, pattern, i + pattern.length);
        }
        return n;
    }

    // --- Réponses enregistrées.

    /**
     * Réponses d'un échange enregistré ({@code src/test/resources/fixtures/icap/<name>.response.bin}),
     * découpées une par une : {@code [0]} est la réponse à l'{@code OPTIONS} que
     * c-icap-client envoie d'abord, puis viennent celles du {@code RESPMOD}.
     */
    public static List<byte[]> recorded(String name) {
        return split(IcapFixtures.bytes(name + ".response.bin"));
    }

    private static final byte[] RESPONSE_START = "ICAP/1.0 ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NEXT_RESPONSE = "\r\n\r\nICAP/1.0 ".getBytes(StandardCharsets.US_ASCII);

    /**
     * Découpe un flux de réponses enregistrées sans le lecteur de l'application,
     * pour que le faux serveur ne dépende pas du code qu'il sert à tester : une
     * réponse commence par {@code ICAP/1.0}, au début du fichier ou juste après la
     * ligne vide qui termine la précédente (fin de ses en-têtes, ou chunk final de
     * son corps). Aucun corps enregistré ne contient cette suite d'octets.
     */
    private static List<byte[]> split(byte[] bytes) {
        if (!(bytes.length >= RESPONSE_START.length && matchesAt(bytes, RESPONSE_START, 0))) {
            throw new IllegalStateException("fixture does not start with an ICAP response");
        }
        if (bytes.length < CRLFCRLF.length || !matchesAt(bytes, CRLFCRLF, bytes.length - CRLFCRLF.length)) {
            throw new IllegalStateException("fixture ends in the middle of a response");
        }
        var out = new ArrayList<byte[]>();
        int start = 0;
        int next = indexOf(bytes, NEXT_RESPONSE, 0);
        while (next >= 0) {
            int end = next + CRLFCRLF.length;
            out.add(java.util.Arrays.copyOfRange(bytes, start, end));
            start = end;
            next = indexOf(bytes, NEXT_RESPONSE, start);
        }
        out.add(java.util.Arrays.copyOfRange(bytes, start, bytes.length));
        return out;
    }
}
