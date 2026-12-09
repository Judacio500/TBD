import streamlit as st


# muestra el formulario para registrar usuarios
def crear_usuario():
    st.subheader("Crear usuario")

    with st.form("formulario_crear_usuario"):

        nombre = st.text_input(
            "Nombre de usuario",
            max_chars=32
        )

        contrasena = st.text_input(
            "Contraseña",
            type="password",
            max_chars=128
        )

        rol = st.selectbox(
            "Rol del usuario",
            ["player", "admin"]
        )

        activo = st.checkbox(
            "Usuario activo",
            value=True
        )

        st.form_submit_button(
            "Registrar usuario",
            disabled=True
        )

    st.caption("Registro pendiente de conexión con PostgreSQL.")


# permite consultar los usuarios registrados
def consultar_usuarios():
    st.subheader("Usuarios registrados")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.text_input("Buscar por nombre de usuario")

    with columna2:
        st.selectbox(
            "Estado",
            ["Todos", "Activos", "Inactivos"]
        )

    st.button(
        "Buscar usuarios",
        disabled=True
    )

    st.info("No se han consultado los usuarios de PostgreSQL.")


# permite modificar los datos de un usuario
def modificar_usuario():
    st.subheader("Modificar usuario")

    with st.form("formulario_modificar_usuario"):

        st.text_input("Identificador del usuario")

        st.text_input(
            "Nuevo nombre de usuario",
            max_chars=32
        )

        st.selectbox(
            "Nuevo rol",
            ["player", "admin"]
        )

        st.checkbox(
            "Usuario activo",
            value=True
        )

        st.form_submit_button(
            "Guardar cambios",
            disabled=True
        )

    st.caption("Modificación pendiente de conexión con PostgreSQL.")


# permite inactivar o eliminar usuarios
def eliminar_usuario():
    st.subheader("Eliminar o inactivar usuario")

    st.warning(
        "Los usuarios con partidas o registros asociados "
        "deberán inactivarse en lugar de eliminarse."
    )

    with st.form("formulario_eliminar_usuario"):

        st.text_input("Identificador del usuario")

        st.radio(
            "Operación",
            ["Inactivar usuario", "Eliminar usuario"]
        )

        st.checkbox("Confirmar operación")

        st.form_submit_button(
            "Confirmar",
            disabled=True
        )


# muestra la interfaz de administracion de usuarios
def mostrar_usuarios():
    st.title("Administración de usuarios")

    st.caption(
        "Gestión de usuarios y roles de YAH Platform"
    )

    st.warning(
        "Modo de desarrollo: conexión con PostgreSQL pendiente. "
        "No introduzcas credenciales reales."
    )

    st.divider()

    # pestañas correspondientes a las operaciones CRUD
    consultar, crear, modificar, eliminar = st.tabs(
        [
            "Consultar",
            "Crear",
            "Modificar",
            "Eliminar o inactivar"
        ]
    )

    with consultar:
        consultar_usuarios()

    with crear:
        crear_usuario()

    with modificar:
        modificar_usuario()

    with eliminar:
        eliminar_usuario()
