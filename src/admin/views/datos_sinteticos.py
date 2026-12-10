"""Vista de datos sinteticos: operaciones exclusivas del entorno local de prueba."""
import json
import threading
from urllib.parse import urlsplit

import streamlit as st
from psycopg import sql

from database.config import PostgreSQLConfig, MongoDBConfig
from scripts import generador, cargar_postgresql as pg, cargar_mongodb as mg
from scripts.limpiar_datos import limpiar_datos
from preparar_bda import comprobar_env, verificar_autenticacion, verificar_panel

BASE = 'yah_platform_test'


@st.cache_resource
def bloqueo_operaciones():
    return threading.Lock()


def comprobar_entorno():
    # Comprueba configuracion efectiva, no solo los valores del archivo .env.
    comprobar_env()
    if (PostgreSQLConfig.HOST != '127.0.0.1'
            or PostgreSQLConfig.PORT != 5432
            or PostgreSQLConfig.DATABASE != BASE
            or PostgreSQLConfig.USER != 'yah_test_admin'
            or PostgreSQLConfig.SCHEMA != 'yah'):
        raise RuntimeError('PostgreSQL no corresponde al entorno local de prueba.')
    uri = urlsplit(MongoDBConfig.URI)
    if (uri.scheme != 'mongodb' or uri.hostname != '127.0.0.1'
            or uri.port != 27017 or MongoDBConfig.DATABASE != BASE
            or uri.username != 'yah_test_admin'):
        raise RuntimeError('MongoDB no corresponde al entorno local de prueba.')
    if not pg.esta_configurado() or not mg.esta_configurado():
        raise RuntimeError('Faltan las credenciales del cargador de prueba.')
    verificar_autenticacion()
    verificar_panel()


def comprobar_vacio():
    # No sobrescribe ni mezcla datos ya existentes.
    with pg.obtener_conexion_prueba() as con, con.cursor() as cur:
        pg.verificar_destino(cur)
        for tabla, columnas in pg.TABLAS.items():
            cur.execute(sql.SQL('SELECT EXISTS (SELECT {} FROM yah.{})').format(
                sql.Identifier(columnas[0]), sql.Identifier(tabla)))
            if cur.fetchone()[0]:
                raise RuntimeError('PostgreSQL contiene datos. No se realizara otra carga.')
    with mg.obtener_cliente_prueba() as cliente:
        db = cliente[BASE]
        mg.verificar_destino(db)
        for nombre in mg.COLECCIONES:
            if db[nombre].find_one({}, {'_id': 1}) is not None:
                raise RuntimeError('MongoDB contiene datos. No se realizara otra carga.')


def cargar_conjunto(datos):
    with bloqueo_operaciones():
        comprobar_entorno()
        pg.validar_datos(datos)
        mg.validar_datos(datos)
        comprobar_vacio()
        # No hay transaccion distribuida: si falla MongoDB, SQL puede quedar cargado.
        resumen_pg = pg.cargar_datos(datos)
        resumen_mg = mg.cargar_datos(datos)
        return {'postgresql': resumen_pg, 'mongodb': resumen_mg}


def recuperar_conjunto(parametros, confirmar=False):
    with bloqueo_operaciones():
        comprobar_entorno()
        # El servicio verifica los registros completos antes de eliminarlos.
        return limpiar_datos(**parametros, confirmar=confirmar)


def mostrar_resumen(resumen):
    total_pg = sum(resumen['postgresql'].values())
    total_mg = sum(resumen['mongodb'].values())
    a, b, c = st.columns(3)
    a.metric('Registros SQL', total_pg)
    b.metric('Documentos MongoDB', total_mg)
    c.metric('Total de datos', total_pg + total_mg)
    a, b = st.columns(2)
    for columna, motor in ((a, 'postgresql'), (b, 'mongodb')):
        with columna:
            st.markdown('**' + motor + '**')
            st.dataframe([{'Recurso': k, 'Cantidad': v} for k, v in resumen[motor].items()], hide_index=True)


def mostrar_configuracion():
    st.subheader('Entorno de pruebas')
    a, b = st.columns(2)
    for columna, nombre, modulo in ((a, 'PostgreSQL', pg), (b, 'MongoDB', mg)):
        with columna:
            st.markdown('**' + nombre + '**')
            st.code(BASE)
            if modulo.esta_configurado():
                st.success('Credencial del cargador configurada.')
            else:
                st.warning('Credencial del cargador pendiente.')
    st.caption('Las conexiones, la autenticacion y el destino se verifican antes de cada operacion.')


def mostrar_generador():
    st.subheader('Generar datos sinteticos')
    with st.form('formulario_datos_sinteticos'):
        a, b = st.columns(2)
        with a:
            usuarios = st.number_input('Cantidad de usuarios', 2, 500, 20, step=1)
            videojuegos = st.number_input('Cantidad de videojuegos', 1, 20, 3, step=1)
        with b:
            partidas = st.number_input('Cantidad de partidas', 1, 1000, 60, step=1)
            semilla = st.number_input('Semilla del generador', 0, 4294967295, 42, step=1)
        generar = st.form_submit_button('Generar datos')
    if generar:
        for clave in ('datos_sinteticos', 'parametros_sinteticos', 'revision_limpieza', 'resultado_carga'):
            st.session_state.pop(clave, None)
        parametros = dict(usuarios=usuarios, videojuegos=videojuegos, partidas=partidas, semilla=semilla)
        try:
            datos = generador.generar_datos(**parametros)
            pg.validar_datos(datos)
            mg.validar_datos(datos)
            st.session_state['datos_sinteticos'] = datos
            st.session_state['parametros_sinteticos'] = parametros
            st.success('Datos generados y validados en memoria.')
        except ValueError as error:
            st.error(str(error))


def mostrar_vista_previa(datos):
    st.subheader('Vista previa')
    motor = st.selectbox('Selecciona el motor', ['postgresql', 'mongodb'], key='motor_datos_sinteticos')
    recurso = st.selectbox('Selecciona una tabla o coleccion', list(datos[motor]), key=f'recurso_sintetico_{motor}')
    registros = datos[motor][recurso]
    st.write(f'Total de registros: {len(registros)}')
    st.code(json.dumps(registros[:5], indent=4, ensure_ascii=False, default=str), language='json')


def mostrar_error(error):
    # No mostrar mensajes de drivers que pudieran incluir datos de conexion.
    st.error(f'Operacion detenida ({type(error).__name__}). Comprueba el estado de ambas bases antes de repetirla.')
    # Los mensajes RuntimeError de nuestras verificaciones son deliberadamente no sensibles.
    if type(error) is RuntimeError:
        st.warning(str(error))


def mostrar_operaciones(datos, parametros):
    st.subheader('Carga en bases de datos de prueba')
    disponible = pg.esta_configurado() and mg.esta_configurado()
    st.info('Solo se permite cargar en las bases locales yah_platform_test cuando ambas estan vacias. No se sobrescriben datos.')
    with st.form('confirmacion_carga_sintetica', clear_on_submit=True):
        confirmar = st.checkbox('Confirmo la insercion del conjunto generado en las bases de prueba.')
        cargar = st.form_submit_button('Cargar datos en PostgreSQL y MongoDB', disabled=not disponible)
    if cargar:
        st.session_state.pop('revision_limpieza', None)
        st.session_state.pop('resultado_carga', None)
        if not confirmar:
            st.warning('Confirma la carga antes de continuar.')
        else:
            try:
                with st.spinner('Comprobando destinos e insertando datos...'):
                    st.session_state['resultado_carga'] = cargar_conjunto(datos)
                st.success('Carga completada en ambos motores.')
            except Exception as error:
                mostrar_error(error)
    if 'resultado_carga' in st.session_state:
        mostrar_resumen(st.session_state['resultado_carga'])

    st.divider()
    st.subheader('Limpieza y recuperacion de cargas')
    st.warning('Usa exactamente la semilla y cantidades originales. No ejecutes esta operacion junto con otras cargas o modificaciones. La limpieza entre motores no es atomica.')
    if st.button('Comprobar datos almacenados (sin eliminar)', disabled=not disponible):
        st.session_state.pop('revision_limpieza', None)
        try:
            with st.spinner('Verificando registros existentes...'):
                resumen = recuperar_conjunto(parametros, confirmar=False)
            st.session_state['revision_limpieza'] = resumen
            st.success('Comprobacion finalizada. No se elimino informacion.')
        except Exception as error:
            mostrar_error(error)
    revision = st.session_state.get('revision_limpieza')
    if revision is not None:
        mostrar_resumen(revision)
        total = sum(sum(r.values()) for r in revision.values())
        if total:
            with st.form('confirmacion_limpieza_sintetica', clear_on_submit=True):
                frase = st.text_input('Escribe ELIMINAR PRUEBA para confirmar la eliminacion definitiva.')
                eliminar = st.form_submit_button('Eliminar conjunto sintetico verificado', disabled=not disponible)
            if eliminar:
                if frase != 'ELIMINAR PRUEBA':
                    st.warning('Confirmacion incorrecta. No se elimino informacion.')
                else:
                    st.session_state.pop('revision_limpieza', None)
                    st.session_state.pop('resultado_carga', None)
                    try:
                        with st.spinner('Verificando nuevamente y limpiando...'):
                            resumen = recuperar_conjunto(parametros, confirmar=True)
                        st.success('Limpieza completada en ambos motores.')
                        mostrar_resumen(resumen)
                    except Exception as error:
                        mostrar_error(error)
        else:
            st.info('No se encontraron registros de este conjunto para eliminar.')


def mostrar_datos_sinteticos():
    st.title('Datos sinteticos')
    st.caption('Generacion reproducible y carga exclusiva para pruebas de BDA')
    mostrar_configuracion()
    st.divider()
    mostrar_generador()
    datos = st.session_state.get('datos_sinteticos')
    if datos is None:
        return
    parametros = st.session_state['parametros_sinteticos']
    st.divider()
    st.subheader('Resumen de datos generados')
    st.caption(f"Semilla utilizada: {parametros['semilla']}")
    mostrar_resumen(generador.obtener_resumen(datos))
    st.divider()
    mostrar_vista_previa(datos)
    st.divider()
    mostrar_operaciones(datos, parametros)
    if st.button('Limpiar vista previa (solo memoria)'):
        for clave in ('datos_sinteticos', 'parametros_sinteticos', 'revision_limpieza', 'resultado_carga'):
            st.session_state.pop(clave, None)
        st.rerun()
