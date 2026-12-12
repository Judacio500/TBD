package io.github.judacio500.yahplatform.server.catalog;

import java.nio.file.Path;
import java.util.*;
import com.fasterxml.jackson.databind.node.ObjectNode;

/* Trusted local game configuration; only public manifest and summary leave the server. Paths never come from requests. */
public record GameDefinition(UUID gameId, String version, String name, String description,
                             UUID worldId, int maxPlayers, int tickRate, int snapshotRate,
                             List<String> command, Path directory, ObjectNode manifest)
{
    public GameDefinition
    {
        command = List.copyOf(command);
        manifest = manifest.deepCopy();
    }
    @Override public ObjectNode manifest() { return manifest.deepCopy(); }
}
