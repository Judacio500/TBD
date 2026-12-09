from uuid import uuid4
from psycopg.errors import UniqueViolation, ForeignKeyViolation

from database.postgresql import (
    ejecutar_consulta,
    ejecutar_operacion,
    transaccion
)

from services.validaciones import (
    validar_uuid,
    validar_usuario,
    validar_rol
)

from services.seguridad import generar_hash


# consulta los usuarios registrados sin mostrar contrasenas
def listar_usuarios(nombre="", estado="Todos"):

    consulta = """
        SELECT
            user_id,
            username,
            role,
            active,
            created_at
        FROM yah.users
        WHERE 1 = 1
    """

    parametros = []

    # filtro por nombre de usuario
    if nombre:

        consulta += " AND POSITION(%s IN username) > 0"

        parametros.append(nombre.lower())

    # filtro por estado del usuario
    if estado == "Activos":

        consulta += " AND active = %s"
        parametros.append(True)

    elif estado == "Inactivos":

        consulta += " AND active = %s"
        parametros.append(False)

    elif estado != "Todos":

        raise ValueError("Estado de usuario no valido.")

    consulta += " ORDER BY username"

    return ejecutar_consulta(consulta, parametros)


# consulta un usuario mediante su identificador
def obtener_usuario(user_id):

    identificador = validar_uuid(user_id)

    consulta = """
        SELECT
            user_id,
            username,
            role,
            active,
            created_at
        FROM yah.users
        WHERE user_id = %s
    """

    resultado = ejecutar_consulta(
        consulta,
        (identificador,)
    )

    if not resultado:
        return None

    return resultado[0]


# registra un nuevo usuario
def crear_usuario(nombre, contrasena, rol="player", activo=True):

    nombre = validar_usuario(nombre)

    rol = validar_rol(rol)

    if not isinstance(activo, bool):
        raise ValueError("El estado debe ser booleano.")

    identificador = uuid4()

    password_hash = generar_hash(contrasena)

    consulta = """
        INSERT INTO yah.users (
            user_id,
            username,
            password_hash,
            role,
            active,
            created_at
        )
        VALUES (%s, %s, %s, %s, %s, CURRENT_TIMESTAMP)
    """

    try:

        ejecutar_operacion(
            consulta,
            (
                identificador,
                nombre,
                password_hash,
                rol,
                activo
            )
        )

    except UniqueViolation:

        raise ValueError("El nombre de usuario ya existe.")

    return str(identificador)


# modifica los datos de un usuario existente
def modificar_usuario(user_id, nombre, rol, activo):

    identificador = validar_uuid(user_id)

    nombre = validar_usuario(nombre)

    rol = validar_rol(rol)

    if not isinstance(activo, bool):
        raise ValueError("El estado debe ser booleano.")

    consulta = """
        UPDATE yah.users
        SET
            username = %s,
            role = %s,
            active = %s
        WHERE user_id = %s
    """

    try:

        filas = ejecutar_operacion(
            consulta,
            (
                nombre,
                rol,
                activo,
                identificador
            )
        )

    except UniqueViolation:

        raise ValueError("El nombre de usuario ya existe.")

    return filas > 0


# inactiva un usuario sin eliminar su historial
def inactivar_usuario(user_id):

    identificador = validar_uuid(user_id)

    consulta = """
        UPDATE yah.users
        SET active = FALSE
        WHERE user_id = %s
    """

    filas = ejecutar_operacion(
        consulta,
        (identificador,)
    )

    return filas > 0


# elimina un usuario solamente si no tiene referencias
def eliminar_usuario(user_id):

    identificador = validar_uuid(user_id)

    try:

        with transaccion() as conexion:

            with conexion.cursor() as cursor:

                # verifica que el usuario exista
                cursor.execute(
                    """
                    SELECT user_id
                    FROM yah.users
                    WHERE user_id = %s
                    FOR UPDATE
                    """,
                    (identificador,)
                )

                if cursor.fetchone() is None:
                    return False

                # comprueba las referencias del usuario
                cursor.execute(
                    """
                    SELECT
                        EXISTS (
                            SELECT 1
                            FROM yah.sessions
                            WHERE user_id = %s
                        )
                        OR EXISTS (
                            SELECT 1
                            FROM yah.match_players
                            WHERE user_id = %s
                        ) AS tiene_referencias
                    """,
                    (identificador, identificador)
                )

                resultado = cursor.fetchone()

                if resultado["tiene_referencias"]:

                    raise ValueError(
                        "El usuario tiene registros asociados. "
                        "Debe inactivarse en lugar de eliminarse."
                    )

                # elimina el usuario sin referencias
                cursor.execute(
                    """
                    DELETE FROM yah.users
                    WHERE user_id = %s
                    """,
                    (identificador,)
                )

                return cursor.rowcount > 0

    except ForeignKeyViolation:

        raise ValueError(
            "El usuario tiene referencias asociadas. "
            "No puede eliminarse."
        )
