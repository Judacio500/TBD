import streamlit as st


# permite consultar los videojuegos registrados
def consultar_videojuegos():
    st.subheader("Videojuegos registrados")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.text_input("Buscar por nombre del videojuego")

    with columna2:
        st.selectbox(
            "Estado",
            ["Todos", "Activos", "Inactivos"]
        )

    st.button(
        "Buscar videojuegos",
        disabled=True
    )

    st.info("No se han consultado los videojuegos de PostgreSQL.")


# muestra el formulario para crear videojuegos
def crear_videojuego():
    st.subheader("Registrar videojuego")

    with st.form("formulario_crear_videojuego"):

        st.text_input("Nombre del videojuego")

        st.text_area("Descripcion del videojuego")

        st.checkbox(
            "Videojuego activo",
            value=False
        )

        st.form_submit_button(
            "Registrar videojuego",
            disabled=True
        )

    st.caption("Registro pendiente de conexion con PostgreSQL.")


# permite modificar los datos de un videojuego
def modificar_videojuego():
    st.subheader("Modificar videojuego")

    with st.form("formulario_modificar_videojuego"):

        st.text_input("Identificador del videojuego")

        st.text_input("Nuevo nombre del videojuego")

        st.text_area("Nueva descripcion del videojuego")

        st.checkbox(
            "Videojuego activo",
            value=True
        )

        st.form_submit_button(
            "Guardar cambios",
            disabled=True
        )

    st.caption("Modificacion pendiente de conexion con PostgreSQL.")


# permite eliminar o desactivar un videojuego
def eliminar_videojuego():
    st.subheader("Eliminar o desactivar videojuego")

    st.warning(
        "No se deben eliminar videojuegos con versiones "
        "o partidas asociadas."
    )

    with st.form("formulario_eliminar_videojuego"):

        st.text_input("Identificador del videojuego")

        st.radio(
            "Operacion",
            ["Desactivar videojuego", "Eliminar videojuego"]
        )

        st.checkbox("Confirmar operacion")

        st.form_submit_button(
            "Confirmar",
            disabled=True
        )


# muestra la interfaz de administracion de videojuegos
def mostrar_videojuegos():
    st.title("Administracion de videojuegos")

    st.caption(
        "Gestion del catalogo de YAH Platform"
    )

    st.warning(
        "Modo de desarrollo: conexion con PostgreSQL pendiente."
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
        consultar_videojuegos()

    with crear:
        crear_videojuego()

    with modificar:
        modificar_videojuego()

    with eliminar:
        eliminar_videojuego()
