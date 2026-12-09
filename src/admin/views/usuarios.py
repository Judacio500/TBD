import streamlit as st
import psycopg

from database.config import PostgreSQLConfig
from services import usuarios as servicio


# permite consultar los usuarios registrados
def consultar_usuarios(disponible):

    st.subheader("Usuarios registrados")

    with st.form("formulario_consultar_usuarios"):

        columna1, columna2 = st.columns(2)

        with columna1:
            nombre = st.text_input(
                "Buscar por nombre de usuario"
            )

        with columna2:
            estado = st.selectbox(
                "Estado",
                ["Todos", "Activos", "Inactivos"]
            )

        buscar = st.form_submit_button(
            "Buscar usuarios",
            disabled=not disponible
        )

    if buscar:

        try:

            usuarios = servicio.listar_usuarios(
                nombre,
                estado
            )

            if usuarios:

                # convierte los UUID a texto para mostrar la tabla
                registros = [
                    {
                        "user_id": str(usuario["user_id"]),
                        "username": usuario["username"],
                        "role": usuario["role"],
                        "active": usuario["active"],
                        "created_at": usuario["created_at"]
                    }
                    for usuario in usuarios
                ]

                st.dataframe(
                    registros,
                    hide_index=True
                )

                st.caption(
                    f"Usuarios encontrados: {len(registros)}"
                )

            else:

                st.info("No se encontraron usuarios.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible consultar los usuarios.")


# permite registrar un nuevo usuario
def crear_usuario(disponible):

    st.subheader("Crear usuario")

    with st.form(
        "formulario_crear_usuario",
        clear_on_submit=True
    ):

        nombre = st.text_input(
            "Nombre de usuario",
            max_chars=32
        )

        contrasena = st.text_input(
            "Contrasena",
            type="password",
            max_chars=128,
            disabled=not disponible
        )

        confirmacion = st.text_input(
            "Confirmar contrasena",
            type="password",
            max_chars=128,
            disabled=not disponible
        )

        rol = st.selectbox(
            "Rol del usuario",
            ["player", "admin"]
        )

        activo = st.checkbox(
            "Usuario activo",
            value=True
        )

        registrar = st.form_submit_button(
            "Registrar usuario",
            disabled=not disponible
        )

    if registrar:

        if contrasena != confirmacion:

            st.error("Las contrasenas no coinciden.")

            return

        try:

            identificador = servicio.crear_usuario(
                nombre,
                contrasena,
                rol,
                activo
            )

            st.success("Usuario registrado correctamente.")

            st.write("Identificador del usuario:")

            st.code(identificador)

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible registrar el usuario.")


# permite modificar un usuario existente
def modificar_usuario(disponible):

    st.subheader("Modificar usuario")

    st.caption(
        "Consulta primero los datos actuales del usuario. "
        "Todos los campos del formulario reemplazaran "
        "los valores anteriores."
    )

    with st.form("formulario_modificar_usuario"):

        identificador = st.text_input(
            "Identificador del usuario"
        )

        nombre = st.text_input(
            "Nuevo nombre de usuario",
            max_chars=32
        )

        rol = st.selectbox(
            "Nuevo rol",
            ["player", "admin"]
        )

        activo = st.checkbox(
            "Usuario activo",
            value=True
        )

        modificar = st.form_submit_button(
            "Guardar cambios",
            disabled=not disponible
        )

    if modificar:

        try:

            resultado = servicio.modificar_usuario(
                identificador,
                nombre,
                rol,
                activo
            )

            if resultado:

                st.success("Usuario modificado correctamente.")

            else:

                st.warning("El usuario no existe.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible modificar el usuario.")


# permite eliminar o inactivar un usuario
def eliminar_usuario(disponible):

    st.subheader("Eliminar o inactivar usuario")

    st.warning(
        "Los usuarios con registros asociados "
        "deben inactivarse en lugar de eliminarse."
    )

    with st.form("formulario_eliminar_usuario"):

        identificador = st.text_input(
            "Identificador del usuario"
        )

        operacion = st.radio(
            "Operacion",
            [
                "Inactivar usuario",
                "Eliminar usuario"
            ]
        )

        confirmar = st.checkbox("Confirmar operacion")

        ejecutar = st.form_submit_button(
            "Confirmar",
            disabled=not disponible
        )

    if ejecutar:

        if not confirmar:

            st.warning("Debes confirmar la operacion.")

            return

        try:

            if operacion == "Inactivar usuario":

                resultado = servicio.inactivar_usuario(
                    identificador
                )

                if resultado:

                    st.success("Usuario inactivado correctamente.")

                else:

                    st.warning("El usuario no existe.")

            else:

                resultado = servicio.eliminar_usuario(
                    identificador
                )

                if resultado:

                    st.success("Usuario eliminado correctamente.")

                else:

                    st.warning("El usuario no existe.")

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible realizar la operacion.")


# muestra la interfaz principal de usuarios
def mostrar_usuarios():

    st.title("Administracion de usuarios")

    st.caption(
        "Gestion de usuarios y roles de YAH Platform"
    )

    # comprueba si existen los datos de configuracion
    disponible = PostgreSQLConfig.esta_configurado()

    if not disponible:

        st.warning(
            "Configuracion de PostgreSQL pendiente. "
            "Las operaciones CRUD estan deshabilitadas."
        )

    else:

        st.info(
            "Configuracion disponible. Las operaciones "
            "se ejecutaran sobre PostgreSQL."
        )

    st.divider()

    consultar, crear, modificar, eliminar = st.tabs(
        [
            "Consultar",
            "Crear",
            "Modificar",
            "Eliminar o inactivar"
        ]
    )

    with consultar:
        consultar_usuarios(disponible)

    with crear:
        crear_usuario(disponible)

    with modificar:
        modificar_usuario(disponible)

    with eliminar:
        eliminar_usuario(disponible)
