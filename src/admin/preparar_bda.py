"""Herramienta local de pruebas YAH ADMIN. Guardar junto a app.py."""
import argparse
import os
import secrets
import subprocess
from getpass import getpass
from pathlib import Path
from urllib.parse import quote_plus

from dotenv import load_dotenv, set_key, dotenv_values
from pymongo import MongoClient
from pymongo.errors import OperationFailure

BASE = 'yah_platform_test'
ENV = Path(__file__).resolve().with_name('.env')
COLECCIONES = ('worlds', 'snapshots', 'game_events', 'telemetry')
HOST = '127.0.0.1'
ADMIN = 'yah_test_admin'
LOADER = 'yah_test_loader'
UUID = {'bsonType': 'string', 'pattern': '^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$'}
TEXTO = {'bsonType': 'string', 'minLength': 1}
FECHA = {'bsonType': 'date'}
LONG = {'bsonType': 'long', 'minimum': 0, 'maximum': 9007199254740991}
OBJ = {'bsonType': 'object'}


def cliente(**kwargs):
    return MongoClient(HOST, 27017, directConnection=True,
                       serverSelectionTimeoutMS=5000, connectTimeoutMS=5000,
                       socketTimeoutMS=15000, **kwargs)


def comprobar_env():
    if not ENV.is_file() or not ENV.with_name('app.py').is_file():
        raise RuntimeError('Guarda este script junto a app.py y .env.')
    cwd = ENV.parent
    if subprocess.run(['git', 'check-ignore', '--quiet', '.env'], cwd=cwd).returncode != 0:
        raise RuntimeError('Git no ignora .env; no se guardaran contrasenas.')
    if subprocess.run(['git', 'ls-files', '--error-unmatch', '.env'], cwd=cwd,
                      stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0:
        raise RuntimeError('.env esta versionado. Deten la operacion.')
    cfg = dotenv_values(ENV)
    esperados = {'POSTGRES_HOST': HOST, 'POSTGRES_PORT': '5432', 'POSTGRES_DB': BASE,
                 'POSTGRES_USER': ADMIN, 'POSTGRES_SCHEMA': 'yah'}
    if any(cfg.get(k) != v for k, v in esperados.items()):
        raise RuntimeError('La configuracion PostgreSQL no corresponde al entorno local de prueba.')


def guardar(clave, valor):
    set_key(str(ENV), clave, valor, quote_mode='always')
    os.environ[clave] = valor


def schema(propiedades, opcionales=()):
    return {'$jsonSchema': {'bsonType': 'object', 'required': [k for k in propiedades if k not in opcionales],
                            'properties': propiedades}}


def preparar():
    comprobar_env()
    with cliente() as c:
        opciones = c.admin.command('getCmdLineOpts')['parsed']
        net = opciones.get('net', {})
        bind = net.get('bindIp', '127.0.0.1')
        if net.get('bindIpAll') or not set(bind.split(',')) <= {'127.0.0.1', '::1', 'localhost'}:
            raise RuntimeError('MongoDB no esta limitado a localhost.')
        if opciones.get('security', {}).get('authorization') == 'enabled':
            raise RuntimeError('La autenticacion ya esta habilitada; no se modificara el servidor.')
        otras = set(c.list_database_names()) - {'admin', 'local', 'config'}
        if otras or c.admin.command({'usersInfo': {'forAllDBs': True}})['users']:
            raise RuntimeError('Ya existen bases o usuarios. No se modificaran.')
        db = c[BASE]
        clave_owner = getpass('Nueva contrasena del propietario MongoDB (minimo 16 caracteres): ')
        if len(clave_owner) < 16 or clave_owner != getpass('Repite la contrasena del propietario: '):
            raise RuntimeError('Contrasena corta o confirmacion incorrecta.')
        esquemas = {
            'worlds': schema({'_id': UUID, 'game_id': UUID, 'game_version': TEXTO, 'scene': OBJ, 'created_at': FECHA}),
            'snapshots': schema({'_id': UUID, 'room_id': UUID, 'seq': LONG, 'tick': LONG, 'world': OBJ, 'captured_at': FECHA}),
            'game_events': schema({'_id': UUID, 'room_id': UUID, 'tick': LONG, 'name': TEXTO, 'data': OBJ,
                                   'public': {'bsonType': 'bool'}, 'created_at': FECHA}),
            'telemetry': schema({'_id': UUID, 'room_id': UUID, 'kind': TEXTO,
                                 'value': {'bsonType': ['int', 'long', 'double'], 'minimum': -1.7976931348623157e308,
                                           'maximum': 1.7976931348623157e308},
                                 'unit': TEXTO, 'recorded_at': FECHA}, ('room_id',)),
        }
        for nombre, validador in esquemas.items():
            db.create_collection(nombre, validator=validador, validationLevel='strict', validationAction='error')
        db.worlds.create_index([('game_id', 1), ('game_version', 1)], unique=True)
        db.snapshots.create_index([('room_id', 1), ('seq', 1)], unique=True)
        db.game_events.create_index([('room_id', 1), ('created_at', 1)])
        db.telemetry.create_index([('room_id', 1), ('recorded_at', 1)])
        def privilegio(nombre, acciones):
            return {'resource': {'db': BASE, 'collection': nombre}, 'actions': acciones}
        db.command('createRole', 'yah_test_panel_role', privileges=[
            privilegio(n, ['find', 'insert', 'update', 'remove'] if n == 'worlds' else ['find'])
            for n in COLECCIONES], roles=[])
        db.command('createRole', 'yah_test_loader_role', privileges=[
            privilegio(n, ['find', 'insert', 'remove']) for n in COLECCIONES
        ] + [privilegio('', ['listCollections'])], roles=[])
        clave_admin, clave_loader = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        db.command('createUser', 'yah_test_owner', pwd=clave_owner, roles=[{'role': 'dbOwner', 'db': BASE}])
        db.command('createUser', ADMIN, pwd=clave_admin, roles=[{'role': 'yah_test_panel_role', 'db': BASE}])
        db.command('createUser', LOADER, pwd=clave_loader, roles=[{'role': 'yah_test_loader_role', 'db': BASE}])
        guardar('MONGO_URI', f'mongodb://{ADMIN}:{quote_plus(clave_admin)}@{HOST}:27017/{BASE}?authSource={BASE}')
        guardar('MONGO_DB', BASE)
        guardar('YAH_TEST_MONGO_PASSWORD', clave_loader)
        print('MongoDB: 4 colecciones, indices, 2 roles y 3 usuarios creados.')
        print('Credenciales del panel y cargador guardadas en .env. Falta activar authorization en mongod.cfg.')


def verificar_autenticacion():
    with cliente() as c:
        try:
            c[BASE].worlds.find_one({})
        except OperationFailure as error:
            if error.code != 13:
                raise
        else:
            raise RuntimeError('MongoDB permite lectura anonima. Activa authorization antes de cargar.')


def verificar_panel():
    from database.postgresql import ejecutar_consulta
    from database.mongodb import obtener_base_datos
    r = ejecutar_consulta('SELECT current_database() AS base, current_user AS usuario')[0]
    if r != {'base': BASE, 'usuario': ADMIN}:
        raise RuntimeError('Destino PostgreSQL del panel incorrecto.')
    with obtener_base_datos() as db:
        usuarios = db.command('connectionStatus')['authInfo']['authenticatedUsers']
        if db.name != BASE or usuarios != [{'user': ADMIN, 'db': BASE}]:
            raise RuntimeError('Destino MongoDB del panel incorrecto.')
        for n in COLECCIONES:
            db[n].find_one({}, {'_id': 1})
    print('Conexiones del panel verificadas.')


def probar():
    from queries import consultas_sql as s, consultas_mongo as m
    verificar_autenticacion()
    verificar_panel()
    funciones = [s.ranking_jugadores, s.duracion_promedio, s.participacion_jugadores,
                 s.actividad_por_fecha, s.partidas_por_videojuego, m.eventos_por_tipo,
                 m.eventos_por_sala, m.eventos_por_fecha, m.snapshots_por_sala, m.metricas_telemetria]
    for f in funciones:
        filas = f()
        if not filas:
            raise RuntimeError(f'{f.__name__}: sin resultados; revisa la carga.')
        print(f'{f.__name__}: {len(filas)} filas [OK]')
    print('10 consultas ejecutadas con resultados.')


def cargar():
    verificar_autenticacion()
    verificar_panel()
    clave = getpass('Contrasena PostgreSQL de yah_test_loader: ')
    if not clave:
        raise RuntimeError('Contrasena de cargador vacia.')
    os.environ['YAH_TEST_POSTGRES_PASSWORD'] = clave
    from scripts import generador, cargar_postgresql as pg, cargar_mongodb as mg
    from psycopg import sql
    datos = generador.generar_datos()
    pg.validar_datos(datos)
    mg.validar_datos(datos)
    # Comprobacion de destino y de que el entorno este vacio antes de cualquier insercion.
    with pg.obtener_conexion_prueba() as con, con.cursor() as cur:
        pg.verificar_destino(cur)
        for tabla, columnas in pg.TABLAS.items():
            cur.execute(sql.SQL('SELECT COUNT({}) FROM yah.{}').format(sql.Identifier(columnas[0]), sql.Identifier(tabla)))
            if cur.fetchone()[0] != 0:
                raise RuntimeError('PostgreSQL no esta vacio. No se insertara nada.')
    with mg.obtener_cliente_prueba() as c:
        db = c[BASE]
        mg.verificar_destino(db)
        for n in COLECCIONES:
            if db[n].count_documents({}, limit=1):
                raise RuntimeError('MongoDB no esta vacio. No se insertara nada.')
    guardar('YAH_TEST_POSTGRES_PASSWORD', clave)
    print('Insertando PostgreSQL...')
    print(pg.cargar_datos(datos))
    print('Insertando MongoDB...')
    print(mg.cargar_datos(datos))
    print('Carga completada:', generador.obtener_resumen(datos))
    probar()


def main():
    p = argparse.ArgumentParser()
    p.add_argument('accion', choices=['preparar', 'cargar', 'probar'])
    args = p.parse_args()
    try:
        comprobar_env()
        load_dotenv(ENV, override=True)
        {'preparar': preparar, 'cargar': cargar, 'probar': probar}[args.accion]()
    except Exception as error:
        # No imprimir excepciones de conexiones que puedan contener secretos.
        if isinstance(error, RuntimeError):
            print('DETENIDO:', error)
        else:
            print('DETENIDO:', type(error).__name__, 'codigo:', getattr(error, 'code', None) or getattr(error, 'sqlstate', None))
        print('No repitas una carga fallida sin revisar el estado de ambos motores.')
        raise SystemExit(1)


if __name__ == '__main__':
    main()
