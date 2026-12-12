package io.github.judacio500.yahplatform.server.security;

import io.github.judacio500.yahplatform.server.config.TlsConfig;
import java.nio.file.Files;
import java.security.KeyStore;
import java.io.InputStream;
import javax.net.ssl.*;

/* Build server TLS 1.3 context from JKS. Listener must restrict enabled protocols and enforce handshake timeout. */
public final class TlsContextFactory
{
    private TlsContextFactory() {}
    public static SSLContext create(TlsConfig config) throws Exception
    {
        KeyStore store = KeyStore.getInstance("JKS");
        try(InputStream in = Files.newInputStream(config.keyStore()))
        {
            store.load(in, config.password());
        }
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(store, config.password());
        SSLContext context = SSLContext.getInstance("TLSv1.3");
        context.init(factory.getKeyManagers(), null, null);
        return context;
    }
}
