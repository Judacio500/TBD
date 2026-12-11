package io.github.judacio500.yahplatform.server.security;

import java.security.*;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/* HMAC-SHA256 over exact JSON bytes. Keys are per channel, never logged or persisted. */
public final class HmacUtils
{
    private static final SecureRandom random = new SecureRandom();
    private HmacUtils() {}

    public static byte[] newKey()
    {
        byte[] key = new byte[32];
        random.nextBytes(key);
        return key;
    }

    public static String hex(byte[] key)
    {
        return HexFormat.of().formatHex(key);
    }

    public static byte[] sign(byte[] key, byte[] body)
    {
        if(key.length != 32)
        {
            throw new IllegalArgumentException("Expected 32-byte key");
        }
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(body);
        }
        catch(GeneralSecurityException e)
        {
            throw new IllegalStateException(e);
        }
    }

    public static boolean verify(byte[] key, byte[] body, byte[] tag)
    {
        return tag.length == 32 && MessageDigest.isEqual(sign(key, body), tag);
    }
}
