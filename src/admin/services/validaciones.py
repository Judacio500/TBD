import json
import math
from uuid import UUID


# valida un identificador UUID
def validar_uuid(valor):

    try:
        identificador = UUID(valor)

    except (ValueError, TypeError, AttributeError):
        raise ValueError("El identificador UUID no es valido.")

    if identificador.version != 4 or str(identificador) != valor:
        raise ValueError("Se requiere un UUID v4 canonico.")

    return identificador


# valida y normaliza el nombre de usuario
def validar_usuario(nombre):

    if not isinstance(nombre, str):
        raise ValueError("El usuario debe ser una cadena.")

    if not 3 <= len(nombre) <= 32:
        raise ValueError(
            "El usuario debe contener entre 3 y 32 caracteres."
        )

    if not nombre.isascii() or not nombre.isprintable():
        raise ValueError(
            "El usuario debe contener caracteres ASCII imprimibles."
        )

    return nombre.lower()


# valida la contrasena sin modificar su contenido
def validar_contrasena(contrasena):

    if not isinstance(contrasena, str):
        raise ValueError("La contrasena debe ser una cadena.")

    if not 12 <= len(contrasena) <= 128:
        raise ValueError(
            "La contrasena debe contener entre 12 y 128 caracteres."
        )

    if "\x00" in contrasena:
        raise ValueError(
            "La contrasena contiene un caracter no permitido."
        )

    try:
        contrasena.encode("utf-8")

    except UnicodeEncodeError:
        raise ValueError("La contrasena no contiene Unicode valido.")

    return contrasena


# valida el rol de un usuario
def validar_rol(rol):

    if rol not in ("player", "admin"):
        raise ValueError("El rol del usuario no es valido.")

    return rol


# valida un campo de texto obligatorio
def validar_texto(valor, campo):

    if not isinstance(valor, str) or not valor.strip():
        raise ValueError(f"El campo {campo} es obligatorio.")

    if "\x00" in valor:
        raise ValueError(f"El campo {campo} contiene un caracter invalido.")

    return valor.strip()


# valida el estado de una version
def validar_estado_version(estado):

    if estado not in ("draft", "published", "retired"):
        raise ValueError("El estado de la version no es valido.")

    return estado


# evita claves duplicadas en documentos JSON
def comprobar_claves(pares):

    documento = {}

    for clave, valor in pares:

        if clave in documento:
            raise ValueError("El JSON contiene claves duplicadas.")

        documento[clave] = valor

    return documento


# rechaza constantes numericas no permitidas en JSON
def rechazar_constante(valor):

    raise ValueError("El JSON contiene un numero no permitido.")


# convierte un texto JSON en un diccionario de Python
def validar_json(texto):

    try:

        documento = json.loads(
            texto,
            object_pairs_hook=comprobar_claves,
            parse_constant=rechazar_constante
        )

    except (json.JSONDecodeError, TypeError):
        raise ValueError("El formato JSON no es valido.")

    if not isinstance(documento, dict):
        raise ValueError("El JSON debe contener un objeto.")

    return documento


# comprueba los tipos de datos de una escena
def validar_tipos_escena(valor):

    if isinstance(valor, dict):

        for clave, contenido in valor.items():

            if (
                not clave.isascii()
                or "." in clave
                or "$" in clave
                or "\x00" in clave
            ):
                raise ValueError(
                    "La escena contiene una clave no permitida."
                )

            validar_tipos_escena(contenido)

    elif isinstance(valor, list):

        for elemento in valor:
            validar_tipos_escena(elemento)

    elif isinstance(valor, bool) or valor is None:

        return

    elif isinstance(valor, int):

        if not -2147483648 <= valor <= 2147483647:
            raise ValueError("El entero excede el rango int32.")

    elif isinstance(valor, float):

        if not math.isfinite(valor):
            raise ValueError("El numero debe ser finito.")

    elif isinstance(valor, str):

        try:
            valor.encode("utf-8")

        except UnicodeEncodeError:
            raise ValueError("La escena contiene texto Unicode invalido.")

    else:

        raise ValueError("Tipo de dato no permitido.")


# valida el documento inicial de un mundo
def validar_escena(texto):

    escena = validar_json(texto)

    validar_tipos_escena(escena)

    return escena
