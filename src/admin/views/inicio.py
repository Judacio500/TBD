import streamlit as st

# importacion de las funciones de conexion
from database.postgresql import probar_conexion as probar_postgresql
from database.mongodb import probar_conexion as probar_mongodb


# muestra los indicadores generales
def mostrar_indicadores():

    columna1, columna2, columna3, columna4 = st.columns(4)

    with columna1:
        st.metric("Usuarios", "—")

    with columna2:
        st.metric("Videojuegos", "—")

    with columna3:
        st.metric("Partidas", "—")

    with columna4:
        st.metric("Mundos", "—")


# comprueba y muestra el estado de las bases de datos
def mostrar_conexiones():

    st.subheader("Estado de las bases de datos")

    if "estado_postgresql" not in st.session_state:
        st.session_state.estado_postgresql = (
            False, "Sin comprobar"
        )

    if "estado_mongodb" not in st.session_state:
        st.session_state.estado_mongodb = (
            False, "Sin comprobar"
        )

    # permite comprobar las conexiones manualmente
    if st.button("Comprobar conexiones"):

        with st.spinner("Comprobando bases de datos..."):

            st.session_state.estado_postgresql = probar_postgresql()

            st.session_state.estado_mongodb = probar_mongodb()

    # obtiene los resultados de las conexiones
    conectado_pg, mensaje_pg = st.session_state.estado_postgresql

    conectado_mg, mensaje_mg = st.session_state.estado_mongodb

    sql, mongo = st.columns(2)

    with sql:

        st.subheader("PostgreSQL")

        if conectado_pg:
            st.success(mensaje_pg)
        else:
            st.warning(mensaje_pg)

        st.write(
            "Usuarios, videojuegos, versiones, "
            "salas, partidas y resultados."
        )

    with mongo:

        st.subheader("MongoDB")

        if conectado_mg:
            st.success(mensaje_mg)
        else:
            st.warning(mensaje_mg)

        st.write(
            "Mundos, snapshots, eventos "
            "y telemetria."
        )


# muestra la actividad de la plataforma
def mostrar_actividad():

    st.subheader("Actividad de la plataforma")

    st.info(
        "La consulta de indicadores y actividad "
        "todavia esta en desarrollo."
    )


# muestra la pantalla principal del panel administrativo
def mostrar_inicio():

    st.title("Panel de administracion")

    st.caption(
        "Resumen general de YAH Platform"
    )

    st.divider()

    mostrar_indicadores()

    st.divider()

    mostrar_conexiones()

    st.divider()

    mostrar_actividad()
