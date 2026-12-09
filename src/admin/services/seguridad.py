import hashlib
import secrets
import hmac
import re

from services.validaciones import validar_contrasena


# parametros establecidos en el contrato C07
ALGORITMO = "pbkdf2_sha256"
ITERACIONES = 600000
LONGITUD_SALT = 16
LONGITUD_HASH = 32


# genera un hash seguro para almacenar la contrasena
def generar_hash(contrasena):

    contrasena = validar_contrasena(contrasena)

    # genera un salt aleatorio
    salt = secrets.token_bytes(LONGITUD_SALT)

    # genera el hash utilizando PBKDF2
    hash_generado = hashlib.pbkdf2_hmac(
        "sha256",
        contrasena.encode("utf-8"),
        salt,
        ITERACIONES,
        dklen=LONGITUD_HASH
    )

    # construye el formato establecido en el contrato
    return (
        f"{ALGORITMO}$"
        f"{ITERACIONES}$"
        f"{salt.hex()}$"
        f"{hash_generado.hex()}"
    )


# verifica una contrasena contra un hash almacenado
def verificar_contrasena(contrasena, hash_almacenado):

    try:

        contrasena = validar_contrasena(contrasena)

        algoritmo, iteraciones, salt_hex, hash_hex = (
            hash_almacenado.split("$")
        )

        # comprueba los parametros del algoritmo
        if algoritmo != ALGORITMO:
            return False

        if iteraciones != str(ITERACIONES):
            return False

        # comprueba el formato hexadecimal
        if not re.fullmatch(r"[0-9a-f]{32}", salt_hex):
            return False

        if not re.fullmatch(r"[0-9a-f]{64}", hash_hex):
            return False

        salt = bytes.fromhex(salt_hex)

        hash_original = bytes.fromhex(hash_hex)

        # genera nuevamente el hash
        hash_calculado = hashlib.pbkdf2_hmac(
            "sha256",
            contrasena.encode("utf-8"),
            salt,
            ITERACIONES,
            dklen=LONGITUD_HASH
        )

        # realiza una comparacion segura
        return hmac.compare_digest(
            hash_original,
            hash_calculado
        )

    except (ValueError, TypeError, AttributeError):

        return False
