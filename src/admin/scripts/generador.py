import random

from uuid import UUID
from datetime import datetime, timedelta, timezone
from bson.int64 import Int64


# fecha fija para generar datos reproducibles
FECHA_BASE = datetime(
    2026, 11, 1,
    tzinfo=timezone.utc
)


# genera identificadores UUID v4 reproducibles
def generar_uuid(aleatorio):

    return str(
        UUID(
            int=aleatorio.getrandbits(128),
            version=4
        )
    )


# valida las cantidades solicitadas
def validar_cantidades(usuarios, videojuegos, partidas, semilla):

    if type(usuarios) is not int or not 2 <= usuarios <= 500:

        raise ValueError(
            "La cantidad de usuarios debe estar entre 2 y 500."
        )

    if type(videojuegos) is not int or not 1 <= videojuegos <= 20:

        raise ValueError(
            "La cantidad de videojuegos debe estar entre 1 y 20."
        )

    if type(partidas) is not int or not 1 <= partidas <= 1000:

        raise ValueError(
            "La cantidad de partidas debe estar entre 1 y 1000."
        )

    if type(semilla) is not int or not 0 <= semilla <= 4294967295:

        raise ValueError("La semilla no es valida.")


# genera un manifest ficticio para pruebas
def generar_manifest(game_id, world_id, nombre):

    return {
        "game_id": game_id,
        "game_version": "1.0.0",
        "protocol_version": 1,
        "engine_version": "YAHAIRA-MVP-fixed",
        "name": nombre,
        "max_players": 4,
        "tick_rate": 60,
        "snapshot_rate": 20,
        "world_id": world_id,
        "input_schema_version": 1,
        "client_entry": "client/game_client.exe",
        "assets_dir": "client/assets",
        "client_sha256": "0" * 64
    }


# genera una escena de ejemplo
def generar_escena():

    return {
        "player": {
            "x": 0.0,
            "vx": 2.0,
            "action": "move_2d"
        }
    }


# genera un snapshot con el formato tipado del contrato
def generar_snapshot(posicion):

    return {
        "type": "dict",
        "value": [
            {
                "key": Int64(748274432),
                "type": "dict",
                "value": [
                    {
                        "key": Int64(4245442695),
                        "type": "float",
                        "value": float(posicion)
                    },
                    {
                        "key": Int64(1296684707),
                        "type": "float",
                        "value": 2.0
                    },
                    {
                        "key": Int64(3294899967),
                        "type": "hash",
                        "value": Int64(213696455)
                    }
                ]
            }
        ]
    }


# genera toda la informacion sintetica
def generar_datos(
    usuarios=20,
    videojuegos=3,
    partidas=60,
    semilla=42
):

    validar_cantidades(
        usuarios,
        videojuegos,
        partidas,
        semilla
    )

    aleatorio = random.Random(semilla)

    # estructura de PostgreSQL
    postgresql = {
        "users": [],
        "games": [],
        "game_versions": [],
        "sessions": [],
        "rooms": [],
        "matches": [],
        "match_players": []
    }

    # estructura de MongoDB
    mongodb = {
        "worlds": [],
        "snapshots": [],
        "game_events": [],
        "telemetry": []
    }

    # genera los usuarios ficticios
    for i in range(usuarios):

        usuario = {
            "user_id": generar_uuid(aleatorio),
            "username": f"sint_{semilla:08x}_{i + 1:04d}",
            "role": "player",
            "active": False,
            "created_at": FECHA_BASE
        }

        # el hash se generara durante la carga de prueba
        postgresql["users"].append(usuario)

    # genera los videojuegos y sus mundos
    for i in range(videojuegos):

        game_id = generar_uuid(aleatorio)

        world_id = generar_uuid(aleatorio)

        nombre = f"Videojuego sintetico {i + 1}"

        videojuego = {
            "game_id": game_id,
            "name": nombre,
            "description": "Videojuego ficticio para pruebas de BDA.",
            "active": False,
            "created_at": FECHA_BASE
        }

        postgresql["games"].append(videojuego)

        version = {
            "game_id": game_id,
            "game_version": "1.0.0",
            "world_id": world_id,
            "manifest": generar_manifest(
                game_id,
                world_id,
                nombre
            ),
            "status": "retired",
            "created_at": FECHA_BASE
        }

        postgresql["game_versions"].append(version)

        mundo = {
            "_id": world_id,
            "game_id": game_id,
            "game_version": "1.0.0",
            "scene": generar_escena(),
            "created_at": FECHA_BASE
        }

        mongodb["worlds"].append(mundo)

    # genera partidas y salas historicas
    for i in range(partidas):

        videojuego = aleatorio.choice(
            postgresql["games"]
        )

        room_id = generar_uuid(aleatorio)

        match_id = generar_uuid(aleatorio)

        inicio = FECHA_BASE + timedelta(
            days=1,
            minutes=i * 30
        )

        duracion = aleatorio.randint(2, 20)

        final = inicio + timedelta(
            minutes=duracion
        )

        estado = aleatorio.choice(
            [
                "finished",
                "finished",
                "finished",
                "aborted"
            ]
        )

        sala = {
            "room_id": room_id,
            "game_id": videojuego["game_id"],
            "game_version": "1.0.0",
            "status": "closed",
            "created_at": inicio - timedelta(minutes=1),
            "closed_at": final,
            "max_players": 4
        }

        postgresql["rooms"].append(sala)

        partida = {
            "match_id": match_id,
            "room_id": room_id,
            "started_at": inicio,
            "ended_at": final,
            "status": estado
        }

        postgresql["matches"].append(partida)

        # selecciona los jugadores sin repetirlos
        cantidad_jugadores = aleatorio.randint(
            2,
            min(4, usuarios)
        )

        participantes = aleatorio.sample(
            postgresql["users"],
            cantidad_jugadores
        )

        for jugador in participantes:

            user_id = jugador["user_id"]

            puntuacion = None

            if estado == "finished":

                puntuacion = aleatorio.randint(
                    0,
                    1000
                )

            participante = {
                "match_id": match_id,
                "user_id": user_id,
                "joined_at": inicio,
                "left_at": final,
                "score": puntuacion
            }

            postgresql["match_players"].append(
                participante
            )

            # genera una sesion historica
            sesion = {
                "session_id": generar_uuid(aleatorio),
                "user_id": user_id,
                "started_at": inicio - timedelta(minutes=2),
                "ended_at": final,
                "status": "closed"
            }

            postgresql["sessions"].append(sesion)

        # calcula el ultimo tick de la simulacion
        tick_final = duracion * 60 * 60

        # genera dos snapshots por partida
        for secuencia, tick, fecha, posicion in [
            (0, 0, inicio, 0.0),
            (1, tick_final, final, 10.0)
        ]:

            snapshot = {
                "_id": generar_uuid(aleatorio),
                "room_id": room_id,
                "seq": Int64(secuencia),
                "tick": Int64(tick),
                "world": generar_snapshot(posicion),
                "captured_at": fecha
            }

            mongodb["snapshots"].append(snapshot)

        # genera eventos ficticios del videojuego
        evento_final = (
            "game_finished"
            if estado == "finished"
            else "game_aborted"
        )

        eventos = [
            ("game_started", 0, inicio),
            (
                "player_action",
                tick_final // 2,
                inicio + (final - inicio) / 2
            ),
            (evento_final, tick_final, final)
        ]

        for nombre, tick, fecha in eventos:

            evento = {
                "_id": generar_uuid(aleatorio),
                "room_id": room_id,
                "tick": Int64(tick),
                "name": nombre,
                "data": {
                    "synthetic": True
                },
                "public": True,
                "created_at": fecha
            }

            mongodb["game_events"].append(evento)

        # genera metricas ficticias de telemetria
        metricas = [
            (
                "latency",
                round(aleatorio.uniform(10, 150), 2),
                "ms"
            ),
            (
                "tick_rate",
                round(aleatorio.uniform(50, 60), 2),
                "Hz"
            )
        ]

        for tipo, valor, unidad in metricas:

            metrica = {
                "_id": generar_uuid(aleatorio),
                "room_id": room_id,
                "kind": tipo,
                "value": valor,
                "unit": unidad,
                "recorded_at": final
            }

            mongodb["telemetry"].append(metrica)

    # devuelve los datos sin conectarse a las bases
    return {
        "postgresql": postgresql,
        "mongodb": mongodb
    }


# calcula la cantidad de registros generados
def obtener_resumen(datos):

    resumen = {}

    for motor, colecciones in datos.items():

        resumen[motor] = {
            nombre: len(registros)
            for nombre, registros in colecciones.items()
        }

    return resumen


# permite probar el generador desde CMD
if __name__ == "__main__":

    datos = generar_datos()

    resumen = obtener_resumen(datos)

    for motor, registros in resumen.items():

        print("\n" + motor.upper())

        for nombre, cantidad in registros.items():

            print(f"{nombre}: {cantidad}")
