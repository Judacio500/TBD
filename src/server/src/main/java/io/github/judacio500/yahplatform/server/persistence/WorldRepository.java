package io.github.judacio500.yahplatform.server.persistence;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;

/* MongoDB immutable published initial scenes; conventional JSON, not typed snapshots. */
public interface WorldRepository
{
    Optional<ObjectNode> findScene(UUID worldId);
}
