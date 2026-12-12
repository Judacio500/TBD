package io.github.judacio500.yahplatform.server.security;

import java.security.*;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/* PBKDF2-HMAC-SHA256 compatible with C07. Salt 16 bytes, hash 32 bytes, iterations 600000; verify stored iteration count. */
public final class PasswordHasher
{
    public static final int ITERATIONS = 600_000;
    private static final SecureRandom random = new SecureRandom();
    private PasswordHasher() {}

    public record Credential(byte[] salt, byte[] hash, int iterations)
    {
        public Credential
        {
            salt = salt.clone();
            hash = hash.clone();
        }
        @Override public byte[] salt() { return salt.clone(); }
        @Override public byte[] hash() { return hash.clone(); }
    }

    public static Credential hash(char[] password)
    {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return new Credential(salt, derive(password, salt, ITERATIONS), ITERATIONS);
    }

    public static boolean verify(char[] password, Credential credential)
    {
        return MessageDigest.isEqual(derive(password, credential.salt(), credential.iterations()), credential.hash());
    }

    public static String encode(Credential credential)
    {
        if(credential.iterations() != ITERATIONS || credential.salt().length != 16 || credential.hash().length != 32)
        {
            throw new IllegalArgumentException("Invalid C07 credential");
        }
        return "pbkdf2_sha256$" + ITERATIONS + "$" + HexFormat.of().formatHex(credential.salt()) + "$" + HexFormat.of().formatHex(credential.hash());
    }

    public static Credential decode(String stored)
    {
        if(stored == null || !stored.matches("pbkdf2_sha256\\$600000\\$[0-9a-f]{32}\\$[0-9a-f]{64}"))
        {
            throw new IllegalArgumentException("Invalid C07 credential format");
        }
        String[] parts = stored.split("\\$");
        return new Credential(HexFormat.of().parseHex(parts[2]), HexFormat.of().parseHex(parts[3]), ITERATIONS);
    }

    private static byte[] derive(char[] password, byte[] salt, int iterations)
    {
        if(iterations < 1 || iterations > 2_000_000 || salt.length != 16)
        {
            throw new IllegalArgumentException("Invalid stored credential");
        }
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
        try
        {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        }
        catch(GeneralSecurityException e)
        {
            throw new IllegalStateException(e);
        }
        finally
        {
            spec.clearPassword();
        }
    }
}
