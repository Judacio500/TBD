"""Publish one NEW game/version: Mongo scene first, then SQL transaction (C07/C08).
Run as the panel/admin roles. Does not overwrite existing worlds or manifests.
"""
import argparse
import hashlib
import json
import os
from datetime import datetime, timezone
from pathlib import Path, PurePosixPath
from uuid import UUID
import re
import psycopg
from psycopg.types.json import Jsonb
from pymongo import MongoClient


def canonical_uuid(text):
    if not isinstance(text, str) or str(UUID(text)) != text:
        raise ValueError("Expected canonical UUID")
    return UUID(text)


def relative_entry(root, value):
    if not isinstance(value, str) or "\\" in value or ":" in value:
        raise ValueError("Expected portable relative path")
    path = PurePosixPath(value)
    if path.is_absolute() or ".." in path.parts or not path.parts:
        raise ValueError("Unsafe package path")
    result = (root / path).resolve()
    if not result.is_relative_to(root):
        raise ValueError("Package entry escapes package root")
    return result


def load_json(path):
    def unique(pairs):
        result = {}
        for key, val in pairs:
            if key in result:
                raise ValueError("Duplicate JSON property")
            result[key] = val
        return result
    def invalid(value):
        raise ValueError("Invalid JSON number")
    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique, parse_constant=invalid)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("manifest", type=Path)
    parser.add_argument("scene", type=Path)
    parser.add_argument("--description", default="")
    parser.add_argument("--packages", type=Path, default=Path(os.getenv("YAH_PACKAGES_ROOT", "packages")))
    args = parser.parse_args()
    manifest = load_json(args.manifest)
    scene = load_json(args.scene)
    if not isinstance(manifest, dict) or not isinstance(scene, dict):
        raise ValueError("Manifest and scene must be objects")
    game_id = canonical_uuid(manifest["game_id"])
    world_id = canonical_uuid(manifest["world_id"])
    version = manifest["game_version"]
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,63}", version):
        raise ValueError("Invalid version")
    for key in ("name", "engine_version"):
        if not isinstance(manifest[key], str) or not manifest[key]:
            raise ValueError(f"Invalid {key}")
    for key, low, high in (("protocol_version",1,1),("input_schema_version",1,1),("max_players",1,2147483647),("tick_rate",1,120),("snapshot_rate",1,60)):
        val = manifest[key]
        if type(val) is not int or not low <= val <= high:
            raise ValueError(f"Invalid {key}")
    if manifest["snapshot_rate"] > manifest["tick_rate"]:
        raise ValueError("Invalid snapshot rate")
    package = (args.packages / str(game_id) / version).resolve()
    client = relative_entry(package, manifest["client_entry"])
    relative_entry(package, manifest["assets_dir"])
    binary = package / "server" / ("game_server.exe" if os.name == "nt" else "game_server")
    if not binary.is_file() or not client.is_file():
        raise ValueError("Install both client and server binaries in the package first")
    with client.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    if digest != manifest["client_sha256"]:
        raise ValueError("Client SHA-256 mismatch")
    # Do not print credentials. Check for SQL conflicts before writing Mongo, but SQL remains authoritative.
    with psycopg.connect(os.environ["YAH_PG_ADMIN_DSN"], connect_timeout=5) as sql:
        if sql.execute("SELECT 1 FROM game_versions WHERE game_id=%s AND (game_version=%s OR status='published')", (game_id,version)).fetchone():
            raise ValueError("Version already exists or another version is published")
        with MongoClient(os.environ["YAH_MONGO_ADMIN_URI"], serverSelectionTimeoutMS=5000) as mongo:
            mongo.yah_platform.worlds.insert_one({"_id":str(world_id),"game_id":str(game_id),"game_version":version,"scene":scene,"created_at":datetime.now(timezone.utc)})
        try:
            sql.execute("INSERT INTO games(game_id,name,description) VALUES(%s,%s,%s) ON CONFLICT(game_id) DO NOTHING", (game_id,manifest["name"],args.description))
            sql.execute("INSERT INTO game_versions(game_id,game_version,world_id,manifest,status) VALUES(%s,%s,%s,%s,'published')", (game_id,version,world_id,Jsonb(manifest)))
            sql.commit()
        except Exception:
            sql.rollback()
            print("SQL publication failed; Mongo world retained as an unpublished orphan for manual reconciliation.")
            raise
    print(f"Published {game_id}/{version}")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        # Driver exception strings may contain connection or data details.
        raise SystemExit(f"Publication failed: {type(error).__name__}") from None
