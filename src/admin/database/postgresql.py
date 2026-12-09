import psycopg
from psycopg.rows import dict_row
from contextlib import contextmanager

from database.config import PostgreSQLConfig


# establece una conexion con PostgreSQL
def obtener_conexion():

    if not PostgreSQLConfig.esta_configurado():
        raise RuntimeError(
            "La configuracion de PostgreSQL esta incompleta."
        )

    conexion = psycopg.connect(
        host=PostgreSQLConfig.HOST,
        port=PostgreSQLConfig.PORT,
        dbname=PostgreSQLConfig.DATABASE,
        user=PostgreSQLConfig.USER,
        password=PostgreSQLConfig.PASSWORD,
        sslmode=PostgreSQLConfig.SSLMODE,
        connect_timeout=PostgreSQLConfig.TIMEOUT,
        row_factory=dict_row
    )

    return conexion


# administra automaticamente una transaccion
@contextmanager
def transaccion():

    conexion = obtener_conexion()

    try:
        yield conexion

        # confirma los cambios realizados
        conexion.commit()

    except Exception:

        # revierte los cambios si ocurre un error
        conexion.rollback()

        raise

    finally:

        # cierra la conexion
        conexion.close()


# comprueba el estado de la conexion
def probar_conexion():

    if not PostgreSQLConfig.esta_configurado():
        return False, "Configuracion pendiente"

    try:

        with transaccion() as conexion:

            with conexion.cursor() as cursor:

                cursor.execute("SELECT 1 AS estado")

                resultado = cursor.fetchone()

                if resultado["estado"] == 1:
                    return True, "Conexion establecida"

        return False, "Respuesta inesperada"

    except psycopg.Error:
        return False, "No se pudo conectar con PostgreSQL"


# ejecuta una consulta que devuelve registros
def ejecutar_consulta(consulta, parametros=None):

    with transaccion() as conexion:

        with conexion.cursor() as cursor:

            cursor.execute(consulta, parametros)

            return cursor.fetchall()


# ejecuta operaciones de insercion, modificacion o eliminacion
def ejecutar_operacion(consulta, parametros=None):

    with transaccion() as conexion:

        with conexion.cursor() as cursor:

            cursor.execute(consulta, parametros)

            return cursor.rowcount
