
import json
import streamlit as st
import psycopg

from pymongo.errors import PyMongoError
from services.publicacion import prevalidar_publicacion

from database.config import (
    PostgreSQLConfig,
    MongoDBConfig
)

from services import versiones as servicio


# permite consultar las versiones registradas
def consultar_versiones(disponible):

    st.subheader("Versiones registradas")

    with st.form("formulario_consultar_versiones"):

        game_id = st.text_input(
            "Identificador del videojuego (opcional)"
        )

        estado = st.selectbox(
            "Estado de la version",
            [
                "Todos",
                "draft",
                "published",
                "retired"
            ]
        )

        buscar = st.form_submit_button(
            "Buscar versiones",
            disabled=not disponible
        )

    if buscar:

        try:

            versiones = servicio.listar_versiones(
                game_id,
                estado
            )

            if versiones:

                registros = [
                    {
                        "game_id": str(version["game_id"]),
                        "videojuego": version["name"],
                        "game_version": version["game_version"],
                        "world_id": str(version["world_id"]),
                        "status": version["status"],
                        "created_at": version["created_at"]
                    }
                    for version in versiones
                ]

                st.dataframe(
                    registros,
                    hide_index=True
                )

                st.caption(
                    f"Versiones encontradas: {len(registros)}"
                )

                # muestra el manifest de cada version
                for version in versiones:

                    with st.expander(
                        f'{version["name"]} - '
                        f'{version["game_version"]} - '
                        f'{version["game_id"]}'
                    ):

                        st.code(
                            json.dumps(
                                version["manifest"],
                                indent=4,
                                ensure_ascii=False
                            ),
                            language="json"
                        )

            else:

                st.info(
                    "No se encontraron versiones."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible consultar las versiones."
            )


# permite crear una version en borrador
def crear_version(disponible):

    st.subheader("Crear version")

    st.info(
        "Las nuevas versiones se registran "
        "inicialmente como borradores."
    )

    with st.form("formulario_crear_version"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Numero de version",
            placeholder="1.0.0"
        )

        world_id = st.text_input(
            "Identificador del mundo"
        )

        manifest = st.text_area(
            "Manifest del videojuego (JSON)",
            height=350
        )

        registrar = st.form_submit_button(
            "Registrar version",
            disabled=not disponible
        )

    if registrar:

        try:

            resultado = servicio.crear_version(
                game_id,
                game_version,
                world_id,
                manifest
            )

            if resultado:

                st.success(
                    "Version registrada correctamente."
                )

            else:

                st.warning(
                    "No se pudo registrar la version."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible registrar la version."
            )


# permite modificar una version en borrador
def modificar_version(disponible):

    st.subheader("Modificar version")

    st.warning(
        "Solo se pueden modificar las versiones "
        "que se encuentran en estado draft."
    )

    with st.form("formulario_modificar_version"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Numero de version",
            placeholder="1.0.0"
        )

        manifest = st.text_area(
            "Nuevo manifest (JSON)",
            height=350
        )

        modificar = st.form_submit_button(
            "Guardar cambios",
            disabled=not disponible
        )

    if modificar:

        try:

            resultado = servicio.modificar_version(
                game_id,
                game_version,
                manifest
            )

            if resultado:

                st.success(
                    "Version modificada correctamente."
                )

            else:

                st.warning(
                    "No se encontro la version indicada."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible modificar la version."
            )


# permite retirar una version publicada
def retirar_version(disponible):

    st.subheader("Retirar version")

    st.info(
        "Retirar una version conserva su informacion "
        "y el historial de partidas."
    )

    with st.form("formulario_retirar_version"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Numero de version",
            placeholder="1.0.0"
        )

        confirmar = st.checkbox(
            "Confirmar retiro de la version"
        )

        retirar = st.form_submit_button(
            "Retirar version",
            disabled=not disponible
        )

    if retirar:

        if not confirmar:

            st.warning(
                "Debes confirmar el retiro."
            )

            return

        try:

            resultado = servicio.retirar_version(
                game_id,
                game_version
            )

            if resultado:

                st.success(
                    "Version retirada correctamente."
                )

            else:

                st.warning(
                    "La version no existe "
                    "o no se encuentra publicada."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible retirar la version."
            )


# permite eliminar una version en borrador
def mostrar_eliminacion_version():

    st.subheader("Eliminar version")

    disponible = (
        PostgreSQLConfig.esta_configurado()
        and MongoDBConfig.esta_configurado()
    )

    st.warning(
        "Solo se pueden eliminar versiones en borrador "
        "que no tengan mundos ni salas asociados."
    )

    if not disponible:

        st.info(
            "Se requiere configurar PostgreSQL y MongoDB "
            "para realizar esta operacion."
        )

    with st.form("formulario_eliminar_version"):

        game_id = st.text_input(
            "Identificador del videojuego",
            key="eliminar_version_game_id"
        )

        game_version = st.text_input(
            "Numero de version",
            placeholder="1.0.0",
            key="eliminar_version_numero"
        )

        confirmar = st.checkbox(
            "Confirmar eliminacion definitiva de la version",
            key="confirmar_eliminar_version"
        )

        eliminar = st.form_submit_button(
            "Eliminar borrador",
            disabled=not disponible
        )

    if eliminar:

        if not confirmar:

            st.warning(
                "Debes confirmar la eliminacion."
            )

            return

        try:

            with st.spinner("Verificando referencias..."):

                resultado = servicio.eliminar_version(
                    game_id,
                    game_version
                )

            if resultado:

                st.success(
                    "Version eliminada correctamente."
                )

            else:

                st.warning(
                    "No se encontro la version indicada."
                )

        except ValueError as error:

            st.error(str(error))

        except (
            psycopg.Error,
            PyMongoError,
            RuntimeError
        ):

            st.error(
                "No fue posible confirmar la eliminacion. "
                "Consulta el estado de la version "
                "antes de reintentar."
            )



# permite validar un paquete antes de publicarlo
def mostrar_validacion_publicacion():

    st.subheader("Validacion previa a la publicacion")

    disponible = (
        PostgreSQLConfig.esta_configurado()
        and MongoDBConfig.esta_configurado()
    )

    st.info(
        "Comprueba el manifest, el mundo asociado, "
        "los archivos del paquete y el hash SHA-256."
    )

    if not disponible:

        st.warning(
            "Se requiere configurar PostgreSQL y MongoDB."
        )

    with st.form("formulario_validar_publicacion"):

        game_id = st.text_input(
            "Identificador del videojuego",
            key="publicacion_game_id"
        )

        game_version = st.text_input(
            "Numero de version",
            placeholder="1.0.0",
            key="publicacion_game_version"
        )

        ruta_paquete = st.text_input(
            "Ruta local de la carpeta del paquete",
            key="publicacion_ruta_paquete"
        )

        st.caption(
            "Selecciona la carpeta raiz del paquete, "
            "no directamente el archivo ejecutable."
        )

        validar = st.form_submit_button(
            "Validar paquete",
            disabled=not disponible
        )

    if validar:

        try:

            with st.spinner("Validando paquete y referencias..."):

                resultado = prevalidar_publicacion(
                    game_id,
                    game_version,
                    ruta_paquete
                )

            st.success(
                "Comprobaciones preliminares correctas."
            )

            comprobaciones = {
                "Version en borrador":
                    resultado["estado_borrador"],

                "Manifest valido":
                    resultado["manifest_valido"],

                "Mundo encontrado":
                    resultado["mundo_encontrado"],

                "Referencias correctas":
                    resultado["referencias_correctas"],

                "Estructura de escena valida":
                    resultado["estructura_escena_valida"],

                "Ejecutable encontrado":
                    resultado["ejecutable_encontrado"],

                "Carpeta de recursos encontrada":
                    resultado["recursos_encontrados"],

                "Hash SHA-256 correcto":
                    resultado["hash_correcto"]
            }

            registros = [
                {
                    "Comprobacion": nombre,
                    "Estado": (
                        "Correcto" if estado else "Incorrecto"
                    )
                }
                for nombre, estado in comprobaciones.items()
            ]

            st.dataframe(
                registros,
                hide_index=True
            )

            st.markdown("**Identificadores verificados**")

            st.write(
                "Game ID:",
                resultado["game_id"]
            )

            st.write(
                "Version:",
                resultado["game_version"]
            )

            st.write(
                "World ID:",
                resultado["world_id"]
            )

            st.warning(
                "Todavia falta validar la escena con el "
                "motor YAHAIRA y comprobar la aprobacion "
                "del paquete por parte del servidor."
            )

        except ValueError as error:

            st.error(str(error))

        except (
            psycopg.Error,
            PyMongoError,
            RuntimeError,
            OSError
        ):

            st.error(
                "No fue posible completar la validacion."
            )



# administra los cambios de estado de las versiones
def administrar_estado(disponible):

    st.subheader("Publicar version")

    st.warning(
        "La publicacion permanece deshabilitada hasta "
        "verificar el mundo, el manifest y la compatibilidad "
        "del paquete con el motor del videojuego."
    )

    st.button(
        "Publicar version",
        disabled=True
    )

    st.divider()

    retirar_version(disponible)

    st.divider()

    mostrar_eliminacion_version()


# muestra la interfaz principal de versiones
def mostrar_versiones():

    st.title("Administracion de versiones")

    st.caption(
        "Gestion de versiones y paquetes de videojuegos"
    )

    disponible_pg = PostgreSQLConfig.esta_configurado()

    disponible_mg = MongoDBConfig.esta_configurado()

    if not disponible_pg:

        st.warning(
            "Configuracion de PostgreSQL pendiente."
        )

    if not disponible_mg:

        st.warning(
            "Configuracion de MongoDB pendiente. "
            "La eliminacion de versiones esta deshabilitada."
        )

    st.divider()

    consultar, crear, modificar, estado = st.tabs(
        [
            "Consultar",
            "Crear version",
            "Modificar",
            "Publicar o retirar"
        ]
    )

    with consultar:

        consultar_versiones(disponible_pg)

    with crear:

        crear_version(disponible_pg)

    with modificar:

        modificar_version(disponible_pg)

    with estado:

        administrar_estado(disponible_pg)
