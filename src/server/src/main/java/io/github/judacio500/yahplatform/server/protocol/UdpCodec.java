package io.github.judacio500.yahplatform.server.protocol;

import io.github.judacio500.yahplatform.server.security.HmacUtils;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.Arrays;

/* Bounded C04 datagrams. Decoding is not authentication; look up the untrusted channel ID, verify original body, then authorize origin/sequence. */
public final class UdpCodec
{
    public static final int MAX_DATAGRAM = 1200;
    public static final int TAG_BYTES = 32;
    public static final byte[] DIAG_PING = "DIAG_PING_V1".getBytes(StandardCharsets.US_ASCII);
    public static final byte[] DIAG_PONG = "DIAG_PONG_V1".getBytes(StandardCharsets.US_ASCII);
    private UdpCodec() {}

    public record Datagram(ProtocolMessage message, byte[] body, byte[] tag)
    {
        public Datagram
        {
            body = body.clone();
            tag = tag.clone();
        }
        @Override public byte[] body() { return body.clone(); }
        @Override public byte[] tag() { return tag.clone(); }
        public boolean authentic(byte[] key) { return HmacUtils.verify(key, body, tag); }
    }

    public static Datagram decode(byte[] bytes, int offset, int length)
    {
        if(length <= TAG_BYTES || length > MAX_DATAGRAM || offset < 0 || offset > bytes.length - length)
        {
            throw new IllegalArgumentException("Invalid datagram length");
        }
        byte[] tag = Arrays.copyOfRange(bytes, offset, offset + TAG_BYTES);
        byte[] body = Arrays.copyOfRange(bytes, offset + TAG_BYTES, offset + length);
        for(byte b : body)
        {
            if(b == 0 || b == '\n' || b == '\r')
            {
                throw new IllegalArgumentException("Invalid datagram body");
            }
        }
        try
        {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString();
            return new Datagram(ProtocolCodec.decodeDatagram(text), body, tag);
        }
        catch(CharacterCodingException e)
        {
            throw new IllegalArgumentException("Invalid UTF-8", e);
        }
    }

    public static byte[] encode(ObjectNode envelope, byte[] key)
    {
        if(envelope.has("id"))
        {
            throw new IllegalArgumentException("UDP must not carry an ID");
        }
        byte[] body = JsonUtils.encode(envelope);
        if(body.length > MAX_DATAGRAM - TAG_BYTES)
        {
            throw new IllegalArgumentException("Datagram exceeds 1200 bytes");
        }
        byte[] result = new byte[TAG_BYTES + body.length];
        System.arraycopy(HmacUtils.sign(key, body), 0, result, 0, TAG_BYTES);
        System.arraycopy(body, 0, result, TAG_BYTES, body.length);
        return result;
    }
}
