\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE g uuid := gen_random_uuid(); w uuid := gen_random_uuid(); r uuid := gen_random_uuid(); m uuid := gen_random_uuid(); u uuid := gen_random_uuid();
BEGIN
    INSERT INTO users(user_id,username,password_hash) VALUES(u,'qa_'||substr(replace(u::text,'-',''),1,20),'pbkdf2_sha256$600000$'||repeat('0',32)||'$'||repeat('0',64));
    INSERT INTO games(game_id,name,description) VALUES(g,'Rollback smoke','Temporary fixture');
    INSERT INTO game_versions(game_id,game_version,world_id,manifest,status) VALUES(g,'1.0.0',w,jsonb_build_object('game_id',g::text,'game_version','1.0.0','world_id',w::text),'published');
    INSERT INTO rooms(room_id,game_id,game_version,status,max_players) VALUES(r,g,'1.0.0','running',1);
    INSERT INTO matches(match_id,room_id,status) VALUES(m,r,'running');
    INSERT INTO match_players(match_id,user_id) VALUES(m,u);
    UPDATE match_players SET score=42,left_at=now() WHERE match_id=m AND user_id=u;
    UPDATE matches SET status='finished',ended_at=now() WHERE match_id=m;
    UPDATE rooms SET status='closed',closed_at=now() WHERE room_id=r;
    IF NOT EXISTS (SELECT 1 FROM match_players WHERE match_id=m AND score=42) THEN RAISE EXCEPTION 'Result missing'; END IF;
    BEGIN
        INSERT INTO game_versions(game_id,game_version,world_id,manifest,status) VALUES(g,'2.0.0',gen_random_uuid(),'{}','published');
        RAISE EXCEPTION 'Invalid version unexpectedly accepted';
    EXCEPTION WHEN check_violation OR unique_violation THEN NULL;
    END;
END $$;
ROLLBACK;
