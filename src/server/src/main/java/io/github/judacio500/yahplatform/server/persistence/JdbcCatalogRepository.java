package io.github.judacio500.yahplatform.server.persistence;


import java.sql.*;
import java.nio.file.*;
import java.util.*;
import io.github.judacio500.yahplatform.server.catalog.GameDefinition;
import io.github.judacio500.yahplatform.server.protocol.*;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class JdbcCatalogRepository implements CatalogRepository
{
    private static final String BASE = "SELECT g.game_id,g.name,g.description,v.game_version,v.world_id,v.manifest::text FROM games g JOIN game_versions v USING(game_id) WHERE g.active AND v.status='published'";
    private final JdbcStore store;
    private final Path packages;
    private final String executable = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win") ? "game_server.exe" : "game_server";

    JdbcCatalogRepository(JdbcStore store, Path packages)
    {
        this.store = store;
        this.packages = packages.toAbsolutePath().normalize();
    }

    @Override public List<GameDefinition> published()
    {
        return store.transaction(connection ->
        {
            List<GameDefinition> games = new ArrayList<>();
            try(PreparedStatement statement = connection.prepareStatement(BASE + " ORDER BY g.name,g.game_id"); ResultSet rows = statement.executeQuery())
            {
                while(rows.next()) games.add(readChecked(rows));
            }
            return games;
        });
    }

    @Override public Optional<GameDefinition> findPublished(UUID gameId, String version)
    {
        return store.transaction(connection ->
        {
            try(PreparedStatement statement = connection.prepareStatement(BASE + " AND g.game_id=? AND v.game_version=?"))
            {
                statement.setObject(1, gameId);
                statement.setString(2, version);
                try(ResultSet rows = statement.executeQuery())
                {
                    return rows.next() ? Optional.of(readChecked(rows)) : Optional.empty();
                }
            }
        });
    }

    private GameDefinition readChecked(ResultSet rows) throws SQLException
    {
        try { return read(rows); }
        catch(IllegalArgumentException e) { throw new ProtocolException("GAME_UNAVAILABLE",null,"Invalid published game metadata",false); }
    }

    private GameDefinition read(ResultSet rows) throws SQLException
    {
        UUID gameId = rows.getObject("game_id", UUID.class);
        UUID worldId = rows.getObject("world_id", UUID.class);
        String version = rows.getString("game_version");
        ObjectNode manifest = JsonUtils.parseObject(rows.getString("manifest"));
        if(!version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}") || !gameId.equals(JsonUtils.uuid(manifest,"game_id")) || !worldId.equals(JsonUtils.uuid(manifest,"world_id")) || !version.equals(JsonUtils.text(manifest,"game_version")))
        {
            throw new ProtocolException("GAME_UNAVAILABLE", null, "Invalid published game metadata", false);
        }
        int maxPlayers = (int)JsonUtils.integer(manifest,"max_players",1,Integer.MAX_VALUE);
        int tick = (int)JsonUtils.integer(manifest,"tick_rate",1,120);
        int rate = (int)JsonUtils.integer(manifest,"snapshot_rate",1,60);
        if(rate > tick) throw new ProtocolException("GAME_UNAVAILABLE", null, "Invalid game rates", false);
        Path directory = packages.resolve(gameId.toString()).resolve(version).normalize();
        Path binary = directory.resolve("server").resolve(executable);
        // The executable mapping is local, never loaded from client input or JSON manifest.
        if(!directory.startsWith(packages)) throw new ProtocolException("GAME_UNAVAILABLE", null, "Invalid package location", false);
        return new GameDefinition(gameId, version, rows.getString("name"), rows.getString("description"), worldId, maxPlayers, tick, rate, List.of(binary.toString()), directory, manifest);
    }
}
