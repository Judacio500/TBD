from datetime import date

from database.postgresql import ejecutar_consulta
from services.validaciones import validar_uuid


# valida el intervalo de fechas de una consulta
def validar_fechas(fecha_inicial, fecha_final):

    if fecha_inicial is not None:

        if type(fecha_inicial) is not date:
            raise ValueError("La fecha inicial no es valida.")

    if fecha_final is not None:

        if type(fecha_final) is not date:
            raise ValueError("La fecha final no es valida.")

    if fecha_inicial is not None and fecha_final is not None:

        if fecha_inicial > fecha_final:

            raise ValueError(
                "La fecha inicial no puede ser mayor "
                "que la fecha final."
            )


# consulta el historial de partidas
def listar_partidas(
    game_id="",
    estado="Todos",
    fecha_inicial=None,
    fecha_final=None
):

    validar_fechas(fecha_inicial, fecha_final)

    consulta = """
        SELECT
            m.match_id,
            m.room_id,
            g.game_id,
            g.name AS videojuego,
            r.game_version,
            m.status,
            m.started_at,
            m.ended_at,
            ROUND(
                EXTRACT(
                    EPOCH FROM (m.ended_at - m.started_at)
                ) / 60,
                2
            ) AS duracion_minutos
        FROM yah.matches AS m
        JOIN yah.rooms AS r
            ON m.room_id = r.room_id
        JOIN yah.games AS g
            ON r.game_id = g.game_id
        WHERE 1 = 1
    """

    parametros = []

    # filtro por videojuego
    if game_id:

        consulta += " AND g.game_id = %s"

        parametros.append(
            validar_uuid(game_id)
        )

    # filtro por estado de la partida
    if estado != "Todos":

        if estado not in (
            "running",
            "finished",
            "aborted"
        ):

            raise ValueError(
                "Estado de partida no valido."
            )

        consulta += " AND m.status = %s"

        parametros.append(estado)

    # filtros por fecha de inicio en UTC
    if fecha_inicial is not None:

        consulta += """
            AND m.started_at >=
                (%s::date::timestamp AT TIME ZONE 'UTC')
        """

        parametros.append(fecha_inicial)

    if fecha_final is not None:

        consulta += """
            AND m.started_at <
                ((%s::date + 1)::timestamp AT TIME ZONE 'UTC')
        """

        parametros.append(fecha_final)

    consulta += """
        ORDER BY m.started_at DESC, m.match_id
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )


# consulta los participantes de una partida
def listar_participantes(match_id):

    identificador = validar_uuid(match_id)

    consulta = """
        SELECT
            mp.match_id,
            u.user_id,
            u.username,
            mp.joined_at,
            mp.left_at,
            mp.score
        FROM yah.match_players AS mp
        JOIN yah.users AS u
            ON mp.user_id = u.user_id
        WHERE mp.match_id = %s
        ORDER BY mp.joined_at, u.user_id
    """

    return ejecutar_consulta(
        consulta,
        (identificador,)
    )


# consulta las puntuaciones finales de una partida
def listar_resultados(match_id):

    identificador = validar_uuid(match_id)

    consulta = """
        SELECT
            DENSE_RANK() OVER (
                ORDER BY mp.score DESC
            ) AS posicion,
            u.user_id,
            u.username,
            mp.score AS puntuacion
        FROM yah.match_players AS mp
        JOIN yah.users AS u
            ON mp.user_id = u.user_id
        JOIN yah.matches AS m
            ON mp.match_id = m.match_id
        WHERE mp.match_id = %s
          AND m.status = 'finished'
          AND mp.score IS NOT NULL
        ORDER BY posicion, u.username, u.user_id
    """

    return ejecutar_consulta(
        consulta,
        (identificador,)
    )


# consulta las salas registradas
def listar_salas(game_id="", estado="Todos"):

    consulta = """
        SELECT
            r.room_id,
            r.game_id,
            g.name AS videojuego,
            r.game_version,
            r.status,
            r.max_players,
            r.created_at,
            r.closed_at
        FROM yah.rooms AS r
        JOIN yah.games AS g
            ON r.game_id = g.game_id
        WHERE 1 = 1
    """

    parametros = []

    # filtro por videojuego
    if game_id:

        consulta += " AND r.game_id = %s"

        parametros.append(
            validar_uuid(game_id)
        )

    # filtro por estado de la sala
    if estado != "Todos":

        estados_validos = (
            "starting",
            "running",
            "closing",
            "closed",
            "failed"
        )

        if estado not in estados_validos:

            raise ValueError(
                "Estado de sala no valido."
            )

        consulta += " AND r.status = %s"

        parametros.append(estado)

    consulta += """
        ORDER BY r.created_at DESC, r.room_id
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )
