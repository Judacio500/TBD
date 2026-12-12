package io.github.judacio500.yahplatform.server.config;

import java.util.UUID;

/* C03/C04/C05 defaults and local resource limits. Run from repository root; override interface and limits as necessary. */
public record ServerConfig(UUID serverId, int tcpPort, int tlsPort, int udpPort,
                           String multicastGroup, int multicastPort, String multicastInterface,
                           int maxConnections, int maxRooms)
{
    public static ServerConfig defaults()
    {
        return new ServerConfig(UUID.randomUUID(), 5001, 5000, 5002, "239.192.0.10", 5003,
            System.getenv().getOrDefault("YAH_MULTICAST_INTERFACE", ""), 64, 8);
    }
}
