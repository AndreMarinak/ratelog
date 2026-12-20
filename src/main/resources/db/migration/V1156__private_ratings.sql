-- Fork (2026-12-19): private ratings (user: "Allow checkbox for rating to be private").
-- A private rating still counts everywhere for its owner (their scores, Stats, For you, list progress, Seen), but no one
-- else sees it: not in followers' Community feed, not on the owner's profile as others see it, not in the People counts.
-- Privacy is per title: a movie's rating, and for a show the show's rating row, which covers the whole-show score and
-- every rated season (a season rating on its own would give the show's rating away).
ALTER TABLE movie_ratings ADD COLUMN IF NOT EXISTS is_private BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE tv_ratings ADD COLUMN IF NOT EXISTS is_private BOOLEAN NOT NULL DEFAULT FALSE;
