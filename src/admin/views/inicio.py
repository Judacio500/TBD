import streamlit as st


# muestra la pantalla principal del panel administrativo
def mostrar_inicio():
    st.title("Panel de administración")

    st.caption(
        "Resumen general de YAH Platform"
    )

    st.divider()

    # indicadores generales de la plataforma
    columna1, columna2, columna3, columna4 = st.columns(4)

    with columna1:
        st.metric("Usuarios", "—")

    with columna2:
        st.metric("Videojuegos", "—")

    with columna3:
        st.metric("Partidas", "—")

    with columna4:
        st.metric("Mundos", "—")

    st.divider()

    # estado de las bases de datos
    st.subheader("Estado de las bases de datos")

    sql, mongo = st.columns(2)

    with sql:
        st.subheader("PostgreSQL")

        st.warning("Conexión pendiente")

        st.write(
            "Usuarios, videojuegos, versiones, "
            "salas, partidas y resultados."
        )

    with mongo:
        st.subheader("MongoDB")

        st.warning("Conexión pendiente")

        st.write(
            "Mundos, snapshots, eventos "
            "y telemetría."
        )

    st.divider()

    # informacion sobre la actividad de la plataforma
    st.subheader("Actividad de la plataforma")

    st.info(
        "Los datos se mostrarán cuando se "
        "establezca la conexión con las bases de datos."
    )
