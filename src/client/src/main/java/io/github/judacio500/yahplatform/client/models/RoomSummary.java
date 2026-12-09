package io.github.judacio500.yahplatform.client.models;

import java.util.UUID;

public class RoomSummary
{
    // atributos de la sala de juego
    private final UUID room_id;
    private final UUID game_id;
    private final String game_version;
    private final int players;
    private final int max_players;
    private final String status;

    // constructor que inicializa los datos de la sala
    public RoomSummary(UUID room_id, UUID game_id,
                       String game_version, int players,
                       int max_players, String status)
    {
        this.room_id = room_id;
        this.game_id = game_id;
        this.game_version = game_version;
        this.players = players;
        this.max_players = max_players;
        this.status = status;
    }

    // obtiene el identificador de la sala
    public UUID getRoomId()
    {
        return room_id;
    }

    // obtiene el identificador del videojuego
    public UUID getGameId()
    {
        return game_id;
    }

    // obtiene la version del videojuego
    public String getGameVersion()
    {
        return game_version;
    }

    // obtiene la cantidad actual de jugadores
    public int getPlayers()
    {
        return players;
    }

    // obtiene la cantidad maxima de jugadores
    public int getMaxPlayers()
    {
        return max_players;
    }

    // obtiene el estado de la sala
    public String getStatus()
    {
        return status;
    }
}
