package io.github.judacio500.yahplatform.server.room;

import io.github.judacio500.yahplatform.server.session.UdpChannel;
import io.github.judacio500.yahplatform.sdk.Snapshot;

/* Successful admission, initial public snapshot and channel; dispatcher sends response before enabling publication. */
public record JoinResult(Room room, Snapshot snapshot, UdpChannel channel) {}
