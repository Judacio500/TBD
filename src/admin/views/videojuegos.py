
import streamlit as st
import psycopg

from pymongo.errors import PyMongoError

from database.config import (
    PostgreSQLConfig,
    MongoDBConfig
)

from services import videojuegos as servicio


# permite consultar los videojuegos registrados
def consultar_videojuegos(disponible):

    st.subheader("Videojuegos registrados")

    with st.form("formulario_consultar_videojuegos"):

        nombre = st.text_input(
            "Nombre del videojuego (opcional)"
        )

        estado = st.selectbox(
            "Estado del videojuego",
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

                st.info(
                    "No se encontraron videojuegos."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible consultar los videojuegos."
            )


# permite registrar un videojuego
def crear_videojuego(disponible):

    st.subheader("Registrar videojuego")

    with st.form("formulario_crear_videojuego"):

        nombre = st.text_input(
            "Nombre del videojuego"
        )

        descripcion = st.text_area(
            "Descripcion del videojuego",
            height=150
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

            st.write(
                "Identificador del videojuego:"
            )

            st.code(str(identificador))

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible registrar el videojuego."
            )


# permite modificar un videojuego
def modificar_videojuego(disponible):

    st.subheader("Modificar videojuego")

    with st.form("formulario_modificar_videojuego"):

        game_id = st.text_input(
            "Identificador del videojuego"
        )

        nombre = st.text_input(
            "Nuevo nombre del videojuego"
        )

        descripcion = st.text_area(
            "Nueva descripcion",
            height=150
        )

        activo = st.checkbox(
            "Videojuego activo"
        )

        modificar = st.form_submit_button(
            "Guardar cambios",
            disabled=not disponible
        )

    if modificar:

        try:

            resultado = servicio.modificar_videojuego(
                game_id,
                nombre,
                descripcion,
                activo
            )

            if resultado:

                st.success(
                    "Videojuego modificado correctamente."
                )

            else:

                st.warning(
                    "No se encontro el videojuego."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible modificar el videojuego."
            )


# permite desactivar un videojuego
def desactivar_videojuego(disponible):

    st.subheader("Desactivar videojuego")

    st.info(
        "Desactivar un videojuego permite conservar "
        "sus versiones y su historial de partidas."
    )

    with st.form("formulario_desactivar_videojuego"):

        game_id = st.text_input(
            "Identificador del videojuego",
            key="desactivar_game_id"
        )

        confirmar = st.checkbox(
            "Confirmar desactivacion"
        )

        desactivar = st.form_submit_button(
            "Desactivar videojuego",
            disabled=not disponible
        )

    if desactivar:

        if not confirmar:

            st.warning(
                "Debes confirmar la desactivacion."
            )

            return

        try:

            resultado = servicio.desactivar_videojuego(
                game_id
            )

            if resultado:

                st.success(
                    "Videojuego desactivado correctamente."
                )

            else:

                st.warning(
                    "No se encontro el videojuego."
                )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible desactivar el videojuego."
            )


# permite eliminar un videojuego sin referencias
def mostrar_eliminacion_videojuego():

    st.subheader("Eliminar videojuego")

    disponible = (
        PostgreSQLConfig.esta_configurado()
        and MongoDBConfig.esta_configurado()
    )

    st.warning(
        "Solo se pueden eliminar videojuegos inactivos "
        "que no tengan versiones, salas ni mundos asociados."
    )

    if not disponible:

        st.info(
            "Se requiere configurar PostgreSQL y MongoDB "
            "para realizar esta operacion."
        )

    with st.form("formulario_eliminar_videojuego"):

        game_id = st.text_input(
            "Identificador del videojuego",
            key="eliminar_game_id"
        )

        confirmar = st.checkbox(
            "Confirmar eliminacion definitiva del videojuego"
        )

        eliminar = st.form_submit_button(
            "Eliminar videojuego",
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

                resultado = servicio.eliminar_videojuego(
                    game_id
                )

            if resultado:

                st.success(
                    "Videojuego eliminado correctamente."
                )

            else:

                st.warning(
                    "No se encontro el videojuego."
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
                "Consulta el estado del videojuego "
                "antes de reintentar."
            )


# muestra las opciones de desactivacion y eliminacion
def administrar_estado(disponible):

    desactivar_videojuego(disponible)

    st.divider()

    mostrar_eliminacion_videojuego()


# muestra la interfaz principal de videojuegos
def mostrar_videojuegos():

    st.title("Administracion de videojuegos")

    st.caption(
        "Gestion del catalogo de videojuegos de YAH Platform"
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
            "La eliminacion definitiva esta deshabilitada."
        )

    st.divider()

    consultar, crear, modificar, eliminar = st.tabs(
        [
            "Consultar",
            "Crear videojuego",
            "Modificar",
            "Desactivar o eliminar"
        ]
    )

    with consultar:

        consultar_videojuegos(disponible_pg)

    with crear:

        crear_videojuego(disponible_pg)

    with modificar:

        modificar_videojuego(disponible_pg)

    with eliminar:

        administrar_estado(disponible_pg)
