import re
from psycopg.types.json import Jsonb
from psycopg.errors import UniqueViolation
from psycopg.errors import ForeignKeyViolation
from database.mongodb import obtener_base_datos

from database.postgresql import (
    ejecutar_consulta,
    ejecutar_operacion,
    transaccion
)

from services.validaciones import (
    validar_uuid,
    validar_texto,
    validar_json,
    validar_estado_version
)


# valida una ruta relativa del paquete del videojuego
def validar_ruta(ruta):

    if not isinstance(ruta, str) or not ruta:
        raise ValueError("La ruta del paquete no es valida.")

    if (
        ruta.startswith("/")
        or "\\" in ruta
        or ":" in ruta
        or "\x00" in ruta
    ):
        raise ValueError("Se requiere una ruta relativa.")

    if any(
        parte in ("", ".", "..")
        for parte in ruta.split("/")
    ):
        raise ValueError("La ruta contiene segmentos no permitidos.")

    return ruta


# valida la configuracion del videojuego
def validar_manifest(texto, game_id, game_version, world_id):

    manifest = validar_json(texto)

    campos_obligatorios = (
        "game_id",
        "game_version",
        "protocol_version",
        "engine_version",
        "name",
        "max_players",
        "tick_rate",
        "snapshot_rate",
        "world_id",
        "input_schema_version",
        "client_entry",
        "assets_dir",
        "client_sha256"
    )

    # comprueba que existan todos los campos
    for campo in campos_obligatorios:

        if campo not in manifest:

            raise ValueError(
                f"Falta el campo {campo} en el manifest."
            )

    # comprueba la consistencia de los identificadores
    if manifest["game_id"] != str(game_id):

        raise ValueError("El game_id del manifest no coincide.")

    if manifest["game_version"] != game_version:

        raise ValueError("La version del manifest no coincide.")

    if manifest["world_id"] != str(world_id):

        raise ValueError("El world_id del manifest no coincide.")

    # comprueba los campos de texto
    validar_texto(manifest["name"], "name")

    validar_texto(
        manifest["engine_version"],
        "engine_version"
    )

    # comprueba los valores numericos
    campos_numericos = (
        "protocol_version",
        "max_players",
        "tick_rate",
        "snapshot_rate",
        "input_schema_version"
    )

    for campo in campos_numericos:

        if (
            type(manifest[campo]) is not int
            or manifest[campo] <= 0
        ):
            raise ValueError(
                f"El campo {campo} debe ser un entero positivo."
            )

    if manifest["protocol_version"] != 1:

        raise ValueError("Version del protocolo no compatible.")

    # valida las rutas del paquete
    validar_ruta(manifest["client_entry"])

    validar_ruta(manifest["assets_dir"])

    # valida el formato del hash SHA-256
    hash_cliente = manifest["client_sha256"]

    if (
        not isinstance(hash_cliente, str)
        or not re.fullmatch(r"[0-9a-f]{64}", hash_cliente)
    ):
        raise ValueError("El hash SHA-256 no es valido.")

    return manifest


# consulta las versiones registradas
def listar_versiones(game_id="", estado="Todos"):

    consulta = """
        SELECT
            v.game_id,
            g.name,
            v.game_version,
            v.world_id,
            v.manifest,
            v.status,
            v.created_at
        FROM yah.game_versions AS v
        JOIN yah.games AS g
            ON v.game_id = g.game_id
        WHERE 1 = 1
    """

    parametros = []

    if game_id:

        identificador = validar_uuid(game_id)

        consulta += " AND v.game_id = %s"

        parametros.append(identificador)

    if estado != "Todos":

        estado = validar_estado_version(estado)

        consulta += " AND v.status = %s"

        parametros.append(estado)

    consulta += " ORDER BY g.name, v.created_at DESC"

    return ejecutar_consulta(
        consulta,
        parametros
    )


# obtiene una version especifica
def obtener_version(game_id, game_version):

    identificador = validar_uuid(game_id)

    version = validar_texto(
        game_version,
        "version"
    )

    consulta = """
        SELECT
            game_id,
            game_version,
            world_id,
            manifest,
            status,
            created_at
        FROM yah.game_versions
        WHERE game_id = %s
          AND game_version = %s
    """

    resultado = ejecutar_consulta(
        consulta,
        (identificador, version)
    )

    if not resultado:
        return None

    return resultado[0]


# registra una nueva version en estado borrador
def crear_version(
    game_id,
    game_version,
    world_id,
    texto_manifest
):

    identificador = validar_uuid(game_id)

    mundo = validar_uuid(world_id)

    version = validar_texto(
        game_version,
        "version"
    )

    manifest = validar_manifest(
        texto_manifest,
        identificador,
        version,
        mundo
    )

    consulta = """
        INSERT INTO yah.game_versions (
            game_id,
            game_version,
            world_id,
            manifest,
            status,
            created_at
        )
        VALUES (
            %s, %s, %s, %s,
            'draft',
            CURRENT_TIMESTAMP
        )
    """

    try:

        filas = ejecutar_operacion(
            consulta,
            (
                identificador,
                version,
                mundo,
                Jsonb(manifest)
            )
        )

    except UniqueViolation:

        raise ValueError(
            "La version o el identificador del mundo "
            "ya se encuentra registrado."
        )

    return filas > 0


# modifica exclusivamente las versiones en borrador
def modificar_version(
    game_id,
    game_version,
    texto_manifest
):

    identificador = validar_uuid(game_id)

    version = validar_texto(
        game_version,
        "version"
    )

    with transaccion() as conexion:

        with conexion.cursor() as cursor:

            # bloquea el registro durante la modificacion
            cursor.execute(
                """
                SELECT world_id, status
                FROM yah.game_versions
                WHERE game_id = %s
                  AND game_version = %s
                FOR UPDATE
                """,
                (identificador, version)
            )

            registro = cursor.fetchone()

            if registro is None:
                return False

            if registro["status"] != "draft":

                raise ValueError(
                    "Solo se pueden modificar los borradores."
                )

            manifest = validar_manifest(
                texto_manifest,
                identificador,
                version,
                registro["world_id"]
            )

            cursor.execute(
                """
                UPDATE yah.game_versions
                SET manifest = %s
                WHERE game_id = %s
                  AND game_version = %s
                  AND status = 'draft'
                """,
                (
                    Jsonb(manifest),
                    identificador,
                    version
                )
            )

            return cursor.rowcount > 0


# retira una version publicada sin eliminar su historial
def retirar_version(game_id, game_version):

    identificador = validar_uuid(game_id)

    version = validar_texto(
        game_version,
        "version"
    )

    consulta = """
        UPDATE yah.game_versions
        SET status = 'retired'
        WHERE game_id = %s
          AND game_version = %s
          AND status = 'published'
    """

    filas = ejecutar_operacion(
        consulta,
        (identificador, version)
    )

    return filas > 0


# elimina una version en borrador sin referencias
def eliminar_version(game_id, game_version):

    identificador = validar_uuid(game_id)

    version = validar_texto(
        game_version,
        "version"
    )

    try:

        with transaccion() as conexion:

            with conexion.cursor() as cursor:

                # bloquea la version durante la operacion
                cursor.execute(
                    """
                    SELECT
                        game_id,
                        game_version,
                        world_id,
                        status
                    FROM yah.game_versions
                    WHERE game_id = %s
                      AND game_version = %s
                    FOR UPDATE
                    """,
                    (identificador, version)
                )

                registro = cursor.fetchone()

                # comprueba que la version exista
                if registro is None:

                    return False

                # solo permite eliminar versiones en borrador
                if registro["status"] != "draft":

                    raise ValueError(
                        "Solo se pueden eliminar "
                        "versiones en borrador."
                    )

                # verifica las referencias historicas
                cursor.execute(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM yah.rooms
                        WHERE game_id = %s
                          AND game_version = %s
                    ) AS tiene_referencias
                    """,
                    (identificador, version)
                )

                referencias = cursor.fetchone()

                if referencias["tiene_referencias"]:

                    raise ValueError(
                        "La version tiene salas asociadas "
                        "y no puede eliminarse."
                    )

                # obtiene el identificador del mundo asociado
                world_id = str(
                    registro["world_id"]
                )

                # comprueba las referencias en MongoDB
                with obtener_base_datos() as base_datos:

                    mundo = base_datos["worlds"].find_one(
                        {
                            "$or": [
                                {
                                    "_id": world_id
                                },
                                {
                                    "game_id": str(identificador),
                                    "game_version": version
                                }
                            ]
                        },
                        {
                            "_id": 1
                        }
                    )

                    if mundo is not None:

                        raise ValueError(
                            "Primero debes eliminar el mundo "
                            "asociado a esta version."
                        )

                # elimina la version de PostgreSQL
                cursor.execute(
                    """
                    DELETE FROM yah.game_versions
                    WHERE game_id = %s
                      AND game_version = %s
                      AND status = 'draft'
                    """,
                    (identificador, version)
                )

                return cursor.rowcount > 0

    except ForeignKeyViolation:

        raise ValueError(
            "La version tiene referencias asociadas "
            "y no puede eliminarse."
        )

