from pymongo import MongoClient
from pymongo.errors import PyMongoError
from contextlib import contextmanager

from database.config import MongoDBConfig


# crea el cliente de conexion con MongoDB
def obtener_cliente():

    if not MongoDBConfig.esta_configurado():
        raise RuntimeError(
            "La configuracion de MongoDB esta incompleta."
        )

    cliente = MongoClient(
        MongoDBConfig.URI,
        serverSelectionTimeoutMS=MongoDBConfig.TIMEOUT,
        connectTimeoutMS=MongoDBConfig.TIMEOUT,
        socketTimeoutMS=MongoDBConfig.TIMEOUT
    )

    return cliente


# proporciona acceso a la base de datos
@contextmanager
def obtener_base_datos():

    cliente = obtener_cliente()

    try:

        base_datos = cliente[MongoDBConfig.DATABASE]

        yield base_datos

    finally:

        # cierra la conexion
        cliente.close()


# comprueba el estado de la conexion
def probar_conexion():

    if not MongoDBConfig.esta_configurado():
        return False, "Configuracion pendiente"

    try:

        with obtener_base_datos() as base_datos:

            resultado = base_datos.command("ping")

            if resultado.get("ok") == 1:
                return True, "Conexion establecida"

        return False, "Respuesta inesperada"

    except (PyMongoError, ValueError):
        return False, "No se pudo conectar con MongoDB"
