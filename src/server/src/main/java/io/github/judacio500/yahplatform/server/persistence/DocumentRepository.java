package io.github.judacio500.yahplatform.server.persistence;

import io.github.judacio500.yahplatform.sdk.Snapshot;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;

/* MongoDB optional sampled snapshots and idempotent events. Call from bounded persistence workers, not SDK callbacks. */
public interface DocumentRepository
{
    void saveSnapshot(Snapshot snapshot);
    void saveEvent(UUID roomId, ObjectNode event);
}
