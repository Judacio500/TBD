from datetime import datetime, time, timedelta, timezone

from database.mongodb import obtener_base_datos
from services.validaciones import validar_uuid
from queries.partidas import validar_fechas


# construye los filtros reutilizables de MongoDB
def construir_filtro(
    room_id="",
    fecha_inicial=None,
    fecha_final=None,
    campo_fecha="created_at"
):

    validar_fechas(fecha_inicial, fecha_final)

    filtro = {}

    # valida y filtra por identificador de sala
    if room_id:

        filtro["room_id"] = str(
            validar_uuid(room_id)
        )

    # construye el intervalo de fechas en UTC
    fechas = {}

    if fecha_inicial is not None:

        fechas["$gte"] = datetime.combine(
            fecha_inicial,
            time.min,
            tzinfo=timezone.utc
        )

    if fecha_final is not None:

        fechas["$lt"] = datetime.combine(
            fecha_final + timedelta(days=1),
            time.min,
            tzinfo=timezone.utc
        )

    if fechas:

        filtro[campo_fecha] = fechas

    return filtro


# ejecuta un pipeline de agregacion
def ejecutar_pipeline(coleccion, pipeline):

    with obtener_base_datos() as base_datos:

        resultado = base_datos[coleccion].aggregate(
            pipeline,
            maxTimeMS=5000
        )

        return list(resultado)


# consulta 1: cantidad de eventos por tipo
def eventos_por_tipo(
    room_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtro = construir_filtro(
        room_id,
        fecha_inicial,
        fecha_final
    )

    pipeline = [
        {
            "$match": filtro
        },
        {
            "$group": {
                "_id": "$name",
                "cantidad": {"$sum": 1}
            }
        },
        {
            "$project": {
                "_id": 0,
                "tipo_evento": "$_id",
                "cantidad": 1
            }
        },
        {
            "$sort": {
                "cantidad": -1,
                "tipo_evento": 1
            }
        },
        {
            "$limit": 500
        }
    ]

    return ejecutar_pipeline(
        "game_events",
        pipeline
    )


# consulta 2: eventos registrados por sala
def eventos_por_sala(
    room_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtro = construir_filtro(
        room_id,
        fecha_inicial,
        fecha_final
    )

    pipeline = [
        {
            "$match": filtro
        },
        {
            "$sort": {
                "created_at": -1,
                "_id": 1
            }
        },
        {
            "$limit": 500
        },
        {
            "$project": {
                "_id": 0,
                "event_id": "$_id",
                "room_id": 1,
                "tick": 1,
                "name": 1,
                "public": 1,
                "created_at": 1
            }
        }
    ]

    return ejecutar_pipeline(
        "game_events",
        pipeline
    )


# consulta 3: cantidad de eventos agrupados por fecha
def eventos_por_fecha(
    room_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtro = construir_filtro(
        room_id,
        fecha_inicial,
        fecha_final
    )

    pipeline = [
        {
            "$match": filtro
        },
        {
            "$group": {
                "_id": {
                    "$dateToString": {
                        "format": "%Y-%m-%d",
                        "date": "$created_at",
                        "timezone": "UTC"
                    }
                },
                "cantidad": {"$sum": 1}
            }
        },
        {
            "$project": {
                "_id": 0,
                "fecha": "$_id",
                "cantidad": 1
            }
        },
        {
            "$sort": {
                "fecha": 1
            }
        },
        {
            "$limit": 500
        }
    ]

    return ejecutar_pipeline(
        "game_events",
        pipeline
    )


# consulta 4: cantidad de snapshots por sala
def snapshots_por_sala(
    room_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtro = construir_filtro(
        room_id,
        fecha_inicial,
        fecha_final,
        campo_fecha="captured_at"
    )

    pipeline = [
        {
            "$match": filtro
        },
        {
            "$group": {
                "_id": "$room_id",
                "cantidad": {"$sum": 1},
                "primer_snapshot": {
                    "$min": "$captured_at"
                },
                "ultimo_snapshot": {
                    "$max": "$captured_at"
                }
            }
        },
        {
            "$project": {
                "_id": 0,
                "room_id": "$_id",
                "cantidad": 1,
                "primer_snapshot": 1,
                "ultimo_snapshot": 1
            }
        },
        {
            "$sort": {
                "cantidad": -1,
                "room_id": 1
            }
        },
        {
            "$limit": 500
        }
    ]

    return ejecutar_pipeline(
        "snapshots",
        pipeline
    )


# consulta 5: metricas de telemetria
def metricas_telemetria(
    room_id="",
    fecha_inicial=None,
    fecha_final=None
):

    filtro = construir_filtro(
        room_id,
        fecha_inicial,
        fecha_final,
        campo_fecha="recorded_at"
    )

    # considera solamente valores numericos
    filtro["value"] = {"$type": "number"}

    pipeline = [
        {
            "$match": filtro
        },
        {
            "$group": {
                "_id": {
                    "tipo": "$kind",
                    "unidad": "$unit"
                },
                "cantidad": {"$sum": 1},
                "promedio": {"$avg": "$value"},
                "minimo": {"$min": "$value"},
                "maximo": {"$max": "$value"}
            }
        },
        {
            "$project": {
                "_id": 0,
                "tipo": "$_id.tipo",
                "unidad": "$_id.unidad",
                "cantidad": 1,
                "promedio": {
                    "$round": ["$promedio", 2]
                },
                "minimo": 1,
                "maximo": 1
            }
        },
        {
            "$sort": {
                "tipo": 1,
                "unidad": 1
            }
        },
        {
            "$limit": 500
        }
    ]

    return ejecutar_pipeline(
        "telemetry",
        pipeline
    )
