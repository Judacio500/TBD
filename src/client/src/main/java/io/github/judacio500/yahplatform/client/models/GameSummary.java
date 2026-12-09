package io.github.judacio500.yahplatform.client.models;

import java.util.UUID;

public class GameSummary
{
    // atributos del videojuego
    private final UUID game_id;
    private final String name;
    private final String game_version;
    private final String description;
    private final int max_players;

    // constructor que inicializa los datos del videojuego
    public GameSummary(UUID game_id, String name,
                       String game_version, String description,
                       int max_players)
    {
        this.game_id = game_id;
        this.name = name;
        this.game_version = game_version;
        this.description = description;
        this.max_players = max_players;
    }

    // obtiene el identificador del videojuego
    public UUID getGameId()
    {
        return game_id;
    }

    // obtiene el nombre del videojuego
    public String getName()
    {
        return name;
    }

    // obtiene la version del videojuego
    public String getGameVersion()
    {
        return game_version;
    }

    // obtiene la descripcion del videojuego
    public String getDescription()
    {
        return description;
    }

    // obtiene la cantidad maxima de jugadores
    public int getMaxPlayers()
    {
        return max_players;
    }
}
