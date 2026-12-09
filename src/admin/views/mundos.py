import json
import streamlit as st
import psycopg

from pymongo.errors import PyMongoError

from database.config import (
    PostgreSQLConfig,
    MongoDBConfig
)

from services import mundos as servicio


# permite consultar los mundos registrados
def consultar_mundos(disponible):

    st.subheader("Mundos registrados")

    with st.form("formulario_consultar_mundos"):

        columna1, columna2 = st.columns(2)

        with columna1:

            game_id = st.text_input(
                "Identificador del videojuego (opcional)"
            )

        with columna2:

            game_version = st.text_input(
                "Version del videojuego (opcional)"
            )

        buscar = st.form_submit_button(
            "Buscar mundos",
            disabled=not disponible
        )

    if buscar:

        try:

            mundos = servicio.listar_mundos(
                game_id,
                game_version
            )

            if mundos:

                registros = [
                    {
                        "world_id": mundo["_id"],
                        "game_id": mundo["game_id"],
                        "game_version": mundo["game_version"],
                        "created_at": mundo["created_at"]
                    }
                    for mundo in mundos
                ]

                st.dataframe(
                    registros,
                    hide_index=True
                )

                st.caption(
                    f"Mundos mostrados: {len(registros)}"
                )

                st.caption(
                    "El listado muestra un maximo de 200 mundos."
                )

                # muestra la escena de cada mundo
                for mundo in mundos:

                    with st.expander(
                        f'Mundo: {mundo["_id"]}'
                    ):

                        st.code(
                            json.dumps(
                                mundo["scene"],
                                indent=4,
                                ensure_ascii=False
                            ),
                            language="json"
                        )

            else:

                st.info("No se encontraron mundos.")

        except ValueError as error:

            st.error(str(error))

        except (PyMongoError, RuntimeError):

            st.error("No fue posible consultar los mundos.")


# permite registrar un nuevo mundo
def crear_mundo(disponible):

    st.subheader("Crear mundo")

    st.info(
        "Primero debes registrar una version en borrador "
        "dentro de PostgreSQL."
    )

    with st.form("formulario_crear_mundo"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        game_version = st.text_input(
            "Version del videojuego",
            placeholder="1.0.0"
        )

        escena = st.text_area(
            "Escena inicial (JSON)",
            height=300
        )

        registrar = st.form_submit_button(
            "Registrar mundo",
            disabled=not disponible
        )

    if registrar:

        try:

            identificador = servicio.crear_mundo(
                game_id,
                game_version,
                escena
            )

            st.success("Mundo registrado correctamente.")

            st.write("Identificador del mundo:")

            st.code(identificador)

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, PyMongoError, RuntimeError):

            st.error(
                "No fue posible confirmar el registro. "
                "Consulta el estado del mundo antes de reintentar."
            )


# permite modificar la escena de un mundo
def modificar_mundo(disponible):

    st.subheader("Modificar mundo")

    st.warning(
        "Solamente se pueden modificar mundos asociados "
        "a versiones en borrador y sin historial."
    )

    with st.form("formulario_modificar_mundo"):

        world_id = st.text_input(
            "Identificador del mundo"
        )

        escena = st.text_area(
            "Nueva escena (JSON)",
            height=300
        )

        modificar = st.form_submit_button(
            "Guardar cambios",
            disabled=not disponible
        )

    if modificar:

        try:

            resultado = servicio.modificar_mundo(
                world_id,
                escena
            )

            if resultado:

                st.success(
                    "Mundo modificado correctamente."
                )

            else:

                st.warning(
                    "No se encontro el mundo asociado."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, PyMongoError, RuntimeError):

            st.error(
                "No fue posible confirmar la modificacion. "
                "Consulta el mundo antes de reintentar."
            )


# permite eliminar un mundo en borrador
def eliminar_mundo(disponible):

    st.subheader("Eliminar mundo")

    st.warning(
        "No se pueden eliminar mundos publicados, "
        "retirados o asociados al historial de partidas."
    )

    st.info(
        "Eliminar un mundo no elimina su version "
        "registrada en PostgreSQL."
    )

    with st.form("formulario_eliminar_mundo"):

        world_id = st.text_input(
            "Identificador del mundo"
        )

        confirmar = st.checkbox(
            "Confirmar eliminacion definitiva"
        )

        eliminar = st.form_submit_button(
            "Eliminar mundo",
            disabled=not disponible
        )

    if eliminar:

        if not confirmar:

            st.warning("Debes confirmar la eliminacion.")

            return

        try:

            resultado = servicio.eliminar_mundo(
                world_id
            )

            if resultado:

                st.success(
                    "Mundo eliminado correctamente."
                )

            else:

                st.warning("El mundo no existe.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, PyMongoError, RuntimeError):

            st.error(
                "No fue posible confirmar la eliminacion. "
                "Consulta el estado del mundo antes de reintentar."
            )


# muestra la interfaz principal de mundos
def mostrar_mundos():

    st.title("Administracion de mundos")

    st.caption(
        "Gestion de escenarios y plantillas de videojuegos"
    )

    # comprueba la configuracion de cada base de datos
    disponible_pg = PostgreSQLConfig.esta_configurado()

    disponible_mg = MongoDBConfig.esta_configurado()

    # las escrituras necesitan ambas bases de datos
    disponible_crud = disponible_pg and disponible_mg

    if not disponible_mg:

        st.warning(
            "Configuracion de MongoDB pendiente. "
            "Las consultas estan deshabilitadas."
        )

    if not disponible_crud:

        st.warning(
            "Se requiere configurar PostgreSQL y MongoDB "
            "para crear, modificar o eliminar mundos."
        )

    else:

        st.info(
            "Configuracion de ambas bases de datos disponible."
        )

    st.divider()

    consultar, crear, modificar, eliminar = st.tabs(
        [
            "Consultar",
            "Crear mundo",
            "Modificar",
            "Eliminar"
        ]
    )

    with consultar:

        consultar_mundos(disponible_mg)

    with crear:

        crear_mundo(disponible_crud)

    with modificar:

        modificar_mundo(disponible_crud)

    with eliminar:

        eliminar_mundo(disponible_crud)
