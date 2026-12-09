from datetime import datetime, timezone
from pymongo.errors import DuplicateKeyError

from database.mongodb import obtener_base_datos
from database.postgresql import transaccion

from services.validaciones import (
    validar_uuid,
    validar_texto,
    validar_escena
)


# consulta los mundos registrados en MongoDB
def listar_mundos(game_id="", game_version=""):

    filtro = {}

    if game_id:

        filtro["game_id"] = str(
            validar_uuid(game_id)
        )

    if game_version:

        filtro["game_version"] = validar_texto(
            game_version,
            "version"
        )

    with obtener_base_datos() as base_datos:

        mundos = base_datos["worlds"].find(filtro)

        return list(
            mundos.sort("created_at", -1).limit(200)
        )


# consulta un mundo mediante su identificador
def obtener_mundo(world_id):

    identificador = str(
        validar_uuid(world_id)
    )

    with obtener_base_datos() as base_datos:

        return base_datos["worlds"].find_one(
            {"_id": identificador}
        )


# comprueba y bloquea una version en estado borrador
def bloquear_borrador(
    cursor,
    game_id=None,
    game_version=None,
    world_id=None
):

    consulta = """
        SELECT
            game_id,
            game_version,
            world_id,
            status
        FROM yah.game_versions
    """

    # localiza la version asociada al mundo
    if world_id is not None:

        consulta += " WHERE world_id = %s"

        parametros = (world_id,)

    else:

        consulta += """
            WHERE game_id = %s
              AND game_version = %s
        """

        parametros = (game_id, game_version)

    consulta += " FOR UPDATE"

    cursor.execute(
        consulta,
        parametros
    )

    registro = cursor.fetchone()

    if registro is None:

        raise ValueError(
            "No existe una version asociada al mundo."
        )

    if registro["status"] != "draft":

        raise ValueError(
            "Solo se pueden administrar mundos "
            "asociados a versiones en borrador."
        )

    # comprueba que no exista historial de salas
    cursor.execute(
        """
        SELECT EXISTS (
            SELECT 1
            FROM yah.rooms
            WHERE game_id = %s
              AND game_version = %s
        ) AS tiene_referencias
        """,
        (
            registro["game_id"],
            registro["game_version"]
        )
    )

    if cursor.fetchone()["tiene_referencias"]:

        raise ValueError(
            "El mundo tiene registros historicos asociados."
        )

    return registro


# registra un nuevo mundo en MongoDB
def crear_mundo(game_id, game_version, texto_escena):

    identificador = validar_uuid(game_id)

    version = validar_texto(
        game_version,
        "version"
    )

    escena = validar_escena(texto_escena)

    with transaccion() as conexion:

        with conexion.cursor() as cursor:

            # obtiene la version en borrador de PostgreSQL
            registro = bloquear_borrador(
                cursor,
                game_id=identificador,
                game_version=version
            )

            # utiliza el mismo UUID almacenado en PostgreSQL
            world_id = str(registro["world_id"])

            documento = {
                "_id": world_id,
                "game_id": str(identificador),
                "game_version": version,
                "scene": escena,
                "created_at": datetime.now(timezone.utc)
            }

            try:

                with obtener_base_datos() as base_datos:

                    base_datos["worlds"].insert_one(
                        documento
                    )

            except DuplicateKeyError:

                raise ValueError(
                    "Ya existe un mundo para esta version."
                )

    return world_id


# modifica la escena de un mundo en borrador
def modificar_mundo(world_id, texto_escena):

    identificador = validar_uuid(world_id)

    escena = validar_escena(texto_escena)

    with transaccion() as conexion:

        with conexion.cursor() as cursor:

            registro = bloquear_borrador(
                cursor,
                world_id=identificador
            )

            filtro = {
                "_id": str(identificador),
                "game_id": str(registro["game_id"]),
                "game_version": registro["game_version"]
            }

            with obtener_base_datos() as base_datos:

                resultado = base_datos["worlds"].update_one(
                    filtro,
                    {
                        "$set": {
                            "scene": escena
                        }
                    }
                )

                return resultado.matched_count > 0


# elimina exclusivamente un mundo en borrador sin historial
def eliminar_mundo(world_id):

    identificador = validar_uuid(world_id)

    with transaccion() as conexion:

        with conexion.cursor() as cursor:

            registro = bloquear_borrador(
                cursor,
                world_id=identificador
            )

            filtro = {
                "_id": str(identificador),
                "game_id": str(registro["game_id"]),
                "game_version": registro["game_version"]
            }

            with obtener_base_datos() as base_datos:

                resultado = base_datos["worlds"].delete_one(
                    filtro
                )

                return resultado.deleted_count > 0
