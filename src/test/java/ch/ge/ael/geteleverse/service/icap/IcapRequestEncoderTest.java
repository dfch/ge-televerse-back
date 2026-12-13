// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.service.icap;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Encodage des requêtes ICAP (REQ-002, REQ-003, REQ-010).
 */
class IcapRequestEncoderTest {

    private final IcapRequestEncoder encoder = new IcapRequestEncoder("icap.test", 1344, "avscan");

    private static String text(ByteBuf buf) {
        return buf.toString(StandardCharsets.ISO_8859_1);
    }

    @Test
    void options() {
        assertThat(text(encoder.options())).isEqualTo("OPTIONS icap://icap.test:1344/avscan ICAP/1.0\r\n"
                + "Host: icap.test\r\n"
                + "User-Agent: ge-televerse\r\n"
                + "Encapsulated: null-body=0\r\n"
                + "\r\n");
    }

    @Test
    void respmodHead_withPreview_hasExactEncapsulatedOffsets() {
        var head = text(encoder.respmodHead(1024, 5000));
        int blank = head.indexOf("\r\n\r\n") + 4;
        var icap = head.substring(0, blank);
        var encapsulated = head.substring(blank);

        assertThat(icap).startsWith("RESPMOD icap://icap.test:1344/avscan ICAP/1.0\r\n")
                .contains("Host: icap.test\r\n", "Allow: 204\r\n", "Preview: 1024\r\n");
        int resHdr = encapsulated.indexOf("HTTP/1.1 200 OK");
        assertThat(encapsulated).startsWith("GET /ge-televerse/upload HTTP/1.1\r\n");
        assertThat(icap).contains("Encapsulated: req-hdr=0, res-hdr=" + resHdr + ", res-body=" + encapsulated.length() + "\r\n");
        assertThat(encapsulated.substring(resHdr)).isEqualTo("HTTP/1.1 200 OK\r\n"
                + "Content-Type: application/octet-stream\r\n"
                + "Content-Length: 5000\r\n"
                + "\r\n");
    }

    @Test
    void respmodHead_withoutPreview_stillAllows204() {
        var head = text(encoder.respmodHead(null, 10));
        assertThat(head).contains("Allow: 204\r\n").doesNotContain("Preview:");
    }

    @Test
    void hostHeader_carriesANonDefaultPort() {
        var head = text(new IcapRequestEncoder("icap.test", 11344, "avscan").options());
        assertThat(head).startsWith("OPTIONS icap://icap.test:11344/avscan ICAP/1.0\r\n").contains("Host: icap.test:11344\r\n");
    }

    @Test
    void ipv6Host_keepsItsBrackets_inTheUriAndTheHostHeader() {
        // Constat R2-6 : IcapProperties n'accepte une adresse IPv6 qu'entre crochets.
        assertThat(text(new IcapRequestEncoder("[::1]", 11344, "avscan").options()))
                .startsWith("OPTIONS icap://[::1]:11344/avscan ICAP/1.0\r\n").contains("Host: [::1]:11344\r\n");
        assertThat(text(new IcapRequestEncoder("[::1]", 1344, "avscan").options()))
                .startsWith("OPTIONS icap://[::1]:1344/avscan ICAP/1.0\r\n").contains("Host: [::1]\r\n");
    }

    @Test
    void chunks_coverTheRangeExactly_withoutCopying() {
        var bytes = new byte[IcapRequestEncoder.CHUNK_SIZE * 2 + 10];
        bytes[0] = 'a';
        bytes[bytes.length - 1] = 'z';

        List<ByteBuf> chunks = IcapRequestEncoder.chunks(bytes, 0, bytes.length);

        assertThat(chunks).hasSize(3);
        assertThat(text(chunks.get(0))).startsWith("10000\r\na").endsWith("\r\n");
        assertThat(text(chunks.get(2))).startsWith("a\r\n").endsWith("z\r\n");
        int total = chunks.stream().mapToInt(ByteBuf::readableBytes).sum();
        assertThat(total).isEqualTo(bytes.length + 2 * "10000\r\n\r\n".length() + "a\r\n\r\n".length());
        // Tranche du tableau d'origine : une modification du tableau se voit dans le chunk.
        bytes[1] = 'b';
        assertThat(ByteBufUtil.getBytes(chunks.get(0), 7, 2)).containsExactly('a', 'b');
    }

    @Test
    void chunks_ofAnEmptyRange_isEmpty() {
        assertThat(IcapRequestEncoder.chunks(new byte[5], 3, 3)).isEmpty();
    }

    @Test
    void lastChunks() {
        assertThat(text(IcapRequestEncoder.lastChunk())).isEqualTo("0\r\n\r\n");
        assertThat(text(IcapRequestEncoder.lastChunkIeof())).isEqualTo("0; ieof\r\n\r\n");
    }
}
