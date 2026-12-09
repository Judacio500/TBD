import streamlit as st


# permite consultar el historial de partidas
def consultar_partidas():
    st.subheader("Historial de partidas")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.text_input("Identificador del videojuego")

    with columna2:
        st.selectbox(
            "Estado de la partida",
            ["Todos", "running", "finished", "aborted"]
        )

    columna3, columna4 = st.columns(2)

    with columna3:
        st.date_input(
            "Fecha inicial",
            value=None
        )

    with columna4:
        st.date_input(
            "Fecha final",
            value=None
        )

    st.button(
        "Buscar partidas",
        disabled=True
    )

    st.info("No se han consultado las partidas de PostgreSQL.")


# permite consultar los participantes de una partida
def consultar_participantes():
    st.subheader("Participantes de la partida")

    st.text_input(
        "Identificador de la partida",
        key="partida_participantes"
    )

    st.button(
        "Consultar participantes",
        disabled=True
    )

    st.info(
        "Aqui se mostraran los jugadores, "
        "sus horarios de ingreso y salida, "
        "y sus puntuaciones."
    )


# permite consultar los resultados de una partida
def consultar_resultados():
    st.subheader("Resultados de partidas")

    st.text_input(
        "Identificador de la partida",
        key="partida_resultados"
    )

    st.button(
        "Consultar resultados",
        disabled=True
    )

    st.info(
        "Aqui se mostraran las puntuaciones "
        "finales de los participantes."
    )


# permite consultar las salas registradas
def consultar_salas():
    st.subheader("Historial de salas")

    st.text_input(
        "Identificador del videojuego",
        key="juego_salas"
    )

    st.selectbox(
        "Estado de la sala",
        [
            "Todos",
            "starting",
            "running",
            "closing",
            "closed",
            "failed"
        ]
    )

    st.button(
        "Consultar salas",
        disabled=True
    )

    st.info("No se han consultado las salas de PostgreSQL.")


# muestra la interfaz de consulta de partidas
def mostrar_partidas():
    st.title("Historial de partidas")

    st.caption(
        "Consulta de partidas, salas, participantes y resultados"
    )

    st.warning(
        "Modo de desarrollo: conexion con PostgreSQL pendiente."
    )

    st.info(
        "Este modulo es de solo lectura. "
        "No permite modificar partidas ni resultados."
    )

    st.divider()

    partidas, participantes, resultados, salas = st.tabs(
        [
            "Partidas",
            "Participantes",
            "Resultados",
            "Salas"
        ]
    )

    with partidas:
        consultar_partidas()

    with participantes:
        consultar_participantes()

    with resultados:
        consultar_resultados()

    with salas:
        consultar_salas()
