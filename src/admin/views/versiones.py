import json
import streamlit as st
import psycopg

from database.config import PostgreSQLConfig
from services import versiones as servicio


# permite consultar las versiones registradas
def consultar_versiones(disponible):

    st.subheader("Versiones registradas")

    with st.form("formulario_consultar_versiones"):

        columna1, columna2 = st.columns(2)

        with columna1:

            game_id = st.text_input(
                "Identificador del videojuego (opcional)"
            )

        with columna2:

            estado = st.selectbox(
                "Estado de la version",
                ["Todos", "draft", "published", "retired"]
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
                        "name": version["name"],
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

                st.info("No se encontraron versiones.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible consultar las versiones.")


# permite crear una nueva version en borrador
def crear_version(disponible):

    st.subheader("Crear nueva version")

    with st.form("formulario_crear_version"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Version del videojuego",
            placeholder="1.0.0"
        )

        world_id = st.text_input(
            "Identificador del mundo"
        )

        manifest = st.text_area(
            "Manifest del videojuego (JSON)",
            height=300
        )

        st.caption("Estado inicial: draft (borrador)")

        registrar = st.form_submit_button(
            "Crear version",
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
                    "Version registrada correctamente "
                    "como borrador."
                )

            else:

                st.warning("No se registro la version.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible registrar la version.")


# permite modificar una version en estado borrador
def modificar_version(disponible):

    st.subheader("Modificar version")

    st.warning(
        "Solamente se pueden modificar versiones "
        "en estado borrador."
    )

    with st.form("formulario_modificar_version"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Version que deseas modificar"
        )

        manifest = st.text_area(
            "Nuevo manifest (JSON)",
            height=300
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

                st.warning("La version no existe.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible modificar la version.")


# permite administrar el estado de una version
def administrar_estado(disponible):

    st.subheader("Administrar estado de la version")

    st.info(
        "Solo puede existir una version publicada "
        "por videojuego."
    )

    st.warning(
        "La publicacion y eliminacion definitiva "
        "permaneceran deshabilitadas hasta implementar "
        "las comprobaciones con MongoDB."
    )

    with st.form("formulario_retirar_version"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Version del videojuego"
        )

        confirmar = st.checkbox(
            "Confirmar retiro de la version"
        )

        retirar = st.form_submit_button(
            "Retirar version publicada",
            disabled=not disponible
        )

    if retirar:

        if not confirmar:

            st.warning("Debes confirmar la operacion.")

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
                    "La version no existe o no se "
                    "encuentra publicada."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible retirar la version.")

    columna1, columna2 = st.columns(2)

    with columna1:

        st.button(
            "Publicar borrador",
            disabled=True
        )

    with columna2:

        st.button(
            "Eliminar borrador",
            disabled=True
        )


# muestra la interfaz principal de versiones
def mostrar_versiones():

    st.title("Administracion de versiones")

    st.caption(
        "Gestion de versiones y configuraciones de videojuegos"
    )

    # comprueba la configuracion de PostgreSQL
    disponible = PostgreSQLConfig.esta_configurado()

    if not disponible:

        st.warning(
            "Configuracion de PostgreSQL pendiente. "
            "Las operaciones estan deshabilitadas."
        )

    else:

        st.info(
            "Configuracion disponible. Las operaciones "
            "habilitadas se ejecutaran sobre PostgreSQL."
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

        consultar_versiones(disponible)

    with crear:

        crear_version(disponible)

    with modificar:

        modificar_version(disponible)

    with estado:

        administrar_estado(disponible)
