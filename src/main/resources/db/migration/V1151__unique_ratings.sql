-- Fork (2026-12-06): one rating per user and title, and per season. Overlapping first saves (two quick taps, two tabs,
-- an API retry) could insert the same rating twice because nothing in the database stopped it.
--
-- First merge any duplicates: in each set the newest row (highest id, the one list progress already shows) keeps its
-- scores; it takes the earliest date (when the title was first rated) and, if it has no review, the review of the newest
-- older copy that has one. A show's rating keeps the row with a whole-show score (the newest one) if any. Then the shows
-- touched get their score recomputed (season average, else the whole-show score), and the unique indexes are added.
-- Safe to run again: with no duplicates every statement changes nothing.

-- Shows whose score must be recomputed after the merge.
CREATE TEMP TABLE v1151_shows ON COMMIT DROP AS
SELECT user_id, tv_show_id FROM tv_ratings GROUP BY user_id, tv_show_id HAVING COUNT(*) > 1
UNION
SELECT user_id, tv_show_id FROM season_ratings GROUP BY user_id, tv_show_id, season_number HAVING COUNT(*) > 1;

-- Movies
WITH dup AS (
    SELECT user_id, movie_id, MAX(id) AS keep_id, MIN(created_at_epoch_ms) AS first_at
    FROM movie_ratings GROUP BY user_id, movie_id HAVING COUNT(*) > 1
), src AS (
    SELECT dup.keep_id, dup.first_at,
           (SELECT o.id FROM movie_ratings o
            WHERE o.user_id = dup.user_id AND o.movie_id = dup.movie_id
              AND (o.review_title IS NOT NULL OR o.review_text IS NOT NULL)
            ORDER BY o.id DESC LIMIT 1) AS review_id
    FROM dup
)
UPDATE movie_ratings r
SET created_at_epoch_ms = src.first_at,
    review_title = CASE WHEN r.review_title IS NULL AND r.review_text IS NULL
                        THEN (SELECT o.review_title FROM movie_ratings o WHERE o.id = src.review_id) ELSE r.review_title END,
    review_text  = CASE WHEN r.review_title IS NULL AND r.review_text IS NULL
                        THEN (SELECT o.review_text FROM movie_ratings o WHERE o.id = src.review_id) ELSE r.review_text END
FROM src
WHERE r.id = src.keep_id;

DELETE FROM movie_ratings r USING movie_ratings n
WHERE n.user_id = r.user_id AND n.movie_id = r.movie_id AND n.id > r.id;

-- Seasons
WITH dup AS (
    SELECT user_id, tv_show_id, season_number, MAX(id) AS keep_id, MIN(created_at_epoch_ms) AS first_at
    FROM season_ratings GROUP BY user_id, tv_show_id, season_number HAVING COUNT(*) > 1
), src AS (
    SELECT dup.keep_id, dup.first_at,
           (SELECT o.id FROM season_ratings o
            WHERE o.user_id = dup.user_id AND o.tv_show_id = dup.tv_show_id AND o.season_number = dup.season_number
              AND (o.review_title IS NOT NULL OR o.review_text IS NOT NULL)
            ORDER BY o.id DESC LIMIT 1) AS review_id
    FROM dup
)
UPDATE season_ratings r
SET created_at_epoch_ms = src.first_at,
    review_title = CASE WHEN r.review_title IS NULL AND r.review_text IS NULL
                        THEN (SELECT o.review_title FROM season_ratings o WHERE o.id = src.review_id) ELSE r.review_title END,
    review_text  = CASE WHEN r.review_title IS NULL AND r.review_text IS NULL
                        THEN (SELECT o.review_text FROM season_ratings o WHERE o.id = src.review_id) ELSE r.review_text END
FROM src
WHERE r.id = src.keep_id;

DELETE FROM season_ratings r USING season_ratings n
WHERE n.user_id = r.user_id AND n.tv_show_id = r.tv_show_id AND n.season_number = r.season_number AND n.id > r.id;

-- Show ratings: keep the row with the newest whole-show score, else the newest row.
WITH ranked AS (
    SELECT id, user_id, tv_show_id,
           ROW_NUMBER() OVER (PARTITION BY user_id, tv_show_id
                              ORDER BY (show_score IS NOT NULL) DESC, COALESCE(show_rated_at_epoch_ms, 0) DESC, id DESC) AS pos,
           MIN(created_at_epoch_ms) OVER (PARTITION BY user_id, tv_show_id) AS first_at,
           COUNT(*) OVER (PARTITION BY user_id, tv_show_id) AS copies
    FROM tv_ratings
)
UPDATE tv_ratings t SET created_at_epoch_ms = ranked.first_at
FROM ranked
WHERE t.id = ranked.id AND ranked.pos = 1 AND ranked.copies > 1;

DELETE FROM tv_ratings t
USING (SELECT id, ROW_NUMBER() OVER (PARTITION BY user_id, tv_show_id
                                     ORDER BY (show_score IS NOT NULL) DESC, COALESCE(show_rated_at_epoch_ms, 0) DESC, id DESC) AS pos
       FROM tv_ratings) ranked
WHERE t.id = ranked.id AND ranked.pos > 1;

UPDATE tv_ratings tr
SET score = COALESCE((SELECT AVG(sr.score) FROM season_ratings sr
                      WHERE sr.user_id = tr.user_id AND sr.tv_show_id = tr.tv_show_id), tr.show_score)
FROM v1151_shows s
WHERE tr.user_id = s.user_id AND tr.tv_show_id = s.tv_show_id;

-- The guard. Saves upsert on these keys (movies) or take a per-show lock (TV), so a double tap updates instead of failing.
CREATE UNIQUE INDEX IF NOT EXISTS movie_ratings_user_movie_key ON movie_ratings (user_id, movie_id);
CREATE UNIQUE INDEX IF NOT EXISTS tv_ratings_user_show_key ON tv_ratings (user_id, tv_show_id);
CREATE UNIQUE INDEX IF NOT EXISTS season_ratings_user_show_season_key ON season_ratings (user_id, tv_show_id, season_number);
