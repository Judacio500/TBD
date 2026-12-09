import streamlit as st
import psycopg
import pandas as pd

from uuid import UUID
from pymongo.errors import PyMongoError

from database.config import (
    PostgreSQLConfig,
    MongoDBConfig
)

from queries import consultas_sql
from queries import consultas_mongo


# consultas disponibles de PostgreSQL
CONSULTAS_SQL = {
    "Ranking de jugadores por videojuego": (
        consultas_sql.ranking_jugadores,
        "Clasificacion mediante JOIN, SUM y DENSE_RANK."
    ),

    "Duracion promedio de partidas": (
        consultas_sql.duracion_promedio,
        "Calcula la duracion promedio, minima y maxima."
    ),

    "Participacion de jugadores": (
        consultas_sql.participacion_jugadores,
        "Calcula la participacion diaria y acumulada mediante SUM OVER."
    ),

    "Actividad por fecha": (
        consultas_sql.actividad_por_fecha,
        "Agrupa las partidas por fecha y estado."
    ),

    "Cantidad de partidas por videojuego": (
        consultas_sql.partidas_por_videojuego,
        "Contabiliza las partidas mediante GROUP BY y COUNT."
    )
}


# consultas disponibles de MongoDB
CONSULTAS_MONGO = {
    "Cantidad de eventos por tipo": (
        consultas_mongo.eventos_por_tipo,
        "Agrupa y contabiliza los eventos mediante $group y $sum."
    ),

    "Eventos registrados por sala": (
        consultas_mongo.eventos_por_sala,
        "Consulta los eventos mediante $match y $sort."
    ),

    "Eventos agrupados por fecha": (
        consultas_mongo.eventos_por_fecha,
        "Agrupa los eventos mediante $dateToString."
    ),

    "Cantidad de snapshots por sala": (
        consultas_mongo.snapshots_por_sala,
        "Contabiliza los snapshots almacenados por sala."
    ),

    "Metricas de telemetria": (
        consultas_mongo.metricas_telemetria,
        "Calcula promedios, minimos y maximos por tipo y unidad."
    )
}


# muestra los resultados obtenidos
def mostrar_resultados(resultados, motor):

    st.subheader("Resultados")

    if not resultados:

        st.info("No se encontraron registros.")

        return

    # convierte los UUID a cadenas de texto
    registros = [
        {
            clave: str(valor) if isinstance(valor, UUID) else valor
            for clave, valor in registro.items()
        }
        for registro in resultados
    ]

    # convierte los resultados a un DataFrame
    tabla = pd.DataFrame(registros)

    st.dataframe(
        tabla,
        hide_index=True
    )

    st.caption(
        f"Registros mostrados: {len(tabla)}"
    )

    st.caption(
        "Cada consulta muestra un maximo de 500 resultados."
    )

    # permite descargar los resultados en formato CSV
    archivo_csv = tabla.to_csv(
        index=False
    ).encode("utf-8-sig")

    st.download_button(
        "Descargar resultados CSV",
        data=archivo_csv,
        file_name=f"resultados_{motor}.csv",
        mime="text/csv",
        key=f"descargar_{motor}",
        on_click="ignore"
    )


# muestra las consultas avanzadas de PostgreSQL
def mostrar_consultas_postgresql():

    st.subheader("Consultas avanzadas de PostgreSQL")

    disponible = PostgreSQLConfig.esta_configurado()

    if not disponible:

        st.warning(
            "Configuracion de PostgreSQL pendiente."
        )

    consulta = st.selectbox(
        "Selecciona una consulta SQL",
        list(CONSULTAS_SQL.keys()),
        key="seleccion_sql"
    )

    funcion, descripcion = CONSULTAS_SQL[consulta]

    st.info(descripcion)

    with st.form("formulario_consulta_sql"):

        game_id = st.text_input(
            "Identificador del videojuego (opcional)"
        )

        columna1, columna2 = st.columns(2)

        with columna1:

            fecha_inicial = st.date_input(
                "Fecha inicial",
                value=None,
                key="sql_fecha_inicial"
            )

        with columna2:

            fecha_final = st.date_input(
                "Fecha final",
                value=None,
                key="sql_fecha_final"
            )

        st.caption(
            "Las fechas se interpretan en UTC."
        )

        ejecutar = st.form_submit_button(
            "Ejecutar consulta SQL",
            disabled=not disponible
        )

    if ejecutar:

        try:

            with st.spinner("Ejecutando consulta SQL..."):

                resultados = funcion(
                    game_id,
                    fecha_inicial,
                    fecha_final
                )

            mostrar_resultados(
                resultados,
                "postgresql"
            )

        except ValueError as error:

            st.error(str(error))

        except (psycopg.Error, RuntimeError):

            st.error(
                "No fue posible ejecutar la consulta SQL."
            )


# muestra las agregaciones de MongoDB
def mostrar_consultas_mongodb():

    st.subheader("Agregaciones de MongoDB")

    disponible = MongoDBConfig.esta_configurado()

    if not disponible:

        st.warning(
            "Configuracion de MongoDB pendiente."
        )

    consulta = st.selectbox(
        "Selecciona un pipeline de agregacion",
        list(CONSULTAS_MONGO.keys()),
        key="seleccion_mongo"
    )

    funcion, descripcion = CONSULTAS_MONGO[consulta]

    st.info(descripcion)

    with st.form("formulario_consulta_mongo"):

        room_id = st.text_input(
            "Identificador de la sala (opcional)"
        )

        columna1, columna2 = st.columns(2)

        with columna1:

            fecha_inicial = st.date_input(
                "Fecha inicial",
                value=None,
                key="mongo_fecha_inicial"
            )

        with columna2:

            fecha_final = st.date_input(
                "Fecha final",
                value=None,
                key="mongo_fecha_final"
            )

        st.caption(
            "Las fechas se interpretan en UTC."
        )

        ejecutar = st.form_submit_button(
            "Ejecutar agregacion",
            disabled=not disponible
        )

    if ejecutar:

        try:

            with st.spinner("Ejecutando pipeline..."):

                resultados = funcion(
                    room_id,
                    fecha_inicial,
                    fecha_final
                )

            mostrar_resultados(
                resultados,
                "mongodb"
            )

        except ValueError as error:

            st.error(str(error))

        except (PyMongoError, RuntimeError):

            st.error(
                "No fue posible ejecutar la agregacion."
            )


# muestra la interfaz principal de consultas
def mostrar_consultas():

    st.title("Consultas avanzadas")

    st.caption(
        "Analisis de informacion relacional y documental"
    )

    st.info(
        "Este modulo es de solo lectura. "
        "No modifica registros ni documentos."
    )

    st.divider()

    postgresql, mongodb = st.tabs(
        ["PostgreSQL", "MongoDB"]
    )

    with postgresql:

        mostrar_consultas_postgresql()

    with mongodb:

        mostrar_consultas_mongodb()
