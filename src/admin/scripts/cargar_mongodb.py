import os

from pathlib import Path
from dotenv import load_dotenv
from pymongo import MongoClient

from services.validaciones import validar_uuid


# carga las variables de entorno
RUTA_ENV = Path(__file__).resolve().parent.parent / ".env"

load_dotenv(RUTA_ENV, override=False)


# configuracion exclusiva para pruebas locales
BASE_PRUEBA = "yah_platform_test"
USUARIO_PRUEBA = "yah_test_loader"


# colecciones que utilizara el generador
COLECCIONES = (
    "worlds",
    "snapshots",
    "game_events",
    "telemetry"
)


# comprueba si existe una contrasena de prueba
def esta_configurado():

    contrasena = os.getenv(
        "YAH_TEST_MONGO_PASSWORD",
        ""
    )

    return bool(contrasena)


# establece una conexion exclusiva de prueba
def obtener_cliente_prueba():

    contrasena = os.getenv(
        "YAH_TEST_MONGO_PASSWORD",
        ""
    )

    if not contrasena:

        raise RuntimeError(
            "Configuracion de MongoDB de prueba pendiente."
        )

    return MongoClient(
        host="127.0.0.1",
        port=27017,
        username=USUARIO_PRUEBA,
        password=contrasena,
        authSource=BASE_PRUEBA,
        directConnection=True,
        serverSelectionTimeoutMS=5000,
        connectTimeoutMS=5000,
        socketTimeoutMS=10000,
        retryWrites=False,
        w=1
    )


# verifica que el destino sea la base de prueba
def verificar_destino(base_datos):

    if base_datos.name != BASE_PRUEBA:

        raise RuntimeError(
            "Operacion cancelada: base de datos no autorizada."
        )

    estado = base_datos.command(
        "connectionStatus"
    )

    usuarios = estado["authInfo"]["authenticatedUsers"]

    usuario_esperado = {
        "user": USUARIO_PRUEBA,
        "db": BASE_PRUEBA
    }

    if usuarios != [usuario_esperado]:

        raise RuntimeError(
            "Operacion cancelada: usuario no autorizado."
        )

    # comprueba que las colecciones ya existan
    existentes = set(
        base_datos.list_collection_names()
    )

    faltantes = set(COLECCIONES) - existentes

    if faltantes:

        raise RuntimeError(
            "Faltan colecciones en la base de prueba."
        )


# valida los documentos sinteticos
def validar_datos(datos):

    if "mongodb" not in datos or "postgresql" not in datos:

        raise ValueError(
            "Falta informacion de alguno de los motores."
        )

    documentos = datos["mongodb"]

    registros_sql = datos["postgresql"]

    # comprueba las colecciones y sus identificadores
    for coleccion in COLECCIONES:

        if coleccion not in documentos:

            raise ValueError(
                f"Faltan documentos de {coleccion}."
            )

        if not isinstance(documentos[coleccion], list):

            raise ValueError(
                f"Documentos no validos en {coleccion}."
            )

        identificadores = set()

        for documento in documentos[coleccion]:

            identificador = str(
                validar_uuid(documento["_id"])
            )

            if identificador in identificadores:

                raise ValueError(
                    f"Identificador duplicado en {coleccion}."
                )

            identificadores.add(identificador)

    # obtiene las versiones de PostgreSQL
    versiones = {
        version["world_id"]: version
        for version in registros_sql["game_versions"]
    }

    # verifica la correspondencia entre mundos y versiones
    mundos = documentos["worlds"]

    if len(mundos) != len(versiones):

        raise ValueError(
            "La cantidad de mundos y versiones no coincide."
        )

    for mundo in mundos:

        version = versiones.get(mundo["_id"])

        if version is None:

            raise ValueError(
                "Existe un mundo sin version asociada."
            )

        if (
            mundo["game_id"] != version["game_id"]
            or mundo["game_version"] != version["game_version"]
            or version["status"] != "retired"
        ):

            raise ValueError(
                "La referencia del mundo no es valida."
            )

    # obtiene las salas registradas en PostgreSQL
    salas = {
        sala["room_id"]
        for sala in registros_sql["rooms"]
    }

    # comprueba las referencias de las colecciones
    for coleccion in (
        "snapshots",
        "game_events",
        "telemetry"
    ):

        for documento in documentos[coleccion]:

            if documento["room_id"] not in salas:

                raise ValueError(
                    f"Existe una sala no valida en {coleccion}."
                )

    return documentos


# comprueba que los documentos no existan previamente
def verificar_duplicados(base_datos, documentos):

    for coleccion in COLECCIONES:

        identificadores = [
            documento["_id"]
            for documento in documentos[coleccion]
        ]

        if not identificadores:

            continue

        existente = base_datos[coleccion].find_one(
            {
                "_id": {
                    "$in": identificadores
                }
            },
            {
                "_id": 1
            }
        )

        if existente is not None:

            raise ValueError(
                f"Ya existen documentos en {coleccion}. "
                "No se realizara una nueva carga."
            )


# inserta los documentos de una coleccion
def insertar_documentos(
    base_datos,
    coleccion,
    documentos
):

    if not documentos:

        return 0

    resultado = base_datos[coleccion].insert_many(
        documentos,
        ordered=True
    )

    return len(resultado.inserted_ids)


# realiza la carga de los documentos sinteticos
def cargar_datos(datos):

    documentos = validar_datos(datos)

    resumen = {}

    # abre y cierra automaticamente la conexion
    with obtener_cliente_prueba() as cliente:

        base_datos = cliente[BASE_PRUEBA]

        verificar_destino(base_datos)

        verificar_duplicados(
            base_datos,
            documentos
        )

        # inserta los documentos de cada coleccion
        for coleccion in COLECCIONES:

            cantidad = insertar_documentos(
                base_datos,
                coleccion,
                documentos[coleccion]
            )

            resumen[coleccion] = cantidad

    return resumen
