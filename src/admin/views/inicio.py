import streamlit as st
import psycopg

from datetime import datetime, timezone
from pymongo.errors import PyMongoError

from database.config import (
    PostgreSQLConfig,
    MongoDBConfig
)

from database.postgresql import ejecutar_consulta
from database.mongodb import obtener_base_datos


# obtiene los indicadores de PostgreSQL
def obtener_indicadores_postgresql():

    consulta = """
        SELECT
            (
                SELECT COUNT(user_id)
                FROM yah.users
            ) AS usuarios,

            (
                SELECT COUNT(game_id)
                FROM yah.games
            ) AS videojuegos,

            (
                SELECT COUNT(game_id)
                FROM yah.game_versions
            ) AS versiones,

            (
                SELECT COUNT(room_id)
                FROM yah.rooms
            ) AS salas,

            (
                SELECT COUNT(match_id)
                FROM yah.matches
            ) AS partidas,

            (
                SELECT COUNT(session_id)
                FROM yah.sessions
                WHERE status = 'active'
            ) AS sesiones_activas
    """

    resultados = ejecutar_consulta(consulta)

    return resultados[0]


# obtiene los indicadores de MongoDB
def obtener_indicadores_mongodb():

    with obtener_base_datos() as base_datos:

        return {
            "mundos": base_datos["worlds"].count_documents(
                {},
                maxTimeMS=5000
            ),

            "eventos": base_datos["game_events"].count_documents(
                {},
                maxTimeMS=5000
            ),

            "snapshots": base_datos["snapshots"].count_documents(
                {},
                maxTimeMS=5000
            ),

            "telemetria": base_datos["telemetry"].count_documents(
                {},
                maxTimeMS=5000
            )
        }


# actualiza los indicadores de ambos motores
def actualizar_indicadores():

    resultados = {
        "postgresql": {
            "estado": "Configuracion pendiente",
            "datos": {}
        },

        "mongodb": {
            "estado": "Configuracion pendiente",
            "datos": {}
        }
    }

    # consulta PostgreSQL
    if PostgreSQLConfig.esta_configurado():

        try:

            resultados["postgresql"]["datos"] = (
                obtener_indicadores_postgresql()
            )

            resultados["postgresql"]["estado"] = (
                "Consulta correcta"
            )

        except (psycopg.Error, RuntimeError):

            resultados["postgresql"]["estado"] = (
                "Error de conexion o consulta"
            )

    # consulta MongoDB
    if MongoDBConfig.esta_configurado():

        try:

            resultados["mongodb"]["datos"] = (
                obtener_indicadores_mongodb()
            )

            resultados["mongodb"]["estado"] = (
                "Consulta correcta"
            )

        except (PyMongoError, RuntimeError):

            resultados["mongodb"]["estado"] = (
                "Error de conexion o consulta"
            )

    resultados["actualizacion"] = datetime.now(
        timezone.utc
    ).strftime("%Y-%m-%d %H:%M:%S UTC")

    return resultados


# muestra el estado de cada base de datos
def mostrar_estado(nombre, configurado, estado):

    st.markdown(f"**{nombre}**")

    if not configurado:

        st.warning("Configuracion pendiente.")

    elif estado == "Consulta correcta":

        st.success("Conexion y consulta correctas.")

    elif estado == "Error de conexion o consulta":

        st.error("No fue posible obtener los indicadores.")

    else:

        st.info("Configurado. Pendiente de comprobar.")


# muestra los indicadores de PostgreSQL
def mostrar_indicadores_postgresql(datos):

    st.subheader("Informacion relacional")

    columna1, columna2, columna3 = st.columns(3)

    columna1.metric(
        "Usuarios registrados",
        datos.get("usuarios", "—")
    )

    columna2.metric(
        "Videojuegos",
        datos.get("videojuegos", "—")
    )

    columna3.metric(
        "Versiones",
        datos.get("versiones", "—")
    )

    columna4, columna5, columna6 = st.columns(3)

    columna4.metric(
        "Salas registradas",
        datos.get("salas", "—")
    )

    columna5.metric(
        "Partidas registradas",
        datos.get("partidas", "—")
    )

    columna6.metric(
        "Sesiones activas",
        datos.get("sesiones_activas", "—")
    )


# muestra los indicadores de MongoDB
def mostrar_indicadores_mongodb(datos):

    st.subheader("Informacion documental")

    columna1, columna2 = st.columns(2)

    columna1.metric(
        "Mundos registrados",
        datos.get("mundos", "—")
    )

    columna2.metric(
        "Eventos registrados",
        datos.get("eventos", "—")
    )

    columna3, columna4 = st.columns(2)

    columna3.metric(
        "Snapshots almacenados",
        datos.get("snapshots", "—")
    )

    columna4.metric(
        "Registros de telemetria",
        datos.get("telemetria", "—")
    )


# muestra los modulos del sistema
def mostrar_modulos():

    st.subheader("Modulos administrativos")

    modulos = [
        {
            "Modulo": "Usuarios",
            "Motor": "PostgreSQL",
            "Funcion": "Administracion de usuarios"
        },
        {
            "Modulo": "Videojuegos",
            "Motor": "PostgreSQL",
            "Funcion": "Administracion del catalogo"
        },
        {
            "Modulo": "Versiones",
            "Motor": "PostgreSQL y MongoDB",
            "Funcion": "Gestion de versiones"
        },
        {
            "Modulo": "Mundos",
            "Motor": "MongoDB y PostgreSQL",
            "Funcion": "Gestion de escenarios"
        },
        {
            "Modulo": "Partidas",
            "Motor": "PostgreSQL",
            "Funcion": "Consulta del historial"
        },
        {
            "Modulo": "Consultas avanzadas",
            "Motor": "Ambos",
            "Funcion": "Consultas y agregaciones"
        },
        {
            "Modulo": "Estadisticas",
            "Motor": "Ambos",
            "Funcion": "Visualizacion de informacion"
        },
        {
            "Modulo": "Datos sinteticos",
            "Motor": "Ambos",
            "Funcion": "Generacion de datos de prueba"
        }
    ]

    st.dataframe(
        modulos,
        hide_index=True
    )


# muestra la pantalla principal del administrador
def mostrar_inicio():

    st.title("Panel administrativo")

    st.caption(
        "YAH Platform - Administracion y analisis de datos"
    )

    st.info(
        "Bienvenido al panel administrativo de YAH Platform. "
        "Desde este sistema puedes administrar el catalogo, "
        "consultar partidas y analizar informacion."
    )

    disponible_pg = PostgreSQLConfig.esta_configurado()

    disponible_mg = MongoDBConfig.esta_configurado()

    st.subheader("Estado de las bases de datos")

    if st.button(
        "Comprobar conexiones y actualizar indicadores"
    ):

        with st.spinner("Consultando bases de datos..."):

            st.session_state["indicadores_inicio"] = (
                actualizar_indicadores()
            )

    # recupera la ultima consulta realizada
    resultados = st.session_state.get(
        "indicadores_inicio",
        {}
    )

    resultado_pg = resultados.get(
        "postgresql",
        {}
    )

    resultado_mg = resultados.get(
        "mongodb",
        {}
    )

    columna1, columna2 = st.columns(2)

    with columna1:

        mostrar_estado(
            "PostgreSQL",
            disponible_pg,
            resultado_pg.get("estado", "")
        )

    with columna2:

        mostrar_estado(
            "MongoDB",
            disponible_mg,
            resultado_mg.get("estado", "")
        )

    if "actualizacion" in resultados:

        st.caption(
            "Ultima comprobacion: "
            + resultados["actualizacion"]
        )

    st.divider()

    mostrar_indicadores_postgresql(
        resultado_pg.get("datos", {})
        if disponible_pg else {}
    )

    st.divider()

    mostrar_indicadores_mongodb(
        resultado_mg.get("datos", {})
        if disponible_mg else {}
    )

    st.caption(
        "Los indicadores muestran los resultados de la "
        "ultima consulta. El simbolo — indica que "
        "la informacion no esta disponible."
    )

    st.divider()

    mostrar_modulos()
