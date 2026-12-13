// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import io.netty.buffer.ByteBuf;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Lecteur incrémental des réponses ICAP d'une connexion, octet par octet au
 * fil des {@link ByteBuf} reçus.
 *
 * <p>Écrit à la main : le décodeur HTTP de Netty refuse {@code ICAP/1.0} (version
 * vérifiée en mode strict) et découpe le corps d'après {@code Transfer-Encoding}
 * ou {@code Content-Length}, alors qu'une réponse ICAP le découpe d'après les
 * offsets de l'en-tête {@code Encapsulated}.</p>
 *
 * <p>Bornes (REQ-012) : en-têtes ICAP et en-têtes HTTP encapsulés ensemble au plus
 * {@link #MAX_HEADER_BYTES} ; le corps chunké est lu et jeté au fil de l'eau,
 * jamais gardé en mémoire. Une connexion fermée au milieu du corps donne une
 * réponse avec {@code bodyComplete=false}, que le verdict traite comme une panne :
 * c'est la forme d'un c-icap qui interrompt un envoi partiel après avoir trouvé
 * un virus.</p>
 *
 * <p>Plusieurs réponses peuvent se suivre sur la même connexion ({@code 100 Continue}
 * puis la réponse finale, ou {@code OPTIONS} puis {@code RESPMOD}). Le client de
 * l'application n'envoie qu'une requête par connexion : il lit avec
 * {@link #forOneRequest(Predicate)}, qui s'arrête à la première réponse finale.
 * Pas thread-safe : une instance par connexion, alimentée dans l'ordre de réception.</p>
 */
public final class IcapResponseParser {

    /** Taille maximale des en-têtes ICAP et HTTP encapsulés d'une réponse. */
    public static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final int MAX_CHUNK_LINE = 1024;

    private enum State { HEAD, ENCAPSULATED_HEADERS, CHUNK_SIZE, CHUNK_DATA, CHUNK_CRLF, TRAILER, DONE }

    private final boolean oneRequest;
    private final Predicate<IcapHeaders> decidedByHeaders;
    private State state = State.HEAD;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();
    private final ByteArrayOutputStream head = new ByteArrayOutputStream();
    private int headBytes;
    /** Nombre d'octets de « \r\n\r\n » reçus à la suite, de 0 à 4. */
    private int headEnd;

    // Réponse en cours de lecture.
    private int status;
    private IcapHeaders headers;
    private List<Encapsulated> encapsulated;
    private int encapsulatedToRead;
    private final ByteArrayOutputStream encapsulatedHeaders = new ByteArrayOutputStream();
    private Integer httpStatus;
    private long chunkRemaining;

    private record Encapsulated(String name, int offset) {
    }

    /** Lit toutes les réponses de la connexion, jusqu'à sa fermeture. */
    public IcapResponseParser() {
        this(false, headers -> false);
    }

    private IcapResponseParser(boolean oneRequest, Predicate<IcapHeaders> decidedByHeaders) {
        this.oneRequest = oneRequest;
        this.decidedByHeaders = decidedByHeaders;
    }

    /**
     * Lecteur d'une connexion qui porte une seule requête : il s'arrête à la
     * première réponse finale (pas un {@code 100 Continue}), et les octets qui la
     * suivent sont ignorés au lieu d'être lus comme une autre réponse.
     *
     * <p>Si {@code decidedByHeaders} accepte les en-têtes ICAP d'une réponse finale,
     * la réponse est rendue dès ces en-têtes lus, sans statut HTTP encapsulé et avec
     * {@code bodyComplete=false} : ce qui la suit (en-têtes encapsulés, corps,
     * fermeture) ne peut plus la changer en panne. Sert aux en-têtes d'infection du
     * profil, qui suffisent au verdict (REQ-005, constat R2-2 de la seconde revue).</p>
     */
    public static IcapResponseParser forOneRequest(Predicate<IcapHeaders> decidedByHeaders) {
        return new IcapResponseParser(true, decidedByHeaders);
    }

    /**
     * Lit tous les octets lisibles de {@code buf} (sans le libérer) et passe à
     * {@code out} chaque réponse terminée.
     */
    public void feed(ByteBuf buf, Consumer<IcapResponse> out) {
        while (buf.isReadable()) {
            switch (state) {
                case HEAD -> readHead(buf, out);
                case ENCAPSULATED_HEADERS -> readEncapsulatedHeaders(buf, out);
                case CHUNK_SIZE -> readChunkSize(buf);
                case CHUNK_DATA -> skipChunkData(buf);
                case CHUNK_CRLF -> readChunkCrlf(buf);
                case TRAILER -> readTrailer(buf, out);
                case DONE -> buf.skipBytes(buf.readableBytes());
            }
        }
    }

    /**
     * Fin de la connexion. Une réponse dont le corps était en cours de lecture
     * est passée à {@code out} avec {@code bodyComplete=false}.
     *
     * @throws IcapProtocolException si la connexion s'est fermée au milieu des en-têtes
     */
    public void end(Consumer<IcapResponse> out) {
        switch (state) {
            case HEAD -> {
                if (headBytes > 0 || line.size() > 0) {
                    throw new IcapProtocolException("connection closed in the middle of the ICAP headers");
                }
            }
            case ENCAPSULATED_HEADERS ->
                    throw new IcapProtocolException("connection closed in the middle of the encapsulated headers");
            case DONE -> {
                // Réponse finale déjà rendue : la fermeture n'y change rien.
            }
            default -> {
                out.accept(new IcapResponse(status, headers, httpStatus, false));
                reset();
            }
        }
    }

    // --- En-têtes ICAP : ligne de statut et en-têtes jusqu'à la ligne vide.

    private void readHead(ByteBuf buf, Consumer<IcapResponse> out) {
        while (buf.isReadable()) {
            byte b = buf.readByte();
            if (++headBytes > MAX_HEADER_BYTES) {
                throw new IcapProtocolException("ICAP headers larger than " + MAX_HEADER_BYTES + " bytes");
            }
            head.write(b);
            // Fin des en-têtes « \r\n\r\n » suivie octet par octet : le tampon n'est
            // copié qu'une fois, à la fin, et non à chaque fin de ligne.
            headEnd = b == (headEnd % 2 == 0 ? '\r' : '\n') ? headEnd + 1 : (b == '\r' ? 1 : 0);
            if (headEnd == 4) {
                var text = head.toString(StandardCharsets.ISO_8859_1);
                onHead(text.substring(0, text.length() - 4), out);
                return;
            }
        }
    }

    private void onHead(String text, Consumer<IcapResponse> out) {
        var lines = text.split("\r\n", -1);
        status = parseStatusLine(lines[0]);
        headers = parseHeaders(lines, 1);
        head.reset();
        headEnd = 0;

        if (status != 100 && decidedByHeaders.test(headers)) {
            done(new IcapResponse(status, headers, null, false), out);
            return;
        }
        if (status == 100 || status == 204) {
            // Ni l'un ni l'autre n'a de corps, quel que soit l'en-tête Encapsulated.
            complete(out);
            return;
        }
        encapsulated = parseEncapsulated(headers.first("Encapsulated"));
        var body = encapsulated.isEmpty() ? null : encapsulated.getLast();
        if (body == null) {
            complete(out);
            return;
        }
        encapsulatedToRead = body.offset();
        if (headBytes + encapsulatedToRead > MAX_HEADER_BYTES) {
            throw new IcapProtocolException("encapsulated headers larger than " + MAX_HEADER_BYTES + " bytes");
        }
        if (encapsulatedToRead > 0) {
            state = State.ENCAPSULATED_HEADERS;
        } else {
            afterEncapsulatedHeaders(out);
        }
    }

    private static int parseStatusLine(String statusLine) {
        var parts = statusLine.split(" ", 3);
        if (parts.length < 2 || !parts[0].startsWith("ICAP/") || !parts[1].matches("\\d{3}")) {
            throw new IcapProtocolException("malformed ICAP status line: " + statusLine);
        }
        return Integer.parseInt(parts[1]);
    }

    private static IcapHeaders parseHeaders(String[] lines, int from) {
        var result = new IcapHeaders();
        String name = null;
        List<String> values = null;
        for (int i = from; i < lines.length; i++) {
            var l = lines[i];
            if (!l.isEmpty() && (l.charAt(0) == ' ' || l.charAt(0) == '\t')) {
                if (values == null) {
                    throw new IcapProtocolException("ICAP header continuation without a header");
                }
                values.add(l.strip());
                continue;
            }
            if (name != null) {
                result.add(name, values);
            }
            int colon = l.indexOf(':');
            if (colon <= 0) {
                throw new IcapProtocolException("malformed ICAP header line: " + l);
            }
            name = l.substring(0, colon).strip();
            values = new ArrayList<>();
            values.add(l.substring(colon + 1).strip());
        }
        if (name != null) {
            result.add(name, values);
        }
        return result;
    }

    private static List<Encapsulated> parseEncapsulated(String value) {
        var result = new ArrayList<Encapsulated>();
        if (value == null || value.isBlank()) {
            return result;
        }
        int previous = -1;
        for (var entry : value.split(",")) {
            var kv = entry.strip().split("=", 2);
            if (kv.length != 2 || !kv[1].strip().matches("\\d{1,9}")) {
                throw new IcapProtocolException("malformed Encapsulated header: " + value);
            }
            int offset = Integer.parseInt(kv[1].strip());
            if (offset < previous) {
                throw new IcapProtocolException("Encapsulated offsets not in order: " + value);
            }
            previous = offset;
            result.add(new Encapsulated(kv[0].strip().toLowerCase(java.util.Locale.ROOT), offset));
        }
        if (!result.getLast().name().endsWith("-body")) {
            throw new IcapProtocolException("Encapsulated header without a body entry: " + value);
        }
        return result;
    }

    // --- En-têtes HTTP encapsulés : exactement l'offset du corps.

    private void readEncapsulatedHeaders(ByteBuf buf, Consumer<IcapResponse> out) {
        int n = Math.min(encapsulatedToRead, buf.readableBytes());
        byte[] bytes = new byte[n];
        buf.readBytes(bytes);
        encapsulatedHeaders.write(bytes, 0, n);
        encapsulatedToRead -= n;
        if (encapsulatedToRead == 0) {
            afterEncapsulatedHeaders(out);
        }
    }

    private void afterEncapsulatedHeaders(Consumer<IcapResponse> out) {
        byte[] section = encapsulatedHeaders.toByteArray();
        encapsulatedHeaders.reset();
        httpStatus = null;
        for (int i = 0; i < encapsulated.size() - 1; i++) {
            var e = encapsulated.get(i);
            if (e.name().equals("res-hdr")) {
                int end = encapsulated.get(i + 1).offset();
                httpStatus = parseHttpStatus(new String(section, e.offset(), end - e.offset(),
                        StandardCharsets.ISO_8859_1));
            }
        }
        if (encapsulated.getLast().name().equals("null-body")) {
            complete(out);
        } else {
            state = State.CHUNK_SIZE;
        }
    }

    private static int parseHttpStatus(String section) {
        var first = section.split("\r\n", 2)[0];
        var parts = first.split(" ", 3);
        if (parts.length < 2 || !parts[0].startsWith("HTTP/") || !parts[1].matches("\\d{3}")) {
            throw new IcapProtocolException("malformed encapsulated HTTP status line: " + first);
        }
        return Integer.parseInt(parts[1]);
    }

    // --- Corps chunké : tailles lues, données jetées.

    private void readChunkSize(ByteBuf buf) {
        var l = readLine(buf);
        if (l == null) {
            return;
        }
        var size = l.split(";", 2)[0].strip();
        if (!size.matches("[0-9a-fA-F]{1,15}")) {
            throw new IcapProtocolException("malformed chunk size line: " + l);
        }
        chunkRemaining = Long.parseLong(size, 16);
        state = chunkRemaining == 0 ? State.TRAILER : State.CHUNK_DATA;
    }

    private void skipChunkData(ByteBuf buf) {
        int n = (int) Math.min(chunkRemaining, buf.readableBytes());
        buf.skipBytes(n);
        chunkRemaining -= n;
        if (chunkRemaining == 0) {
            state = State.CHUNK_CRLF;
        }
    }

    private void readChunkCrlf(ByteBuf buf) {
        var l = readLine(buf);
        if (l == null) {
            return;
        }
        if (!l.isEmpty()) {
            throw new IcapProtocolException("chunk data longer than its declared size");
        }
        state = State.CHUNK_SIZE;
    }

    private void readTrailer(ByteBuf buf, Consumer<IcapResponse> out) {
        var l = readLine(buf);
        if (l == null) {
            return;
        }
        if (l.isEmpty()) {
            complete(out);
        }
    }

    /** Une ligne terminée par CRLF, sans le CRLF ; {@code null} si elle n'est pas encore complète. */
    private String readLine(ByteBuf buf) {
        while (buf.isReadable()) {
            byte b = buf.readByte();
            if (b == '\n') {
                byte[] bytes = line.toByteArray();
                line.reset();
                int len = bytes.length > 0 && bytes[bytes.length - 1] == '\r' ? bytes.length - 1 : bytes.length;
                return new String(bytes, 0, len, StandardCharsets.ISO_8859_1);
            }
            if (line.size() >= MAX_CHUNK_LINE) {
                throw new IcapProtocolException("chunk line longer than " + MAX_CHUNK_LINE + " bytes");
            }
            line.write(b);
        }
        return null;
    }

    private void complete(Consumer<IcapResponse> out) {
        done(new IcapResponse(status, headers, httpStatus, true), out);
    }

    private void done(IcapResponse response, Consumer<IcapResponse> out) {
        reset();
        if (oneRequest && response.status() != 100) {
            state = State.DONE;
        }
        out.accept(response);
    }

    private void reset() {
        state = State.HEAD;
        head.reset();
        headBytes = 0;
        headEnd = 0;
        line.reset();
        encapsulated = null;
        encapsulatedHeaders.reset();
        httpStatus = null;
        chunkRemaining = 0;
    }
}
