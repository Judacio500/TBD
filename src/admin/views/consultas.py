import streamlit as st


# muestra las consultas avanzadas de PostgreSQL
def consultas_postgresql():
    st.subheader("Consultas avanzadas de PostgreSQL")

    consulta = st.selectbox(
        "Selecciona una consulta SQL",
        [
            "Ranking de jugadores por videojuego",
            "Duracion promedio de partidas",
            "Participacion de jugadores",
            "Actividad por fecha",
            "Cantidad de partidas por videojuego"
        ]
    )

    # descripcion de cada consulta
    descripciones = {
        "Ranking de jugadores por videojuego":
            "Clasificacion de jugadores mediante JOIN y DENSE_RANK.",

        "Duracion promedio de partidas":
            "Calcula el tiempo promedio de las partidas finalizadas.",

        "Participacion de jugadores":
            "Calcula la cantidad de partidas por jugador.",

        "Actividad por fecha":
            "Agrupa las partidas registradas por fecha.",

        "Cantidad de partidas por videojuego":
            "Agrupa y contabiliza las partidas de cada videojuego."
    }

    st.info(descripciones[consulta])

    st.text_input(
        "Identificador del videojuego (opcional)",
        key="sql_game_id"
    )

    columna1, columna2 = st.columns(2)

    with columna1:
        st.date_input(
            "Fecha inicial",
            value=None,
            key="sql_fecha_inicial"
        )

    with columna2:
        st.date_input(
            "Fecha final",
            value=None,
            key="sql_fecha_final"
        )

    st.button(
        "Ejecutar consulta SQL",
        disabled=True
    )

    st.divider()

    st.subheader("Resultados")

    st.info("Conexion con PostgreSQL pendiente.")


# muestra las consultas avanzadas de MongoDB
def consultas_mongodb():
    st.subheader("Agregaciones de MongoDB")

    consulta = st.selectbox(
        "Selecciona un pipeline de agregacion",
        [
            "Cantidad de eventos por tipo",
            "Eventos registrados por sala",
            "Eventos agrupados por fecha",
            "Cantidad de snapshots por sala",
            "Metricas de telemetria"
        ]
    )

    # descripcion de cada pipeline
    descripciones = {
        "Cantidad de eventos por tipo":
            "Agrupa los eventos utilizando $group y $sum.",

        "Eventos registrados por sala":
            "Filtra los eventos mediante $match.",

        "Eventos agrupados por fecha":
            "Agrupa los eventos segun su fecha de creacion.",

        "Cantidad de snapshots por sala":
            "Cuenta los estados almacenados de cada sala.",

        "Metricas de telemetria":
            "Calcula valores promedio, minimos y maximos por tipo y unidad."
    }

    st.info(descripciones[consulta])

    st.text_input(
        "Identificador de la sala (opcional)",
        key="mongo_room_id"
    )

    columna1, columna2 = st.columns(2)

    with columna1:
        st.date_input(
            "Fecha inicial",
            value=None,
            key="mongo_fecha_inicial"
        )

    with columna2:
        st.date_input(
            "Fecha final",
            value=None,
            key="mongo_fecha_final"
        )

    st.button(
        "Ejecutar agregacion",
        disabled=True
    )

    st.divider()

    st.subheader("Resultados")

    st.info("Conexion con MongoDB pendiente.")


# muestra la interfaz de consultas avanzadas
def mostrar_consultas():
    st.title("Consultas avanzadas")

    st.caption(
        "Analisis de informacion relacional y documental"
    )

    st.warning(
        "Modo de desarrollo: conexiones con las "
        "bases de datos pendientes."
    )

    st.divider()

    postgresql, mongodb = st.tabs(
        ["PostgreSQL", "MongoDB"]
    )

    with postgresql:
        consultas_postgresql()

    with mongodb:
        consultas_mongodb()
