import streamlit as st


# permite consultar las versiones registradas
def consultar_versiones():
    st.subheader("Versiones registradas")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.text_input("Identificador del videojuego")

    with columna2:
        st.selectbox(
            "Estado de la version",
            ["Todos", "draft", "published", "retired"]
        )

    st.button(
        "Buscar versiones",
        disabled=True
    )

    st.info("No se han consultado las versiones de PostgreSQL.")


# permite crear una nueva version en estado borrador
def crear_version():
    st.subheader("Crear nueva version")

    with st.form("formulario_crear_version"):

        st.text_input("Identificador del videojuego")

        st.text_input(
            "Version del videojuego",
            placeholder="1.0.0"
        )

        st.text_input("Identificador del mundo")

        st.text_area(
            "Manifest del videojuego (JSON)",
            height=250,
            placeholder="{}"
        )

        st.caption("Estado inicial: draft (borrador)")

        st.form_submit_button(
            "Crear version",
            disabled=True
        )

    st.caption("Creacion pendiente de conexion con PostgreSQL.")


# permite modificar una version en estado borrador
def modificar_version():
    st.subheader("Modificar version")

    st.warning(
        "Solamente se pueden editar las versiones "
        "que se encuentran en estado borrador."
    )

    with st.form("formulario_modificar_version"):

        st.text_input("Identificador del videojuego")

        st.text_input("Version que deseas modificar")

        st.text_area(
            "Nuevo manifest (JSON)",
            height=250
        )

        st.form_submit_button(
            "Guardar cambios",
            disabled=True
        )


# permite administrar el estado de una version
def administrar_estado():
    st.subheader("Administrar estado de la version")

    st.info(
        "Solo puede existir una version publicada "
        "por videojuego."
    )

    st.warning(
        "Antes de publicar una version se debe comprobar "
        "que su mundo exista y sea valido en MongoDB."
    )

    with st.form("formulario_estado_version"):

        st.text_input("Identificador del videojuego")

        st.text_input("Version del videojuego")

        st.radio(
            "Operacion",
            [
                "Publicar borrador",
                "Retirar version publicada",
                "Eliminar borrador sin referencias"
            ]
        )

        st.checkbox("Confirmar operacion")

        st.form_submit_button(
            "Confirmar",
            disabled=True
        )


# muestra la interfaz de administracion de versiones
def mostrar_versiones():
    st.title("Administracion de versiones")

    st.caption(
        "Gestion de versiones y configuraciones de videojuegos"
    )

    st.warning(
        "Modo de desarrollo: conexion con las "
        "bases de datos pendiente."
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
        consultar_versiones()

    with crear:
        crear_version()

    with modificar:
        modificar_version()

    with estado:
        administrar_estado()
