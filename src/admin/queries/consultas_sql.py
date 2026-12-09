from database.postgresql import ejecutar_consulta

from services.validaciones import validar_uuid
from queries.partidas import validar_fechas


# construye los filtros reutilizables de las consultas
def construir_filtros(
    game_id="",
    fecha_inicial=None,
    fecha_final=None
):

    validar_fechas(fecha_inicial, fecha_final)

    filtros = []
    parametros = []

    # filtro por videojuego
    if game_id:

        filtros.append("g.game_id = %s")

        parametros.append(
            validar_uuid(game_id)
        )

    # filtro por fecha inicial en UTC
    if fecha_inicial is not None:

        filtros.append(
            "m.started_at >= "
            "(%s::date::timestamp AT TIME ZONE 'UTC')"
        )

        parametros.append(fecha_inicial)

    # filtro por fecha final en UTC
    if fecha_final is not None:

        filtros.append(
            "m.started_at < "
            "((%s::date + 1)::timestamp AT TIME ZONE 'UTC')"
        )

        parametros.append(fecha_final)

    condiciones = ""

    if filtros:

        condiciones = " AND " + " AND ".join(filtros)

    return condiciones, parametros


# consulta 1: ranking de jugadores por videojuego
def ranking_jugadores(
    game_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtros, parametros = construir_filtros(
        game_id,
        fecha_inicial,
        fecha_final
    )

    consulta = """
        WITH puntuaciones AS (
            SELECT
                g.game_id,
                g.name AS videojuego,
                u.user_id,
                u.username,
                COUNT(*) AS partidas,
                SUM(mp.score) AS puntuacion_total
            FROM yah.match_players AS mp
            JOIN yah.users AS u
                ON mp.user_id = u.user_id
            JOIN yah.matches AS m
                ON mp.match_id = m.match_id
            JOIN yah.rooms AS r
                ON m.room_id = r.room_id
            JOIN yah.games AS g
                ON r.game_id = g.game_id
            WHERE m.status = 'finished'
              AND mp.score IS NOT NULL
    """

    consulta += filtros

    consulta += """
            GROUP BY
                g.game_id,
                g.name,
                u.user_id,
                u.username
        )
        SELECT
            DENSE_RANK() OVER (
                PARTITION BY game_id
                ORDER BY puntuacion_total DESC
            ) AS posicion,
            game_id,
            videojuego,
            user_id,
            username,
            partidas,
            puntuacion_total
        FROM puntuaciones
        ORDER BY videojuego, game_id, posicion, username
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )


# consulta 2: duracion promedio de partidas
def duracion_promedio(
    game_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtros, parametros = construir_filtros(
        game_id,
        fecha_inicial,
        fecha_final
    )

    consulta = """
        SELECT
            g.game_id,
            g.name AS videojuego,
            COUNT(*) AS partidas_finalizadas,
            ROUND(
                AVG(
                    EXTRACT(
                        EPOCH FROM (m.ended_at - m.started_at)
                    ) / 60
                ),
                2
            ) AS promedio_minutos,
            ROUND(
                MIN(
                    EXTRACT(
                        EPOCH FROM (m.ended_at - m.started_at)
                    ) / 60
                ),
                2
            ) AS minimo_minutos,
            ROUND(
                MAX(
                    EXTRACT(
                        EPOCH FROM (m.ended_at - m.started_at)
                    ) / 60
                ),
                2
            ) AS maximo_minutos
        FROM yah.matches AS m
        JOIN yah.rooms AS r
            ON m.room_id = r.room_id
        JOIN yah.games AS g
            ON r.game_id = g.game_id
        WHERE m.status = 'finished'
          AND m.ended_at IS NOT NULL
          AND m.ended_at >= m.started_at
    """

    consulta += filtros

    consulta += """
        GROUP BY g.game_id, g.name
        ORDER BY promedio_minutos DESC, g.game_id
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )


# consulta 3: participacion de jugadores por fecha
def participacion_jugadores(
    game_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtros, parametros = construir_filtros(
        game_id,
        fecha_inicial,
        fecha_final
    )

    consulta = """
        WITH participacion AS (
            SELECT
                g.game_id,
                g.name AS videojuego,
                u.user_id,
                u.username,
                (m.started_at AT TIME ZONE 'UTC')::date
                    AS fecha,
                COUNT(*) AS partidas
            FROM yah.match_players AS mp
            JOIN yah.users AS u
                ON mp.user_id = u.user_id
            JOIN yah.matches AS m
                ON mp.match_id = m.match_id
            JOIN yah.rooms AS r
                ON m.room_id = r.room_id
            JOIN yah.games AS g
                ON r.game_id = g.game_id
            WHERE 1 = 1
    """

    consulta += filtros

    consulta += """
            GROUP BY
                g.game_id,
                g.name,
                u.user_id,
                u.username,
                (m.started_at AT TIME ZONE 'UTC')::date
        )
        SELECT
            game_id,
            videojuego,
            user_id,
            username,
            fecha,
            partidas,
            SUM(partidas) OVER (
                PARTITION BY game_id, user_id
                ORDER BY fecha
                ROWS BETWEEN UNBOUNDED PRECEDING
                    AND CURRENT ROW
            ) AS partidas_acumuladas
        FROM participacion
        ORDER BY videojuego, game_id, username, fecha
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )


# consulta 4: actividad de partidas por fecha
def actividad_por_fecha(
    game_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtros, parametros = construir_filtros(
        game_id,
        fecha_inicial,
        fecha_final
    )

    consulta = """
        SELECT
            (m.started_at AT TIME ZONE 'UTC')::date
                AS fecha,
            COUNT(*) AS total_partidas,
            COUNT(*) FILTER (
                WHERE m.status = 'finished'
            ) AS finalizadas,
            COUNT(*) FILTER (
                WHERE m.status = 'running'
            ) AS en_curso,
            COUNT(*) FILTER (
                WHERE m.status = 'aborted'
            ) AS canceladas
        FROM yah.matches AS m
        JOIN yah.rooms AS r
            ON m.room_id = r.room_id
        JOIN yah.games AS g
            ON r.game_id = g.game_id
        WHERE 1 = 1
    """

    consulta += filtros

    consulta += """
        GROUP BY
            (m.started_at AT TIME ZONE 'UTC')::date
        ORDER BY fecha
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )


# consulta 5: cantidad de partidas por videojuego
def partidas_por_videojuego(
    game_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtros, parametros = construir_filtros(
        game_id,
        fecha_inicial,
        fecha_final
    )

    consulta = """
        SELECT
            g.game_id,
            g.name AS videojuego,
            COUNT(*) AS total_partidas,
            COUNT(*) FILTER (
                WHERE m.status = 'finished'
            ) AS finalizadas,
            COUNT(*) FILTER (
                WHERE m.status = 'running'
            ) AS en_curso,
            COUNT(*) FILTER (
                WHERE m.status = 'aborted'
            ) AS canceladas
        FROM yah.matches AS m
        JOIN yah.rooms AS r
            ON m.room_id = r.room_id
        JOIN yah.games AS g
            ON r.game_id = g.game_id
        WHERE 1 = 1
    """

    consulta += filtros

    consulta += """
        GROUP BY g.game_id, g.name
        ORDER BY total_partidas DESC, g.game_id
        LIMIT 500
    """

    return ejecutar_consulta(
        consulta,
        parametros
    )
