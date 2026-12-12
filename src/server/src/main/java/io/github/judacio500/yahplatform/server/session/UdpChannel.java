package io.github.judacio500.yahplatform.server.session;

import java.util.UUID;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicLong;

/* One channel per admitted membership. Synchronize validation, source binding and sequence advance on this object. Do not hold it across IO. */
public final class UdpChannel
{
    public final UUID channelId;
    public final UUID roomId;
    public final Session session;
    private final byte[] key;
    public volatile InetSocketAddress endpoint;
    public volatile boolean active = true;
    public long lastReceived = -1;
    public final AtomicLong nextSent = new AtomicLong();

    public UdpChannel(UUID channelId, UUID roomId, Session session, byte[] key)
    {
        this.channelId = channelId;
        this.roomId = roomId;
        this.session = session;
        this.key = key.clone();
    }

    public byte[] key() { return key.clone(); }
}
