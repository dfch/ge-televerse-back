// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Encodage des requêtes ICAP {@code OPTIONS} et {@code RESPMOD} (RFC 3507).
 *
 * <p>Le message encapsulé est synthétique : une requête HTTP {@code GET} d'un
 * chemin fixe et une réponse {@code 200} qui porte le fichier. Aucune donnée de
 * l'usager n'y entre, pas même le nom du fichier (REQ-010) : les valeurs fixes
 * ne peuvent ni injecter d'en-tête ni fuiter vers le serveur ICAP.</p>
 *
 * <p>Le fichier part en chunks qui sont des tranches du tableau d'origine
 * ({@link Unpooled#wrappedBuffer}), sans copie des 50 Mo d'un gros upload.</p>
 */
public final class IcapRequestEncoder {

    /** Taille des chunks du corps envoyé. */
    public static final int CHUNK_SIZE = 64 * 1024;

    private static final String USER_AGENT = "ge-televerse";
    private static final byte[] REQ_HDR = (
            "GET /ge-televerse/upload HTTP/1.1\r\n"
                    + "Host: ge-televerse\r\n"
                    + "\r\n").getBytes(StandardCharsets.US_ASCII);

    private final String uri;
    private final String hostHeader;

    /**
     * @param host    hôte ICAP (pour l'URI et l'en-tête {@code Host})
     * @param port    port ICAP
     * @param service chemin du service, déjà validé par {@code IcapProperties}
     */
    public IcapRequestEncoder(String host, int port, String service) {
        this.uri = "icap://%s:%d/%s".formatted(host, port, service);
        this.hostHeader = port == 1344 ? host : host + ":" + port;
    }

    /** Requête {@code OPTIONS} complète. */
    public ByteBuf options() {
        return ascii("OPTIONS " + uri + " ICAP/1.0\r\n"
                + "Host: " + hostHeader + "\r\n"
                + "User-Agent: " + USER_AGENT + "\r\n"
                + "Encapsulated: null-body=0\r\n"
                + "\r\n");
    }

    /**
     * En-têtes ICAP d'un {@code RESPMOD} suivis des en-têtes HTTP encapsulés,
     * jusqu'au début du corps chunké.
     *
     * @param preview       taille du preview envoyé (au plus celle annoncée par le serveur, et au
     *                      plus celle du fichier), ou {@code null} sans preview
     * @param contentLength taille du fichier
     */
    public ByteBuf respmodHead(Integer preview, long contentLength) {
        byte[] resHdr = ("HTTP/1.1 200 OK\r\n"
                + "Content-Type: application/octet-stream\r\n"
                + "Content-Length: " + contentLength + "\r\n"
                + "\r\n").getBytes(StandardCharsets.US_ASCII);
        var icap = new StringBuilder()
                .append("RESPMOD ").append(uri).append(" ICAP/1.0\r\n")
                .append("Host: ").append(hostHeader).append("\r\n")
                .append("User-Agent: ").append(USER_AGENT).append("\r\n")
                .append("Allow: 204\r\n");
        if (preview != null) {
            icap.append("Preview: ").append(preview).append("\r\n");
        }
        icap.append("Encapsulated: req-hdr=0, res-hdr=").append(REQ_HDR.length)
                .append(", res-body=").append(REQ_HDR.length + resHdr.length).append("\r\n")
                .append("\r\n");
        return Unpooled.wrappedBuffer(icap.toString().getBytes(StandardCharsets.US_ASCII), REQ_HDR, resHdr);
    }

    /**
     * Chunks de {@code bytes[from, to)}, chacun au plus {@link #CHUNK_SIZE} octets,
     * sans le chunk final. Liste vide si {@code from == to}.
     */
    public static List<ByteBuf> chunks(byte[] bytes, int from, int to) {
        var out = new ArrayList<ByteBuf>();
        for (int start = from; start < to; start += CHUNK_SIZE) {
            int len = Math.min(CHUNK_SIZE, to - start);
            out.add(Unpooled.wrappedBuffer(
                    ascii(Integer.toHexString(len) + "\r\n"),
                    Unpooled.wrappedBuffer(bytes, start, len),
                    ascii("\r\n")));
        }
        return out;
    }

    /** Chunk final : le corps continue après un {@code 100 Continue}, ou se termine. */
    public static ByteBuf lastChunk() {
        return ascii("0\r\n\r\n");
    }

    /** Chunk final d'un preview qui contient déjà tout le fichier. */
    public static ByteBuf lastChunkIeof() {
        return ascii("0; ieof\r\n\r\n");
    }

    private static ByteBuf ascii(String s) {
        return Unpooled.wrappedBuffer(s.getBytes(StandardCharsets.US_ASCII));
    }
}
