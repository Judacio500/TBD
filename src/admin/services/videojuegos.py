from uuid import uuid4
from psycopg.errors import ForeignKeyViolation
from database.mongodb import obtener_base_datos
from database.postgresql import (
    ejecutar_consulta,
    ejecutar_operacion,
    transaccion
)

from services.validaciones import (
    validar_uuid,
    validar_texto
)


# consulta los videojuegos registrados
def listar_videojuegos(nombre="", estado="Todos"):

    consulta = """
        SELECT
            game_id,
            name,
            description,
            active,
            created_at
        FROM yah.games
        WHERE 1 = 1
    """

    parametros = []

    # filtro por nombre del videojuego
    if nombre:

        consulta += " AND POSITION(%s IN LOWER(name)) > 0"

        parametros.append(nombre.lower())

    # filtro por estado
    if estado == "Activos":

        consulta += " AND active = %s"
        parametros.append(True)

    elif estado == "Inactivos":

        consulta += " AND active = %s"
        parametros.append(False)

    elif estado != "Todos":

        raise ValueError("Estado del videojuego no valido.")

    consulta += " ORDER BY name"

    return ejecutar_consulta(consulta, parametros)


# consulta un videojuego mediante su identificador
def obtener_videojuego(game_id):

    identificador = validar_uuid(game_id)

    consulta = """
        SELECT
            game_id,
            name,
            description,
            active,
            created_at
        FROM yah.games
        WHERE game_id = %s
    """

    resultado = ejecutar_consulta(
        consulta,
        (identificador,)
    )

    if not resultado:
        return None

    return resultado[0]


# registra un nuevo videojuego
def crear_videojuego(nombre, descripcion, activo=False):

    nombre = validar_texto(nombre, "nombre")

    descripcion = validar_texto(
        descripcion,
        "descripcion"
    )

    if not isinstance(activo, bool):
        raise ValueError("El estado debe ser booleano.")

    identificador = uuid4()

    consulta = """
        INSERT INTO yah.games (
            game_id,
            name,
            description,
            active,
            created_at
        )
        VALUES (%s, %s, %s, %s, CURRENT_TIMESTAMP)
    """

    ejecutar_operacion(
        consulta,
        (
            identificador,
            nombre,
            descripcion,
            activo
        )
    )

    return str(identificador)


# modifica los datos de un videojuego
def modificar_videojuego(
    game_id,
    nombre,
    descripcion,
    activo
):

    identificador = validar_uuid(game_id)

    nombre = validar_texto(nombre, "nombre")

    descripcion = validar_texto(
        descripcion,
        "descripcion"
    )

    if not isinstance(activo, bool):
        raise ValueError("El estado debe ser booleano.")

    consulta = """
        UPDATE yah.games
        SET
            name = %s,
            description = %s,
            active = %s
        WHERE game_id = %s
    """

    filas = ejecutar_operacion(
        consulta,
        (
            nombre,
            descripcion,
            activo,
            identificador
        )
    )

    return filas > 0


# desactiva un videojuego sin eliminar su historial
def desactivar_videojuego(game_id):

    identificador = validar_uuid(game_id)

    consulta = """
        UPDATE yah.games
        SET active = FALSE
        WHERE game_id = %s
    """

    filas = ejecutar_operacion(
        consulta,
        (identificador,)
    )

    return filas > 0



# elimina un videojuego sin referencias asociadas
def eliminar_videojuego(game_id):

    identificador = validar_uuid(game_id)

    try:

        with transaccion() as conexion:

            with conexion.cursor() as cursor:

                # bloquea el videojuego durante la operacion
                cursor.execute(
                    """
                    SELECT game_id, active
                    FROM yah.games
                    WHERE game_id = %s
                    FOR UPDATE
                    """,
                    (identificador,)
                )

                registro = cursor.fetchone()

                # comprueba que el videojuego exista
                if registro is None:

                    return False

                # solo permite eliminar videojuegos inactivos
                if registro["active"]:

                    raise ValueError(
                        "Primero debes desactivar el videojuego."
                    )

                # comprueba si existen versiones asociadas
                cursor.execute(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM yah.game_versions
                        WHERE game_id = %s
                    ) AS tiene_versiones
                    """,
                    (identificador,)
                )

                if cursor.fetchone()["tiene_versiones"]:

                    raise ValueError(
                        "El videojuego tiene versiones asociadas "
                        "y no puede eliminarse."
                    )

                # comprueba si existen salas asociadas
                cursor.execute(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM yah.rooms
                        WHERE game_id = %s
                    ) AS tiene_salas
                    """,
                    (identificador,)
                )

                if cursor.fetchone()["tiene_salas"]:

                    raise ValueError(
                        "El videojuego tiene salas asociadas "
                        "y no puede eliminarse."
                    )

                # comprueba si existen mundos en MongoDB
                with obtener_base_datos() as base_datos:

                    mundo = base_datos["worlds"].find_one(
                        {
                            "game_id": str(identificador)
                        },
                        {
                            "_id": 1
                        }
                    )

                    if mundo is not None:

                        raise ValueError(
                            "Existen mundos asociados al videojuego. "
                            "Se requiere revisar su consistencia."
                        )

                # elimina el videojuego de PostgreSQL
                cursor.execute(
                    """
                    DELETE FROM yah.games
                    WHERE game_id = %s
                      AND active = FALSE
                    """,
                    (identificador,)
                )

                return cursor.rowcount > 0

    except ForeignKeyViolation:

        raise ValueError(
            "El videojuego tiene referencias asociadas "
            "y no puede eliminarse."
        )
