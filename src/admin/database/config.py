import os
from pathlib import Path
from dotenv import load_dotenv


# obtiene la ruta principal del panel administrativo
BASE_DIR = Path(__file__).resolve().parent.parent

# carga las variables del archivo .env
load_dotenv(BASE_DIR / ".env", override=False)


# configuracion de PostgreSQL
class PostgreSQLConfig:

    HOST = os.getenv("POSTGRES_HOST", "localhost")
    PORT = int(os.getenv("POSTGRES_PORT", "5432"))
    DATABASE = os.getenv("POSTGRES_DB", "yah_platform")
    USER = os.getenv("POSTGRES_USER", "yah_admin")
    PASSWORD = os.getenv("POSTGRES_PASSWORD", "")
    SCHEMA = os.getenv("POSTGRES_SCHEMA", "yah")
    SSLMODE = os.getenv("POSTGRES_SSLMODE", "verify-full")

    # tiempo limite para establecer la conexion
    TIMEOUT = 5

    # comprueba que la configuracion este completa
    @classmethod
    def esta_configurado(cls):

        return bool(
            cls.HOST
            and 1 <= cls.PORT <= 65535
            and cls.DATABASE
            and cls.USER
            and cls.PASSWORD
            and cls.SCHEMA
            and cls.SSLMODE in (
                "disable",
                "allow",
                "prefer",
                "require",
                "verify-ca",
                "verify-full"
            )
        )


# configuracion de MongoDB
class MongoDBConfig:

    URI = os.getenv("MONGO_URI", "")
    DATABASE = os.getenv("MONGO_DB", "yah_platform")

    # tiempo limite de conexion en milisegundos
    TIMEOUT = 5000

    # comprueba que la configuracion este completa
    @classmethod
    def esta_configurado(cls):

        return bool(
            cls.URI
            and cls.DATABASE
            and cls.URI.startswith(
                ("mongodb://", "mongodb+srv://")
            )
        )


# configuracion general de la aplicacion
class AppConfig:

    ENVIRONMENT = os.getenv("APP_ENV", "development")
