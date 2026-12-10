from uuid import UUID

from bson import BSON
from psycopg import sql

from scripts import generador
from scripts import cargar_postgresql
from scripts import cargar_mongodb


# claves primarias de las tablas
CLAVES_PRIMARIAS = {
    "users": ("user_id",),
    "games": ("game_id",),
    "game_versions": ("game_id", "game_version"),
    "sessions": ("session_id",),
    "rooms": ("room_id",),
    "matches": ("match_id",),
    "match_players": ("match_id", "user_id")
}


# genera nuevamente el conjunto que se desea limpiar
def preparar_limpieza(
    usuarios=20,
    videojuegos=3,
    partidas=60,
    semilla=42
):

    datos = generador.generar_datos(
        usuarios,
        videojuegos,
        partidas,
        semilla
    )

    cargar_postgresql.validar_datos(datos)

    cargar_mongodb.validar_datos(datos)

    return datos


# convierte los identificadores de PostgreSQL a UUID
def convertir_valor(columna, valor):

    if columna.endswith("_id"):

        return UUID(valor)

    return valor


# construye las condiciones de la clave primaria
def construir_condicion(tabla, registro):

    claves = CLAVES_PRIMARIAS[tabla]

    condiciones = sql.SQL(" AND ").join(
        sql.SQL("{} = %s").format(
            sql.Identifier(clave)
        )
        for clave in claves
    )

    parametros = tuple(
        convertir_valor(clave, registro[clave])
        for clave in claves
    )

    return condiciones, parametros


# verifica los registros existentes en PostgreSQL
def verificar_registros_sql(cursor, datos):

    existentes = {}

    for tabla, columnas in cargar_postgresql.TABLAS.items():

        existentes[tabla] = []

        # nunca consulta los hashes de las contrasenas
        columnas = [
            columna
            for columna in columnas
            if columna != "password_hash"
        ]

        for registro in datos[tabla]:

            condiciones, parametros = construir_condicion(
                tabla,
                registro
            )

            consulta = sql.SQL(
                "SELECT {} FROM {}.{} WHERE {} FOR UPDATE"
            ).format(
                sql.SQL(", ").join(
                    sql.Identifier(columna)
                    for columna in columnas
                ),
                sql.Identifier("yah"),
                sql.Identifier(tabla),
                condiciones
            )

            cursor.execute(
                consulta,
                parametros
            )

            actual = cursor.fetchone()

            # permite recuperar cargas incompletas
            if actual is None:

                continue

            esperado = tuple(
                convertir_valor(
                    columna,
                    registro[columna]
                )
                for columna in columnas
            )

            if tuple(actual) != esperado:

                raise ValueError(
                    f"Registro diferente al esperado en {tabla}. "
                    "Limpieza cancelada."
                )

            existentes[tabla].append(registro)

    return existentes


# elimina los registros en orden inverso
def eliminar_registros_sql(cursor, existentes):

    resumen = {}

    for tabla in reversed(
        tuple(cargar_postgresql.TABLAS)
    ):

        cantidad = 0

        for registro in existentes[tabla]:

            condiciones, parametros = construir_condicion(
                tabla,
                registro
            )

            consulta = sql.SQL(
                "DELETE FROM {}.{} WHERE {}"
            ).format(
                sql.Identifier("yah"),
                sql.Identifier(tabla),
                condiciones
            )

            cursor.execute(
                consulta,
                parametros
            )

            cantidad += cursor.rowcount

        resumen[tabla] = cantidad

    return resumen


# verifica los documentos existentes en MongoDB
def verificar_documentos_mongo(base_datos, datos):

    existentes = {}

    for coleccion in cargar_mongodb.COLECCIONES:

        existentes[coleccion] = []

        for documento in datos[coleccion]:

            actual = base_datos[coleccion].find_one(
                {
                    "_id": documento["_id"]
                }
            )

            # permite recuperar cargas incompletas
            if actual is None:

                continue

            # comprueba los valores y tipos BSON
            if BSON.encode(actual) != BSON.encode(documento):

                raise ValueError(
                    f"Documento diferente al esperado en {coleccion}. "
                    "Limpieza cancelada."
                )

            existentes[coleccion].append(documento)

    return existentes


# elimina exclusivamente los documentos verificados
def eliminar_documentos_mongo(base_datos, existentes):

    resumen = {}

    for coleccion in reversed(
        cargar_mongodb.COLECCIONES
    ):

        cantidad = 0

        for documento in existentes[coleccion]:

            # verifica nuevamente el documento al eliminarlo
            resultado = base_datos[coleccion].delete_one(
                {
                    "_id": documento["_id"],
                    "$expr": {
                        "$eq": [
                            "$$ROOT",
                            {"$literal": documento}
                        ]
                    }
                }
            )

            if resultado.deleted_count != 1:

                raise RuntimeError(
                    "El documento cambio durante la limpieza. "
                    "Verifica el estado antes de continuar."
                )

            cantidad += resultado.deleted_count

        resumen[coleccion] = cantidad

    return resumen


# coordina la limpieza de las bases de prueba
def limpiar_datos(
    usuarios=20,
    videojuegos=3,
    partidas=60,
    semilla=42,
    confirmar=False
):

    datos = preparar_limpieza(
        usuarios,
        videojuegos,
        partidas,
        semilla
    )

    with cargar_mongodb.obtener_cliente_prueba() as cliente:

        base_datos = cliente[
            cargar_mongodb.BASE_PRUEBA
        ]

        cargar_mongodb.verificar_destino(
            base_datos
        )

        existentes_mongo = verificar_documentos_mongo(
            base_datos,
            datos["mongodb"]
        )

        with cargar_postgresql.obtener_conexion_prueba() as conexion:

            with conexion.cursor() as cursor:

                cargar_postgresql.verificar_destino(
                    cursor
                )

                existentes_sql = verificar_registros_sql(
                    cursor,
                    datos["postgresql"]
                )

                # si no existe confirmacion, solo consulta
                if confirmar is not True:

                    return generador.obtener_resumen(
                        {
                            "postgresql": existentes_sql,
                            "mongodb": existentes_mongo
                        }
                    )

                # elimina PostgreSQL dentro de una transaccion
                resumen_sql = eliminar_registros_sql(
                    cursor,
                    existentes_sql
                )

        # PostgreSQL debe confirmar antes de eliminar MongoDB
        resumen_mongo = eliminar_documentos_mongo(
            base_datos,
            existentes_mongo
        )

    return {
        "postgresql": resumen_sql,
        "mongodb": resumen_mongo
    }
