package io.github.judacio500.yahplatform.server.protocol;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/* Byte framing only. No protocol knowledge and no unbounded readLine(). */
public final class Ndjson
{
    public static final int MAX_BYTES = 1_048_576;

    private Ndjson() {}

    public static String read(InputStream in) throws IOException
    {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(4096);
        for(;;)
        {
            int b = in.read();
            if(b == -1)
            {
                if(buffer.size() == 0)
                {
                    return null;
                }
                throw new EOFException("Incomplete NDJSON frame");
            }
            if(b == '\n')
            {
                break;
            }
            if(b == 0 || buffer.size() >= MAX_BYTES + 1 ||
               (buffer.size() == MAX_BYTES && b != '\r'))
            {
                throw new IOException("Invalid or oversized NDJSON frame");
            }
            buffer.write(b);
        }
        byte[] bytes = buffer.toByteArray();
        int n = bytes.length;
        if(n > 0 && bytes[n - 1] == '\r')
        {
            n--;
        }
        if(n == 0 || n > MAX_BYTES || (n >= 3 && (bytes[0] & 255) == 239 &&
           (bytes[1] & 255) == 187 && (bytes[2] & 255) == 191))
        {
            throw new IOException("Empty, oversized or BOM-prefixed frame");
        }
        return StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, n)).toString();
    }

    public static void write(OutputStream out, byte[] bytes) throws IOException
    {
        if(bytes.length == 0 || bytes.length > MAX_BYTES)
        {
            throw new IOException("Invalid frame length");
        }
        for(byte b : bytes)
        {
            if(b == 0 || b == '\r' || b == '\n')
            {
                throw new IOException("Invalid frame byte");
            }
        }
        out.write(bytes);
        out.write('\n');
        out.flush();
    }
}
