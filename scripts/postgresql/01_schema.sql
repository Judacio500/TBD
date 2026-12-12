\set ON_ERROR_STOP on
BEGIN;
CREATE TABLE users (
    user_id uuid PRIMARY KEY, username varchar(32) NOT NULL UNIQUE CHECK (username ~ '^[a-z0-9_]{3,32}$'),
    password_hash text NOT NULL CHECK (password_hash ~ '^pbkdf2_sha256\$600000\$[0-9a-f]{32}\$[0-9a-f]{64}$'),
    role text NOT NULL DEFAULT 'player' CHECK (role IN ('player','admin')), active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE games (
    game_id uuid PRIMARY KEY, name text NOT NULL, description text NOT NULL, active boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE game_versions (
    game_id uuid NOT NULL REFERENCES games ON DELETE RESTRICT, game_version text NOT NULL,
    world_id uuid NOT NULL UNIQUE, manifest jsonb NOT NULL,
    status text NOT NULL DEFAULT 'draft' CHECK (status IN ('draft','published','retired')),
    created_at timestamptz NOT NULL DEFAULT now(), PRIMARY KEY (game_id,game_version),
    CHECK (game_version ~ '^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$'),
    CHECK (jsonb_typeof(manifest) = 'object' AND manifest ?& ARRAY['game_id','game_version','world_id'] AND
           manifest->>'game_id' IS NOT DISTINCT FROM game_id::text AND
           manifest->>'game_version' IS NOT DISTINCT FROM game_version AND
           manifest->>'world_id' IS NOT DISTINCT FROM world_id::text)
);
CREATE UNIQUE INDEX one_published_version ON game_versions(game_id) WHERE status = 'published';
CREATE TABLE sessions (
    session_id uuid PRIMARY KEY, user_id uuid NOT NULL REFERENCES users ON DELETE RESTRICT,
    started_at timestamptz NOT NULL DEFAULT now(), ended_at timestamptz,
    status text NOT NULL CHECK (status IN ('active','closed')),
    CHECK ((status = 'active') = (ended_at IS NULL))
);
CREATE INDEX sessions_user_time ON sessions(user_id,started_at);
CREATE UNIQUE INDEX one_active_session ON sessions(user_id) WHERE status = 'active';
CREATE TABLE rooms (
    room_id uuid PRIMARY KEY, game_id uuid NOT NULL, game_version text NOT NULL,
    status text NOT NULL CHECK (status IN ('starting','running','closing','closed','failed')),
    created_at timestamptz NOT NULL DEFAULT now(), closed_at timestamptz, max_players integer NOT NULL CHECK (max_players > 0),
    FOREIGN KEY (game_id,game_version) REFERENCES game_versions ON DELETE RESTRICT,
    CHECK ((status IN ('closed','failed')) = (closed_at IS NOT NULL))
);
CREATE INDEX rooms_game_status ON rooms(game_id,status);
CREATE TABLE matches (
    match_id uuid PRIMARY KEY, room_id uuid NOT NULL UNIQUE REFERENCES rooms ON DELETE RESTRICT,
    started_at timestamptz NOT NULL DEFAULT now(), ended_at timestamptz,
    status text NOT NULL CHECK (status IN ('running','finished','aborted')),
    CHECK ((status = 'running') = (ended_at IS NULL))
);
CREATE INDEX matches_start ON matches(started_at);
CREATE TABLE match_players (
    match_id uuid NOT NULL REFERENCES matches ON DELETE RESTRICT, user_id uuid NOT NULL REFERENCES users ON DELETE RESTRICT,
    joined_at timestamptz NOT NULL DEFAULT now(), left_at timestamptz, score integer,
    PRIMARY KEY (match_id,user_id)
);
CREATE INDEX match_players_user ON match_players(user_id);
CREATE VIEW public_users AS SELECT user_id,username,role,active,created_at FROM users;
-- Published/retired versions are immutable except for the published -> retired transition.
CREATE FUNCTION guard_game_version() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.status <> 'draft' THEN RAISE EXCEPTION 'Only drafts may be deleted'; END IF;
        RETURN OLD;
    END IF;
    IF OLD.status <> 'draft' AND (NEW.game_id, NEW.game_version, NEW.world_id, NEW.manifest, NEW.created_at) IS DISTINCT FROM (OLD.game_id, OLD.game_version, OLD.world_id, OLD.manifest, OLD.created_at) THEN
        RAISE EXCEPTION 'Published or retired version is immutable';
    END IF;
    IF (OLD.status = 'retired' AND NEW.status <> 'retired') OR (OLD.status = 'published' AND NEW.status NOT IN ('published','retired')) THEN
        RAISE EXCEPTION 'Invalid version transition';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER immutable_game_version BEFORE UPDATE OR DELETE ON game_versions FOR EACH ROW EXECUTE FUNCTION guard_game_version();
COMMIT;
