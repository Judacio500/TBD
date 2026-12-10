package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.session.Session;
import java.net.Socket;
import java.util.UUID;

/* One socket, writer and authenticated session. Track activity using nanoTime; reader owns request ordering. Do not store passwords. */
public final class ConnectionContext
{
    public final UUID connectionId = UUID.randomUUID();
    public final Socket socket;
    public final ConnectionWriter writer;
    public final boolean secure;
    public volatile Session session;
    public volatile long lastValidTraffic = System.nanoTime();
    public volatile boolean closing;

    public ConnectionContext(Socket socket, ConnectionWriter writer, boolean secure)
    {
        this.socket = socket;
        this.writer = writer;
        this.secure = secure;
    }
}
