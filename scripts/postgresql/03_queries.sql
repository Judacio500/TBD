-- Ranking by game (finished matches only).
WITH totals AS (
    SELECT r.game_id,p.user_id,SUM(p.score) AS total_score,COUNT(*) AS matches_played
    FROM match_players p JOIN matches m USING(match_id) JOIN rooms r USING(room_id)
    WHERE m.status='finished' AND p.score IS NOT NULL GROUP BY r.game_id,p.user_id
)
SELECT g.name,u.username,t.total_score,t.matches_played,
       DENSE_RANK() OVER(PARTITION BY t.game_id ORDER BY t.total_score DESC) AS ranking
FROM totals t JOIN games g USING(game_id) JOIN public_users u USING(user_id)
ORDER BY g.name,ranking,u.username;
-- Match duration and participation by UTC day.
WITH per_match AS (
    SELECT m.match_id,r.game_id,(m.started_at AT TIME ZONE 'UTC')::date AS day,
           EXTRACT(EPOCH FROM m.ended_at-m.started_at) AS seconds,COUNT(p.user_id) AS players
    FROM matches m JOIN rooms r USING(room_id) LEFT JOIN match_players p USING(match_id)
    WHERE m.status='finished' GROUP BY m.match_id,r.game_id
), daily AS (
    SELECT game_id,day,COUNT(*) AS matches,AVG(seconds) AS avg_seconds,SUM(players) AS participations
    FROM per_match GROUP BY game_id,day
)
SELECT *,SUM(matches) OVER(PARTITION BY game_id ORDER BY day) AS cumulative_matches FROM daily ORDER BY game_id,day;
