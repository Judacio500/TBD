"""Pruebas CRUD locales de YAH ADMIN. Guardar junto a app.py.
No publica versiones ni modifica el conjunto sintetico existente.
"""
import json
import sys
from pathlib import Path
from uuid import uuid4
from urllib.parse import urlsplit, parse_qs

from dotenv import load_dotenv

BASE = 'yah_platform_test'
ADMIN = 'yah_test_admin'
RAIZ = Path(__file__).resolve().parent


def comprobar(condicion, mensaje):
    if not condicion:
        raise RuntimeError(mensaje)


def ok(mensaje):
    print('[OK] ' + mensaje)


def rechazar(funcion, texto, *args):
    try:
        funcion(*args)
    except ValueError as error:
        comprobar(texto.lower() in str(error).lower(),
                  'Rechazo diferente al esperado: ' + funcion.__name__)
        ok('Proteccion: ' + funcion.__name__)
    else:
        raise RuntimeError('No se rechazo: ' + funcion.__name__)


def main():
    # Verifica la configuracion antes de importar los servicios.
    from preparar_bda import comprobar_env, verificar_autenticacion, verificar_panel
    comprobar_env()
    load_dotenv(RAIZ / '.env', override=True)
    from database.config import PostgreSQLConfig as PG, MongoDBConfig as MG
    comprobar((PG.HOST, PG.PORT, PG.DATABASE, PG.USER, PG.SCHEMA) ==
              ('127.0.0.1', 5432, BASE, ADMIN, 'yah'), 'Destino SQL no autorizado.')
    uri = urlsplit(MG.URI)
    comprobar(uri.scheme == 'mongodb' and uri.hostname == '127.0.0.1'
              and uri.port == 27017 and uri.username == ADMIN
              and uri.path == '/' + BASE and MG.DATABASE == BASE
              and parse_qs(uri.query) == {'authSource': [BASE]},
              'Destino MongoDB no autorizado.')
    verificar_autenticacion()
    verificar_panel()
    from services import usuarios as u, videojuegos as g, versiones as v, mundos as w
    from scripts.generador import generar_manifest, generar_escena
    from views.inicio import obtener_indicadores_postgresql, obtener_indicadores_mongodb

    antes = (obtener_indicadores_postgresql(), obtener_indicadores_mongodb())
    sufijo = uuid4().hex[:16]
    nombre_usuario = 'crud_' + sufijo
    nombre_juego = 'CRUD temporal ' + sufijo
    version = '0.0.1-test'
    mundo_id = str(uuid4())
    usuario_id = None
    juego_id = None
    creado_version = False
    creado_mundo = False
    fallo = False
    try:
        # Usuarios: crear, consultar, actualizar, inactivar y eliminar.
        usuario_id = str(u.crear_usuario(nombre_usuario, uuid4().hex, 'player', True))
        comprobar(u.obtener_usuario(usuario_id)['username'] == nombre_usuario, 'Lectura de usuario incorrecta.')
        ok('Usuario creado y consultado')
        comprobar(u.modificar_usuario(usuario_id, nombre_usuario + '_e', 'player', True), 'No se modifico usuario.')
        comprobar(u.obtener_usuario(usuario_id)['username'] == nombre_usuario + '_e', 'Cambio no persistido.')
        comprobar(u.inactivar_usuario(usuario_id), 'No se inactivo usuario.')
        comprobar(u.obtener_usuario(usuario_id)['active'] is False, 'Inactivacion no persistida.')
        ok('Usuario modificado e inactivado')
        comprobar(u.eliminar_usuario(usuario_id), 'No se elimino usuario.')
        comprobar(u.obtener_usuario(usuario_id) is None, 'Usuario sigue registrado.')
        usuario_id = None
        ok('Usuario eliminado')

        # Catalogo: videojuego temporal, nunca los juegos sinteticos existentes.
        juego_id = str(g.crear_videojuego(nombre_juego, 'Prueba CRUD temporal', True))
        comprobar(g.obtener_videojuego(juego_id)['name'] == nombre_juego, 'Lectura de videojuego incorrecta.')
        ok('Videojuego creado y consultado')
        rechazar(g.eliminar_videojuego, 'desactivar', juego_id)
        comprobar(g.modificar_videojuego(juego_id, nombre_juego, 'Descripcion modificada', True), 'No se modifico videojuego.')
        comprobar(g.obtener_videojuego(juego_id)['description'] == 'Descripcion modificada', 'Cambio de videojuego no persistido.')
        comprobar(g.desactivar_videojuego(juego_id), 'No se desactivo videojuego.')
        comprobar(g.obtener_videojuego(juego_id)['active'] is False, 'Desactivacion no persistida.')
        ok('Videojuego modificado y desactivado')

        # Version y mundo: borrador, sin publicar ni crear historial.
        manifest = generar_manifest(juego_id, mundo_id, nombre_juego)
        manifest['game_version'] = version
        creado_version = v.crear_version(juego_id, version, mundo_id, json.dumps(manifest))
        comprobar(creado_version, 'No se creo version.')
        registro = v.obtener_version(juego_id, version)
        comprobar(registro['status'] == 'draft' and str(registro['world_id']) == mundo_id, 'Version incorrecta.')
        ok('Version creada y consultada')
        rechazar(g.eliminar_videojuego, 'versiones', juego_id)
        manifest['name'] = nombre_juego + ' editado'
        comprobar(v.modificar_version(juego_id, version, json.dumps(manifest)), 'No se modifico version.')
        comprobar(v.obtener_version(juego_id, version)['manifest']['name'] == manifest['name'], 'Manifest no persistido.')
        comprobar(not v.retirar_version(juego_id, version), 'Se retiro un borrador indebidamente.')
        ok('Version modificada; retiro de borrador rechazado')
        escena = generar_escena()
        resultado = w.crear_mundo(juego_id, version, json.dumps(escena))
        creado_mundo = True
        comprobar(str(resultado) == mundo_id and w.obtener_mundo(mundo_id)['scene'] == escena, 'Mundo incorrecto.')
        ok('Mundo creado y consultado')
        escena['player']['x'] = 3.0
        comprobar(w.modificar_mundo(mundo_id, json.dumps(escena)), 'No se modifico mundo.')
        comprobar(w.obtener_mundo(mundo_id)['scene'] == escena, 'Escena no persistida.')
        ok('Mundo modificado')
        rechazar(v.eliminar_version, 'mundo', juego_id, version)
    except Exception as error:
        fallo = True
        # No se muestran cadenas de conexion ni contrasenas.
        print('[ERROR]', type(error).__name__, 'codigo:', getattr(error, 'sqlstate', None) or getattr(error, 'code', None))
        if isinstance(error, RuntimeError):
            print(str(error))
    finally:
        # Solo se eliminan los IDs creados por esta ejecucion, en orden de dependencias.
        def limpiar(etiqueta, funcion, *args):
            nonlocal fallo
            try:
                comprobar(funcion(*args), 'No se pudo eliminar ' + etiqueta)
                ok('Limpieza: ' + etiqueta)
                return True
            except Exception as error:
                fallo = True
                print('[ERROR LIMPIEZA]', etiqueta, type(error).__name__)
                return False

        if creado_mundo:
            creado_mundo = not limpiar('mundo temporal', w.eliminar_mundo, mundo_id)
        if creado_version and not creado_mundo:
            creado_version = not limpiar('version temporal', v.eliminar_version, juego_id, version)
        if juego_id and not creado_version and not creado_mundo:
            try:
                g.desactivar_videojuego(juego_id)
                limpiar('videojuego temporal', g.eliminar_videojuego, juego_id)
            except Exception:
                fallo = True
                print('[ERROR LIMPIEZA] videojuego temporal')
        if usuario_id:
            limpiar('usuario temporal', u.eliminar_usuario, usuario_id)

    despues = (obtener_indicadores_postgresql(), obtener_indicadores_mongodb())
    comprobar(antes == despues, 'Los indicadores cambiaron; revisar registros temporales.')
    if fallo:
        print('PRUEBA INCOMPLETA. No repitas sin revisar el resultado.')
        return 1
    # Comprueba ausencia de los IDs conocidos despues de la limpieza.
    comprobar(g.obtener_videojuego(juego_id) is None, 'Videojuego temporal sigue presente.')
    comprobar(v.obtener_version(juego_id, version) is None, 'Version temporal sigue presente.')
    comprobar(w.obtener_mundo(mundo_id) is None, 'Mundo temporal sigue presente.')
    ok('Indicadores originales conservados; registros temporales eliminados')
    print('CRUD DE PRUEBA COMPLETADO. Publicacion definitiva no probada.')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except Exception as error:
        print('DETENIDO:', type(error).__name__)
        if isinstance(error, RuntimeError):
            print(str(error))
        sys.exit(1)
