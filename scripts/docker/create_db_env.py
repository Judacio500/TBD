"""Generate independent local database passwords without printing or committing them."""
from pathlib import Path
import os
import secrets

ROOT = Path(__file__).resolve().parents[2]
DIRECTORY = ROOT / "config" / "local-db"


def write_env(path, values):
    # Exclusive creation prevents accidental credential rotation.
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w", newline="\n") as stream:
        for key, value in values.items():
            stream.write(f"{key}='{value}'\n")


def main():
    DIRECTORY.mkdir(parents=True, exist_ok=True)
    if not (DIRECTORY / ".gitignore").is_file():
        raise SystemExit("Missing local credential .gitignore; refusing to generate secrets")
    names = ("compose.env", "server.env", "panel.env", "readonly.env")
    paths = [DIRECTORY / name for name in names]
    if any(path.exists() for path in paths):
        raise SystemExit("Credential files already exist; keep them with the existing database volumes")
    passwords = {
        f"{engine}_{role}_PASSWORD": secrets.token_hex(32)
        for engine in ("PG", "MONGO")
        for role in ("ROOT", "SERVER", "ADMIN", "READONLY")
    }

    def mongo_uri(role):
        return (f"mongodb://yah_{role.lower()}:{passwords[f'MONGO_{role}_PASSWORD']}"
                "@127.0.0.1:27017/yah_platform?authSource=yah_platform")

    def pg_dsn(role):
        return (f"host=127.0.0.1 port=5432 dbname=yah_platform user=yah_{role.lower()} "
                f"password={passwords[f'PG_{role}_PASSWORD']}")

    write_env(paths[0], passwords)
    write_env(paths[1], {
        "YAH_PG_URL": "jdbc:postgresql://127.0.0.1:5432/yah_platform",
        "YAH_PG_USER": "yah_server",
        "YAH_PG_PASSWORD": passwords["PG_SERVER_PASSWORD"],
        "YAH_MONGO_URI": mongo_uri("SERVER"),
        "YAH_PACKAGES_ROOT": "packages",
    })
    write_env(paths[2], {
        "YAH_PG_ADMIN_DSN": pg_dsn("ADMIN"),
        "YAH_MONGO_ADMIN_URI": mongo_uri("ADMIN"),
    })
    write_env(paths[3], {
        "YAH_PG_READONLY_DSN": pg_dsn("READONLY"),
        "YAH_MONGO_READONLY_URI": mongo_uri("READONLY"),
    })
    print("Created four local credential files under config/local-db/ (not for Git).")


if __name__ == "__main__":
    main()
