import streamlit as st


# permite consultar los mundos registrados
def consultar_mundos():
    st.subheader("Mundos registrados")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.text_input("Identificador del videojuego")

    with columna2:
        st.text_input("Version del videojuego")

    st.button(
        "Buscar mundos",
        disabled=True
    )

    st.info("No se han consultado los mundos de MongoDB.")


# permite crear la plantilla inicial de un mundo
def crear_mundo():
    st.subheader("Crear mundo")

    with st.form("formulario_crear_mundo"):

        st.text_input("Identificador del videojuego")

        st.text_input(
            "Version del videojuego",
            placeholder="1.0.0"
        )

        st.text_area(
            "Escena inicial (JSON)",
            height=300,
            placeholder="{}"
        )

        st.form_submit_button(
            "Registrar mundo",
            disabled=True
        )

    st.caption("Registro pendiente de conexion con MongoDB.")


# permite modificar la escena de un mundo
def modificar_mundo():
    st.subheader("Modificar mundo")

    st.warning(
        "Solamente se pueden modificar los mundos "
        "asociados a versiones en estado borrador."
    )

    with st.form("formulario_modificar_mundo"):

        st.text_input("Identificador del mundo")

        st.text_area(
            "Nueva escena (JSON)",
            height=300
        )

        st.form_submit_button(
            "Guardar cambios",
            disabled=True
        )


# permite eliminar un mundo sin referencias
def eliminar_mundo():
    st.subheader("Eliminar mundo")

    st.warning(
        "No se pueden eliminar mundos publicados "
        "o asociados al historial de partidas."
    )

    with st.form("formulario_eliminar_mundo"):

        st.text_input("Identificador del mundo")

        st.checkbox("Confirmar eliminacion")

        st.form_submit_button(
            "Eliminar mundo",
            disabled=True
        )


# muestra la interfaz de administracion de mundos
def mostrar_mundos():
    st.title("Administracion de mundos")

    st.caption(
        "Gestion de escenarios y plantillas de videojuegos"
    )

    st.warning(
        "Modo de desarrollo: conexion con las "
        "bases de datos pendiente."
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
        consultar_mundos()

    with crear:
        crear_mundo()

    with modificar:
        modificar_mundo()

    with eliminar:
        eliminar_mundo()
