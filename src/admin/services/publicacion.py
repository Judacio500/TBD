import json
import hashlib

from pathlib import Path

from services.validaciones import (
    validar_uuid,
    validar_texto,
    validar_escena
)

from services.versiones import (
    obtener_version,
    validar_manifest,
    validar_ruta
)

from services.mundos import obtener_mundo


# calcula el hash SHA-256 de un archivo
def calcular_sha256(ruta_archivo):

    hash_archivo = hashlib.sha256()

    with open(ruta_archivo, "rb") as archivo:

        while True:

            bloque = archivo.read(65536)

            if not bloque:
                break

            hash_archivo.update(bloque)

    return hash_archivo.hexdigest()


# verifica que una ruta pertenezca al paquete
def resolver_ruta(raiz, ruta_relativa):

    validar_ruta(ruta_relativa)

    try:

        ruta = (raiz / ruta_relativa).resolve(
            strict=True
        )

    except (OSError, RuntimeError, ValueError):

        raise ValueError(
            "No se encontro un recurso del paquete."
        )

    # evita acceder a archivos fuera del paquete
    if not ruta.is_relative_to(raiz):

        raise ValueError(
            "El recurso se encuentra fuera del paquete."
        )

    return ruta


# valida los archivos del paquete del videojuego
def validar_paquete(manifest, ruta_paquete):

    ruta_paquete = validar_texto(
        ruta_paquete,
        "ruta del paquete"
    )

    try:

        raiz = Path(ruta_paquete).resolve(
            strict=True
        )

    except (OSError, RuntimeError, ValueError):

        raise ValueError(
            "No existe la carpeta del paquete."
        )

    if not raiz.is_dir():

        raise ValueError(
            "La ruta del paquete debe ser una carpeta."
        )

    # obtiene el ejecutable del cliente
    ejecutable = resolver_ruta(
        raiz,
        manifest["client_entry"]
    )

    if not ejecutable.is_file():

        raise ValueError(
            "No se encontro el ejecutable del cliente."
        )

    # obtiene la carpeta de recursos
    recursos = resolver_ruta(
        raiz,
        manifest["assets_dir"]
    )

    if not recursos.is_dir():

        raise ValueError(
            "No se encontro la carpeta de recursos."
        )

    # calcula el hash real del ejecutable
    try:

        hash_real = calcular_sha256(ejecutable)

    except OSError:

        raise ValueError(
            "No fue posible leer el ejecutable."
        )

    hash_esperado = manifest["client_sha256"]

    if hash_real != hash_esperado:

        raise ValueError(
            "El hash SHA-256 del ejecutable "
            "no coincide con el manifest."
        )

    return {
        "ejecutable_encontrado": True,
        "recursos_encontrados": True,
        "hash_correcto": True,
        "sha256": hash_real
    }


# realiza las comprobaciones previas a la publicacion
def prevalidar_publicacion(
    game_id,
    game_version,
    ruta_paquete
):

    identificador = str(
        validar_uuid(game_id)
    )

    version = validar_texto(
        game_version,
        "version"
    )

    # consulta la version en PostgreSQL
    registro = obtener_version(
        identificador,
        version
    )

    if registro is None:

        raise ValueError(
            "No existe la version indicada."
        )

    if registro["status"] != "draft":

        raise ValueError(
            "Solo se pueden publicar versiones "
            "en estado borrador."
        )

    world_id = str(
        registro["world_id"]
    )

    # valida el manifest almacenado en PostgreSQL
    manifest = validar_manifest(
        json.dumps(
            registro["manifest"],
            allow_nan=False
        ),
        identificador,
        version,
        world_id
    )

    # consulta el mundo en MongoDB
    mundo = obtener_mundo(world_id)

    if mundo is None:

        raise ValueError(
            "No existe el mundo asociado a la version."
        )

    # comprueba las referencias entre ambos motores
    if (
        mundo["_id"] != world_id
        or mundo["game_id"] != identificador
        or mundo["game_version"] != version
    ):

        raise ValueError(
            "Los identificadores del mundo "
            "no coinciden con la version."
        )

    # valida la estructura JSON de la escena
    validar_escena(
        json.dumps(
            mundo["scene"],
            allow_nan=False
        )
    )

    # valida los archivos locales del paquete
    paquete = validar_paquete(
        manifest,
        ruta_paquete
    )

    # devuelve el resultado sin publicar la version
    return {
        "game_id": identificador,
        "game_version": version,
        "world_id": world_id,
        "estado_borrador": True,
        "manifest_valido": True,
        "mundo_encontrado": True,
        "referencias_correctas": True,
        "estructura_escena_valida": True,
        "ejecutable_encontrado": paquete[
            "ejecutable_encontrado"
        ],
        "recursos_encontrados": paquete[
            "recursos_encontrados"
        ],
        "hash_correcto": paquete[
            "hash_correcto"
        ],
        "validacion_motor_pendiente": True,
        "aprobacion_paquete_pendiente": True,
        "lista_para_publicar": False
    }
