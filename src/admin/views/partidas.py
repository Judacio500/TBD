import streamlit as st
import psycopg

from uuid import UUID
from database.config import PostgreSQLConfig
from queries import partidas as consultas


# muestra los resultados de una consulta
def mostrar_tabla(resultados):

    if not resultados:

        st.info("No se encontraron registros.")

        return

    # convierte los identificadores UUID a texto
    registros = [
        {
            clave: str(valor) if isinstance(valor, UUID) else valor
            for clave, valor in registro.items()
        }
        for registro in resultados
    ]

    st.dataframe(
        registros,
        hide_index=True
    )

    st.caption(
        f"Registros mostrados: {len(registros)}"
    )


# permite consultar el historial de partidas
def consultar_partidas(disponible):

    st.subheader("Historial de partidas")

    with st.form("formulario_consultar_partidas"):

        columna1, columna2 = st.columns(2)

        with columna1:

            game_id = st.text_input(
                "Identificador del videojuego (opcional)"
            )

        with columna2:

            estado = st.selectbox(
                "Estado de la partida",
                ["Todos", "running", "finished", "aborted"]
            )

        columna3, columna4 = st.columns(2)

        with columna3:

            fecha_inicial = st.date_input(
                "Fecha inicial",
                value=None
            )

        with columna4:

            fecha_final = st.date_input(
                "Fecha final",
                value=None
            )

        st.caption(
            "Las fechas se interpretan en UTC."
        )

        buscar = st.form_submit_button(
            "Buscar partidas",
            disabled=not disponible
        )

    if buscar:

        try:

            resultados = consultas.listar_partidas(
                game_id,
                estado,
                fecha_inicial,
                fecha_final
            )

            mostrar_tabla(resultados)

            st.caption(
                "El listado muestra un maximo de 500 partidas."
            )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible consultar las partidas.")


# permite consultar los participantes de una partida
def consultar_participantes(disponible):

    st.subheader("Participantes de la partida")

    with st.form("formulario_consultar_participantes"):

        match_id = st.text_input(
            "Identificador de la partida"
        )

        buscar = st.form_submit_button(
            "Consultar participantes",
            disabled=not disponible
        )

    if buscar:

        try:

            resultados = consultas.listar_participantes(
                match_id
            )

            mostrar_tabla(resultados)

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible consultar los participantes."
            )


# permite consultar las puntuaciones finales
def consultar_resultados(disponible):

    st.subheader("Resultados de partidas")

    st.caption(
        "Clasificacion de jugadores mediante DENSE_RANK."
    )

    st.info(
        "Solo se muestran puntuaciones de partidas finalizadas."
    )

    with st.form("formulario_consultar_resultados"):

        match_id = st.text_input(
            "Identificador de la partida"
        )

        buscar = st.form_submit_button(
            "Consultar resultados",
            disabled=not disponible
        )

    if buscar:

        try:

            resultados = consultas.listar_resultados(
                match_id
            )

            mostrar_tabla(resultados)

            if resultados:

                # obtiene las puntuaciones de los jugadores
                puntuaciones = {
                    jugador["username"]: jugador["puntuacion"]
                    for jugador in resultados
                }

                st.subheader("Puntuaciones de los jugadores")

                st.bar_chart(puntuaciones)

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible consultar los resultados.")


# permite consultar las salas registradas
def consultar_salas(disponible):

    st.subheader("Historial de salas")

    with st.form("formulario_consultar_salas"):

        game_id = st.text_input(
            "Identificador del videojuego (opcional)"
        )

        estado = st.selectbox(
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

        buscar = st.form_submit_button(
            "Consultar salas",
            disabled=not disponible
        )

    if buscar:

        try:

            resultados = consultas.listar_salas(
                game_id,
                estado
            )

            mostrar_tabla(resultados)

            st.caption(
                "El listado muestra un maximo de 500 salas."
            )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error("No fue posible consultar las salas.")


# muestra la interfaz principal de partidas
def mostrar_partidas():

    st.title("Historial de partidas")

    st.caption(
        "Consulta de partidas, salas, participantes y resultados"
    )

    disponible = PostgreSQLConfig.esta_configurado()

    if not disponible:

        st.warning(
            "Configuracion de PostgreSQL pendiente. "
            "Las consultas estan deshabilitadas."
        )

    else:

        st.info(
            "Configuracion de PostgreSQL disponible."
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

        consultar_partidas(disponible)

    with participantes:

        consultar_participantes(disponible)

    with resultados:

        consultar_resultados(disponible)

    with salas:

        consultar_salas(disponible)
