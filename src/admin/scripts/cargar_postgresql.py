import os
import secrets
import psycopg

from pathlib import Path
from uuid import UUID
from dotenv import load_dotenv
from psycopg import sql
from psycopg.types.json import Jsonb

from services.seguridad import generar_hash


# carga las variables de entorno
RUTA_ENV = Path(__file__).resolve().parent.parent / ".env"

load_dotenv(RUTA_ENV, override=False)


# configuracion exclusiva para pruebas locales
BASE_PRUEBA = "yah_platform_test"
USUARIO_PRUEBA = "yah_test_loader"
ESQUEMA = "yah"


# columnas de las tablas en orden de insercion
TABLAS = {
    "users": (
        "user_id",
        "username",
        "password_hash",
        "role",
        "active",
        "created_at"
    ),

    "games": (
        "game_id",
        "name",
        "description",
        "active",
        "created_at"
    ),

    "game_versions": (
        "game_id",
        "game_version",
        "world_id",
        "manifest",
        "status",
        "created_at"
    ),

    "sessions": (
        "session_id",
        "user_id",
        "started_at",
        "ended_at",
        "status"
    ),

    "rooms": (
        "room_id",
        "game_id",
        "game_version",
        "status",
        "created_at",
        "closed_at",
        "max_players"
    ),

    "matches": (
        "match_id",
        "room_id",
        "started_at",
        "ended_at",
        "status"
    ),

    "match_players": (
        "match_id",
        "user_id",
        "joined_at",
        "left_at",
        "score"
    )
}


# comprueba si existe una contrasena de prueba
def esta_configurado():

    contrasena = os.getenv(
        "YAH_TEST_POSTGRES_PASSWORD",
        ""
    )

    return bool(contrasena)


# establece una conexion exclusiva para pruebas
def obtener_conexion_prueba():

    contrasena = os.getenv(
        "YAH_TEST_POSTGRES_PASSWORD",
        ""
    )

    if not contrasena:

        raise RuntimeError(
            "Configuracion de PostgreSQL de prueba pendiente."
        )

    return psycopg.connect(
        host="127.0.0.1",
        hostaddr="127.0.0.1",
        port=5432,
        dbname=BASE_PRUEBA,
        user=USUARIO_PRUEBA,
        password=contrasena,
        connect_timeout=5,
        sslmode="prefer"
    )


# verifica que la conexion corresponda a la base de prueba
def verificar_destino(cursor):

    cursor.execute("""
        SELECT
            current_database(),
            current_user,
            session_user
    """)

    base_datos, usuario, usuario_sesion = cursor.fetchone()

    if (
        base_datos != BASE_PRUEBA
        or usuario != USUARIO_PRUEBA
        or usuario_sesion != USUARIO_PRUEBA
    ):

        raise RuntimeError(
            "Operacion cancelada: destino no autorizado."
        )


# comprueba que el conjunto contenga datos de prueba
def validar_datos(datos):

    if "postgresql" not in datos:

        raise ValueError(
            "No existe informacion de PostgreSQL."
        )

    registros = datos["postgresql"]

    for tabla in TABLAS:

        if tabla not in registros:

            raise ValueError(
                f"Faltan los registros de {tabla}."
            )

        if not isinstance(registros[tabla], list):

            raise ValueError(
                f"Los registros de {tabla} no son validos."
            )

    # los usuarios sinteticos deben estar inactivos
    for usuario in registros["users"]:

        if (
            not usuario["username"].startswith("sint_")
            or usuario["active"] is not False
            or usuario["role"] != "player"
        ):

            raise ValueError(
                "Se encontro un usuario no autorizado."
            )

    # los videojuegos sinteticos deben estar inactivos
    for videojuego in registros["games"]:

        if (
            not videojuego["name"].startswith(
                "Videojuego sintetico "
            )
            or videojuego["active"] is not False
        ):

            raise ValueError(
                "Se encontro un videojuego no autorizado."
            )

    # las versiones sinteticas deben estar retiradas
    for version in registros["game_versions"]:

        if version["status"] != "retired":

            raise ValueError(
                "Las versiones sinteticas deben estar retiradas."
            )

    return registros


# prepara los valores antes de insertarlos
def preparar_fila(tabla, registro):

    valores = []

    for columna in TABLAS[tabla]:

        # genera una contrasena aleatoria exclusiva de prueba
        if columna == "password_hash":

            contrasena = secrets.token_urlsafe(32)

            valor = generar_hash(contrasena)

        # convierte el manifest a JSONB
        elif columna == "manifest":

            valor = Jsonb(registro[columna])

        # convierte los identificadores a UUID
        elif columna.endswith("_id"):

            valor = UUID(registro[columna])

        else:

            valor = registro[columna]

        valores.append(valor)

    return tuple(valores)


# inserta los registros de una tabla
def insertar_registros(cursor, tabla, registros):

    if not registros:

        return 0

    columnas = TABLAS[tabla]

    consulta = sql.SQL(
        "INSERT INTO {}.{} ({}) VALUES ({})"
    ).format(
        sql.Identifier(ESQUEMA),
        sql.Identifier(tabla),
        sql.SQL(", ").join(
            sql.Identifier(columna)
            for columna in columnas
        ),
        sql.SQL(", ").join(
            sql.Placeholder()
            for columna in columnas
        )
    )

    filas = [
        preparar_fila(tabla, registro)
        for registro in registros
    ]

    cursor.executemany(
        consulta,
        filas
    )

    return len(filas)


# carga los datos sinteticos en una transaccion
def cargar_datos(datos):

    registros = validar_datos(datos)

    resumen = {}

    # confirma la transaccion al finalizar correctamente
    # revierte la transaccion si ocurre una excepcion
    with obtener_conexion_prueba() as conexion:

        with conexion.cursor() as cursor:

            verificar_destino(cursor)

            # inserta respetando las claves foraneas
            for tabla in TABLAS:

                cantidad = insertar_registros(
                    cursor,
                    tabla,
                    registros[tabla]
                )

                resumen[tabla] = cantidad

    return resumen
