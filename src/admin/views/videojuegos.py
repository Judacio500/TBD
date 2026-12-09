import streamlit as st
import psycopg

from database.config import PostgreSQLConfig
from services import videojuegos as servicio


# permite consultar los videojuegos registrados
def consultar_videojuegos(disponible):

    st.subheader("Videojuegos registrados")

    with st.form("formulario_consultar_videojuegos"):

        columna1, columna2 = st.columns(2)

        with columna1:
            nombre = st.text_input(
                "Buscar por nombre del videojuego"
            )

        with columna2:
            estado = st.selectbox(
                "Estado",
                ["Todos", "Activos", "Inactivos"]
            )

        buscar = st.form_submit_button(
            "Buscar videojuegos",
            disabled=not disponible
        )

    if buscar:

        try:

            videojuegos = servicio.listar_videojuegos(
                nombre,
                estado
            )

            if videojuegos:

                registros = [
                    {
                        "game_id": str(juego["game_id"]),
                        "name": juego["name"],
                        "description": juego["description"],
                        "active": juego["active"],
                        "created_at": juego["created_at"]
                    }
                    for juego in videojuegos
                ]

                st.dataframe(
                    registros,
                    hide_index=True
                )

                st.caption(
                    f"Videojuegos encontrados: {len(registros)}"
                )

            else:

                st.info("No se encontraron videojuegos.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible consultar los videojuegos.")


# permite registrar un nuevo videojuego
def crear_videojuego(disponible):

    st.subheader("Registrar videojuego")

    with st.form(
        "formulario_crear_videojuego",
        clear_on_submit=True
    ):

        nombre = st.text_input(
            "Nombre del videojuego"
        )

        descripcion = st.text_area(
            "Descripcion del videojuego"
        )

        activo = st.checkbox(
            "Videojuego activo",
            value=False
        )

        registrar = st.form_submit_button(
            "Registrar videojuego",
            disabled=not disponible
        )

    if registrar:

        try:

            identificador = servicio.crear_videojuego(
                nombre,
                descripcion,
                activo
            )

            st.success(
                "Videojuego registrado correctamente."
            )

            st.write("Identificador del videojuego:")

            st.code(identificador)

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible registrar el videojuego.")


# permite modificar los datos de un videojuego
def modificar_videojuego(disponible):

    st.subheader("Modificar videojuego")

    st.caption(
        "Consulta primero los datos actuales del videojuego. "
        "Todos los campos reemplazaran los valores anteriores."
    )

    with st.form("formulario_modificar_videojuego"):

        identificador = st.text_input(
            "Identificador del videojuego"
        )

        nombre = st.text_input(
            "Nuevo nombre del videojuego"
        )

        descripcion = st.text_area(
            "Nueva descripcion del videojuego"
        )

        activo = st.checkbox(
            "Videojuego activo",
            value=True
        )

        modificar = st.form_submit_button(
            "Guardar cambios",
            disabled=not disponible
        )

    if modificar:

        try:

            resultado = servicio.modificar_videojuego(
                identificador,
                nombre,
                descripcion,
                activo
            )

            if resultado:

                st.success(
                    "Videojuego modificado correctamente."
                )

            else:

                st.warning("El videojuego no existe.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible modificar el videojuego.")


# permite desactivar un videojuego
def eliminar_videojuego(disponible):

    st.subheader("Eliminar o desactivar videojuego")

    st.warning(
        "No se deben eliminar videojuegos con versiones, "
        "mundos o partidas asociados."
    )

    st.info(
        "La eliminacion definitiva permanecera deshabilitada "
        "hasta verificar las referencias en MongoDB."
    )

    with st.form("formulario_desactivar_videojuego"):

        identificador = st.text_input(
            "Identificador del videojuego"
        )

        confirmar = st.checkbox(
            "Confirmar desactivacion"
        )

        ejecutar = st.form_submit_button(
            "Desactivar videojuego",
            disabled=not disponible
        )

    if ejecutar:

        if not confirmar:

            st.warning("Debes confirmar la operacion.")

            return

        try:

            resultado = servicio.desactivar_videojuego(
                identificador
            )

            if resultado:

                st.success(
                    "Videojuego desactivado correctamente."
                )

            else:

                st.warning("El videojuego no existe.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible desactivar el videojuego.")

    st.button(
        "Eliminar definitivamente",
        disabled=True
    )


# muestra la interfaz principal de videojuegos
def mostrar_videojuegos():

    st.title("Administracion de videojuegos")

    st.caption(
        "Gestion del catalogo de YAH Platform"
    )

    # comprueba la configuracion de PostgreSQL
    disponible = PostgreSQLConfig.esta_configurado()

    if not disponible:

        st.warning(
            "Configuracion de PostgreSQL pendiente. "
            "Las operaciones CRUD estan deshabilitadas."
        )

    else:

        st.info(
            "Configuracion disponible. Las operaciones "
            "habilitadas se ejecutaran sobre PostgreSQL."
        )

    st.divider()

    consultar, crear, modificar, eliminar = st.tabs(
        [
            "Consultar",
            "Crear",
            "Modificar",
            "Eliminar o desactivar"
        ]
    )

    with consultar:
        consultar_videojuegos(disponible)

    with crear:
        crear_videojuego(disponible)

    with modificar:
        modificar_videojuego(disponible)

    with eliminar:
        eliminar_videojuego(disponible)
