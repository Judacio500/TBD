\set ON_ERROR_STOP on
-- Run as schema owner, connected to yah_platform. Set passwords separately with psql \password.
BEGIN;
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='yah_server') THEN CREATE ROLE yah_server LOGIN; END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='yah_admin') THEN CREATE ROLE yah_admin LOGIN; END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='yah_readonly') THEN CREATE ROLE yah_readonly LOGIN; END IF;
END $$;
REVOKE ALL ON DATABASE yah_platform FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT CONNECT ON DATABASE yah_platform TO yah_server,yah_admin,yah_readonly;
GRANT USAGE ON SCHEMA public TO yah_server,yah_admin,yah_readonly;
GRANT SELECT ON users,games,game_versions,sessions,rooms,matches,match_players TO yah_server;
GRANT INSERT (user_id,username,password_hash,active) ON users TO yah_server;
GRANT INSERT,UPDATE ON sessions,rooms,matches,match_players TO yah_server;
GRANT SELECT ON public_users,games,game_versions,sessions,rooms,matches,match_players TO yah_admin,yah_readonly;
GRANT SELECT (user_id,username,role,active,created_at) ON users TO yah_admin;
GRANT INSERT (user_id,username,password_hash,role,active), UPDATE (username,password_hash,role,active) ON users TO yah_admin;
GRANT INSERT,UPDATE,DELETE ON games,game_versions TO yah_admin;
COMMIT;
