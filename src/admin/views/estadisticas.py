import streamlit as st


# muestra los indicadores generales de la plataforma
def mostrar_indicadores():
    st.subheader("Indicadores generales")

    columna1, columna2, columna3, columna4 = st.columns(4)

    with columna1:
        st.metric("Jugadores activos", "—")

    with columna2:
        st.metric("Partidas finalizadas", "—")

    with columna3:
        st.metric("Duracion promedio", "—")

    with columna4:
        st.metric("Eventos registrados", "—")


# muestra los filtros de las estadisticas
def mostrar_filtros():
    st.subheader("Filtros de informacion")

    st.text_input(
        "Identificador del videojuego (opcional)"
    )

    columna1, columna2 = st.columns(2)

    with columna1:
        st.date_input(
            "Fecha inicial",
            value=None,
            key="estadisticas_fecha_inicial"
        )

    with columna2:
        st.date_input(
            "Fecha final",
            value=None,
            key="estadisticas_fecha_final"
        )

    st.button(
        "Actualizar estadisticas",
        disabled=True
    )


# muestra el espacio destinado al ranking de jugadores
def mostrar_ranking():
    st.subheader("Ranking de jugadores")

    st.caption(
        "Clasificacion de jugadores segun sus puntuaciones."
    )

    st.info(
        "Pendiente de consultar las puntuaciones "
        "almacenadas en PostgreSQL."
    )


# muestra las estadisticas de las partidas
def mostrar_actividad():
    st.subheader("Actividad de la plataforma")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.markdown("**Partidas por fecha**")

        st.info("Grafica de actividad pendiente.")

    with columna2:
        st.markdown("**Partidas por videojuego**")

        st.info("Grafica de distribucion pendiente.")

    st.markdown("**Duracion promedio de partidas**")

    st.info("Grafica de duracion pendiente.")


# muestra las estadisticas documentales
def mostrar_eventos():
    st.subheader("Eventos y telemetria")

    columna1, columna2 = st.columns(2)

    with columna1:
        st.markdown("**Eventos por tipo**")

        st.info("Agregacion de eventos pendiente.")

    with columna2:
        st.markdown("**Snapshots por sala**")

        st.info("Agregacion de snapshots pendiente.")

    st.markdown("**Metricas de telemetria**")

    st.info("Consulta de telemetria pendiente.")


# muestra la interfaz principal de estadisticas
def mostrar_estadisticas():
    st.title("Estadisticas de YAH Platform")

    st.caption(
        "Visualizacion y analisis de la actividad de los videojuegos"
    )

    st.warning(
        "Modo de desarrollo: conexion con las "
        "bases de datos pendiente."
    )

    st.divider()

    mostrar_filtros()

    st.divider()

    mostrar_indicadores()

    st.divider()

    ranking, actividad, eventos = st.tabs(
        [
            "Ranking",
            "Actividad",
            "Eventos y telemetria"
        ]
    )

    with ranking:
        mostrar_ranking()

    with actividad:
        mostrar_actividad()

    with eventos:
        mostrar_eventos()
