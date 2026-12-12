package io.github.judacio500.yahplatform.server.config;

import java.nio.file.Path;

/* Server JKS location. Password is supplied by environment and not included in source control. */
public record TlsConfig(Path keyStore, char[] password)
{
    public TlsConfig { password = password.clone(); }
    @Override public char[] password() { return password.clone(); }
    public static TlsConfig fromEnvironment()
    {
        String password = System.getenv("YAH_TLS_PASSWORD");
        if(password == null || password.isEmpty())
        {
            throw new IllegalStateException("Set YAH_TLS_PASSWORD");
        }
        return new TlsConfig(Path.of(System.getenv().getOrDefault("YAH_TLS_KEYSTORE", "config/tls/server.jks")), password.toCharArray());
    }
}
