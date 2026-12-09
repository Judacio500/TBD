import streamlit as st


# muestra la configuracion de los datos sinteticos
def configurar_datos():
    st.subheader("Configuracion de datos sinteticos")

    with st.form("formulario_datos_sinteticos"):

        columna1, columna2 = st.columns(2)

        with columna1:
            st.number_input(
                "Cantidad de usuarios",
                min_value=1,
                max_value=10000,
                value=100,
                step=10
            )

            st.number_input(
                "Cantidad de videojuegos",
                min_value=1,
                max_value=100,
                value=5
            )

        with columna2:
            st.number_input(
                "Cantidad de partidas",
                min_value=1,
                max_value=100000,
                value=500,
                step=100
            )

            st.number_input(
                "Cantidad de eventos",
                min_value=1,
                max_value=100000,
                value=1000,
                step=100
            )

        st.number_input(
            "Semilla de generacion",
            min_value=0,
            max_value=2147483647,
            value=42
        )

        st.info(
            "La semilla permite reproducir los mismos "
            "datos de prueba."
        )

        st.checkbox(
            "Confirmo que utilizare bases de datos de prueba"
        )

        st.form_submit_button(
            "Generar datos sinteticos",
            disabled=True
        )


# muestra los datos que se generaran en PostgreSQL
def mostrar_datos_postgresql():
    st.subheader("Datos relacionales")

    st.write(
        "Se generaran registros relacionados "
        "para las siguientes tablas:"
    )

    st.table({
        "Tabla": [
            "users",
            "games",
            "game_versions",
            "rooms",
            "matches",
            "match_players"
        ],
        "Informacion": [
            "Usuarios de prueba",
            "Videojuegos",
            "Versiones de videojuegos",
            "Salas",
            "Partidas",
            "Participantes y puntuaciones"
        ]
    })


# muestra los datos que se generaran en MongoDB
def mostrar_datos_mongodb():
    st.subheader("Datos documentales")

    st.write(
        "Se generaran documentos relacionados "
        "para las siguientes colecciones:"
    )

    st.table({
        "Coleccion": [
            "worlds",
            "snapshots",
            "game_events",
            "telemetry"
        ],
        "Informacion": [
            "Plantillas de mundos",
            "Estados de las partidas",
            "Eventos de videojuegos",
            "Metricas de telemetria"
        ]
    })


# muestra el resultado de la generacion
def mostrar_resultados():
    st.subheader("Resultados de generacion")

    columna1, columna2, columna3 = st.columns(3)

    with columna1:
        st.metric("Registros SQL generados", "—")

    with columna2:
        st.metric("Documentos MongoDB generados", "—")

    with columna3:
        st.metric("Errores de generacion", "—")

    st.info(
        "Todavia no se han generado datos sinteticos."
    )


# muestra la interfaz principal
def mostrar_datos_sinteticos():
    st.title("Generacion de datos sinteticos")

    st.caption(
        "Creacion de informacion para pruebas "
        "de bases de datos"
    )

    st.warning(
        "Los datos sinteticos deben generarse "
        "exclusivamente en bases de datos de prueba."
    )

    st.divider()

    configurar_datos()

    st.divider()

    postgresql, mongodb = st.tabs(
        ["PostgreSQL", "MongoDB"]
    )

    with postgresql:
        mostrar_datos_postgresql()

    with mongodb:
        mostrar_datos_mongodb()

    st.divider()

    mostrar_resultados()
