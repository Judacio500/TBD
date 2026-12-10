import json
import streamlit as st

from scripts import generador
from scripts import cargar_postgresql
from scripts import cargar_mongodb


# muestra la configuracion de las bases de prueba
def mostrar_configuracion():

    st.subheader("Entorno de pruebas")

    columna1, columna2 = st.columns(2)

    with columna1:

        st.markdown("**PostgreSQL**")

        st.code("yah_platform_test")

        if cargar_postgresql.esta_configurado():

            st.success("Credencial configurada.")

        else:

            st.warning("Credencial pendiente.")

    with columna2:

        st.markdown("**MongoDB**")

        st.code("yah_platform_test")

        if cargar_mongodb.esta_configurado():

            st.success("Credencial configurada.")

        else:

            st.warning("Credencial pendiente.")

    st.caption(
        "La configuracion de credenciales no garantiza "
        "que las conexiones esten disponibles."
    )


# permite seleccionar los parametros del generador
def mostrar_generador():

    st.subheader("Generar datos sinteticos")

    with st.form("formulario_datos_sinteticos"):

        columna1, columna2 = st.columns(2)

        with columna1:

            usuarios = st.number_input(
                "Cantidad de usuarios",
                min_value=2,
                max_value=500,
                value=20,
                step=1
            )

            videojuegos = st.number_input(
                "Cantidad de videojuegos",
                min_value=1,
                max_value=20,
                value=3,
                step=1
            )

        with columna2:

            partidas = st.number_input(
                "Cantidad de partidas",
                min_value=1,
                max_value=1000,
                value=60,
                step=1
            )

            semilla = st.number_input(
                "Semilla del generador",
                min_value=0,
                max_value=4294967295,
                value=42,
                step=1
            )

        st.caption(
            "La misma semilla y las mismas cantidades "
            "permiten reproducir el conjunto de datos."
        )

        generar = st.form_submit_button(
            "Generar datos"
        )

    if generar:

        # elimina cualquier vista previa anterior
        st.session_state.pop(
            "datos_sinteticos",
            None
        )

        st.session_state.pop(
            "parametros_sinteticos",
            None
        )

        try:

            with st.spinner("Generando y validando datos..."):

                datos = generador.generar_datos(
                    usuarios,
                    videojuegos,
                    partidas,
                    semilla
                )

                # valida los registros de PostgreSQL
                cargar_postgresql.validar_datos(datos)

                # valida los documentos de MongoDB
                cargar_mongodb.validar_datos(datos)

                # conserva los datos durante la sesion
                st.session_state["datos_sinteticos"] = datos

                st.session_state["parametros_sinteticos"] = {
                    "usuarios": usuarios,
                    "videojuegos": videojuegos,
                    "partidas": partidas,
                    "semilla": semilla
                }

            st.success(
                "Datos generados y validados correctamente."
            )

        except ValueError as error:

            st.error(str(error))


# muestra las cantidades generadas
def mostrar_resumen(datos):

    st.subheader("Resumen de datos generados")

    resumen = generador.obtener_resumen(datos)

    parametros = st.session_state[
        "parametros_sinteticos"
    ]

    st.caption(
        f"Semilla utilizada: {parametros['semilla']}"
    )

    total_sql = sum(
        resumen["postgresql"].values()
    )

    total_mongo = sum(
        resumen["mongodb"].values()
    )

    columna1, columna2, columna3 = st.columns(3)

    columna1.metric(
        "Registros SQL",
        total_sql
    )

    columna2.metric(
        "Documentos MongoDB",
        total_mongo
    )

    columna3.metric(
        "Total de datos",
        total_sql + total_mongo
    )

    columna4, columna5 = st.columns(2)

    with columna4:

        st.markdown("**PostgreSQL**")

        registros_sql = [
            {
                "Tabla": tabla,
                "Cantidad": cantidad
            }
            for tabla, cantidad in resumen["postgresql"].items()
        ]

        st.dataframe(
            registros_sql,
            hide_index=True
        )

    with columna5:

        st.markdown("**MongoDB**")

        registros_mongo = [
            {
                "Coleccion": coleccion,
                "Cantidad": cantidad
            }
            for coleccion, cantidad in resumen["mongodb"].items()
        ]

        st.dataframe(
            registros_mongo,
            hide_index=True
        )


# permite visualizar una muestra de los datos
def mostrar_vista_previa(datos):

    st.subheader("Vista previa")

    motor = st.selectbox(
        "Selecciona el motor",
        ["postgresql", "mongodb"],
        key="motor_datos_sinteticos"
    )

    recurso = st.selectbox(
        "Selecciona una tabla o coleccion",
        list(datos[motor].keys()),
        key=f"recurso_sintetico_{motor}"
    )

    registros = datos[motor][recurso]

    st.write(
        f"Total de registros: {len(registros)}"
    )

    # muestra solamente los primeros cinco registros
    muestra = registros[:5]

    st.code(
        json.dumps(
            muestra,
            indent=4,
            ensure_ascii=False,
            default=str
        ),
        language="json"
    )

    st.caption(
        "Se muestran hasta cinco registros de ejemplo."
    )


# muestra las opciones de almacenamiento
def mostrar_carga():

    st.subheader("Carga en bases de datos de prueba")

    st.warning(
        "La carga permanece deshabilitada hasta configurar "
        "y verificar las bases de datos de prueba y el "
        "mecanismo de recuperacion ante errores."
    )

    st.button(
        "Cargar datos en PostgreSQL y MongoDB",
        disabled=True
    )

    st.caption(
        "Los datos generados actualmente solo existen en memoria."
    )


# muestra la interfaz principal
def mostrar_datos_sinteticos():

    st.title("Datos sinteticos")

    st.caption(
        "Generacion de informacion ficticia "
        "para pruebas y analisis de bases de datos"
    )

    st.info(
        "Los datos sinteticos permiten probar consultas, "
        "rankings y estadisticas sin utilizar informacion real."
    )

    mostrar_configuracion()

    st.divider()

    mostrar_generador()

    # recupera los datos generados durante la sesion
    datos = st.session_state.get(
        "datos_sinteticos"
    )

    if datos is not None:

        st.divider()

        mostrar_resumen(datos)

        st.divider()

        mostrar_vista_previa(datos)

        st.divider()

        mostrar_carga()

        # elimina solamente los datos almacenados en memoria
        if st.button("Limpiar datos generados"):

            st.session_state.pop(
                "datos_sinteticos",
                None
            )

            st.session_state.pop(
                "parametros_sinteticos",
                None
            )

            st.rerun()
