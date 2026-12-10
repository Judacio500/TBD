import streamlit as st
import pandas as pd
import psycopg

from uuid import UUID
from pymongo.errors import PyMongoError

from database.config import (
    PostgreSQLConfig,
    MongoDBConfig
)

from queries import consultas_sql
from queries import consultas_mongo


# estadisticas disponibles en PostgreSQL
ESTADISTICAS_SQL = {
    "Ranking de jugadores": consultas_sql.ranking_jugadores,

    "Duracion de partidas": consultas_sql.duracion_promedio,

    "Actividad diaria": consultas_sql.actividad_por_fecha,

    "Partidas por videojuego": consultas_sql.partidas_por_videojuego
}


# estadisticas disponibles en MongoDB
ESTADISTICAS_MONGO = {
    "Eventos por tipo": consultas_mongo.eventos_por_tipo,

    "Eventos por fecha": consultas_mongo.eventos_por_fecha,

    "Snapshots por sala": consultas_mongo.snapshots_por_sala,

    "Metricas de telemetria": consultas_mongo.metricas_telemetria
}


# convierte los resultados a un DataFrame
def preparar_tabla(resultados):

    registros = [
        {
            clave: str(valor) if isinstance(valor, UUID) else valor
            for clave, valor in registro.items()
        }
        for registro in resultados
    ]

    return pd.DataFrame(registros)


# prepara las columnas numericas de una grafica
def preparar_grafica(tabla, indice, columnas):

    grafica = tabla[
        [indice] + columnas
    ].copy()

    for columna in columnas:

        grafica[columna] = pd.to_numeric(
            grafica[columna],
            errors="raise"
        )

    return grafica.set_index(indice)


# distingue videojuegos que tienen nombres iguales
def identificar_videojuegos(tabla):

    tabla = tabla.copy()

    tabla["juego"] = (
        tabla["videojuego"]
        + " ("
        + tabla["game_id"].astype(str)
        + ")"
    )

    return tabla


# genera las graficas de PostgreSQL
def graficar_postgresql(consulta, tabla):

    if consulta == "Ranking de jugadores":

        st.subheader("Ranking de jugadores")

        # selecciona el primer videojuego del resultado
        game_id = tabla.iloc[0]["game_id"]

        ranking = tabla[
            tabla["game_id"] == game_id
        ].head(10)

        videojuego = ranking.iloc[0]["videojuego"]

        st.caption(
            f"Primeros 10 jugadores de: {videojuego}"
        )

        grafica = preparar_grafica(
            ranking,
            "username",
            ["puntuacion_total"]
        )

        st.bar_chart(grafica)

        st.caption(
            "Utiliza el filtro game_id para consultar "
            "el ranking de otro videojuego."
        )

    elif consulta == "Duracion de partidas":

        st.subheader("Duracion de partidas en minutos")

        tabla = identificar_videojuegos(tabla)

        grafica = preparar_grafica(
            tabla,
            "juego",
            [
                "minimo_minutos",
                "promedio_minutos",
                "maximo_minutos"
            ]
        )

        st.bar_chart(grafica)

    elif consulta == "Actividad diaria":

        st.subheader("Actividad diaria de partidas")

        grafica = preparar_grafica(
            tabla,
            "fecha",
            [
                "finalizadas",
                "en_curso",
                "canceladas"
            ]
        )

        st.line_chart(grafica)

    elif consulta == "Partidas por videojuego":

        st.subheader("Cantidad de partidas por videojuego")

        tabla = identificar_videojuegos(tabla)

        grafica = preparar_grafica(
            tabla,
            "juego",
            ["total_partidas"]
        )

        st.bar_chart(grafica)


# genera las graficas de MongoDB
def graficar_mongodb(consulta, tabla):

    if consulta == "Eventos por tipo":

        st.subheader("Cantidad de eventos por tipo")

        grafica = preparar_grafica(
            tabla,
            "tipo_evento",
            ["cantidad"]
        )

        st.bar_chart(grafica)

    elif consulta == "Eventos por fecha":

        st.subheader("Actividad diaria de eventos")

        grafica = preparar_grafica(
            tabla,
            "fecha",
            ["cantidad"]
        )

        st.line_chart(grafica)

    elif consulta == "Snapshots por sala":

        st.subheader("Cantidad de snapshots por sala")

        grafica = preparar_grafica(
            tabla,
            "room_id",
            ["cantidad"]
        )

        st.bar_chart(grafica)

    elif consulta == "Metricas de telemetria":

        st.subheader("Metricas de telemetria")

        # separa las metricas segun sus unidades
        for unidad, registros in tabla.groupby("unidad"):

            st.markdown(f"**Unidad: {unidad}**")

            grafica = preparar_grafica(
                registros,
                "tipo",
                [
                    "minimo",
                    "promedio",
                    "maximo"
                ]
            )

            st.bar_chart(grafica)


# muestra la tabla y la grafica correspondiente
def mostrar_resultados(consulta, resultados, motor):

    if not resultados:

        st.info(
            "No se encontraron datos para generar estadisticas."
        )

        return

    tabla = preparar_tabla(resultados)

    st.metric(
        "Filas obtenidas",
        len(tabla)
    )

    if motor == "postgresql":

        graficar_postgresql(
            consulta,
            tabla
        )

    else:

        graficar_mongodb(
            consulta,
            tabla
        )

    st.subheader("Datos de la grafica")

    st.dataframe(
        tabla,
        hide_index=True
    )

    st.caption(
        "Las consultas devuelven un maximo de 500 filas. "
        "Las graficas representan los resultados obtenidos."
    )


# muestra los filtros y ejecuta la consulta seleccionada
def mostrar_estadisticas_motor(motor):

    if motor == "postgresql":

        disponible = PostgreSQLConfig.esta_configurado()

        funciones = ESTADISTICAS_SQL

        etiqueta = (
            "Identificador del videojuego (opcional)"
        )

    else:

        disponible = MongoDBConfig.esta_configurado()

        funciones = ESTADISTICAS_MONGO

        etiqueta = (
            "Identificador de la sala (opcional)"
        )

    if not disponible:

        st.warning(
            f"Configuracion de {motor} pendiente."
        )

    consulta = st.selectbox(
        "Selecciona una estadistica",
        list(funciones.keys()),
        key=f"estadistica_{motor}"
    )

    with st.form(f"formulario_estadisticas_{motor}"):

        identificador = st.text_input(
            etiqueta,
            key=f"estadistica_id_{motor}"
        )

        columna1, columna2 = st.columns(2)

        with columna1:

            fecha_inicial = st.date_input(
                "Fecha inicial",
                value=None,
                key=f"estadistica_inicio_{motor}"
            )

        with columna2:

            fecha_final = st.date_input(
                "Fecha final",
                value=None,
                key=f"estadistica_final_{motor}"
            )

        st.caption(
            "Las fechas se interpretan en UTC."
        )

        consultar = st.form_submit_button(
            "Generar grafica",
            disabled=not disponible
        )

    if consultar:

        try:

            funcion = funciones[consulta]

            with st.spinner("Consultando informacion..."):

                resultados = funcion(
                    identificador,
                    fecha_inicial,
                    fecha_final
                )

            mostrar_resultados(
                consulta,
                resultados,
                motor
            )

        except ValueError as error:

            st.error(str(error))

        except (
            psycopg.Error,
            PyMongoError,
            RuntimeError
        ):

            st.error(
                "No fue posible obtener las estadisticas."
            )


# muestra la interfaz principal de estadisticas
def mostrar_estadisticas():

    st.title("Estadisticas")

    st.caption(
        "Visualizacion y analisis de informacion "
        "de los videojuegos"
    )

    st.info(
        "Las graficas se generan utilizando los resultados "
        "de las consultas avanzadas de las bases de datos."
    )

    st.divider()

    postgresql, mongodb = st.tabs(
        [
            "Estadisticas PostgreSQL",
            "Estadisticas MongoDB"
        ]
    )

    with postgresql:

        mostrar_estadisticas_motor(
            "postgresql"
        )

    with mongodb:

        mostrar_estadisticas_motor(
            "mongodb"
        )
