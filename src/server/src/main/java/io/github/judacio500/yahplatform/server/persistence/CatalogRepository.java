package io.github.judacio500.yahplatform.server.persistence;

import io.github.judacio500.yahplatform.server.catalog.GameDefinition;
import java.util.*;

/* SQL published versions and trusted local executable mapping. */
public interface CatalogRepository
{
    List<GameDefinition> published();
    Optional<GameDefinition> findPublished(UUID gameId, String version);
}
