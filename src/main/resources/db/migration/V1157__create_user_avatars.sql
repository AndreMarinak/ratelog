-- Profile pictures (fork, 2026-12-19; V1157 reserved). One row per user who uploaded a picture; removing it deletes the
-- row, deleting the user deletes it. image: the server's own re-encoding (a 256 x 256 JPEG, about 10-25 KB, no EXIF),
-- never the uploaded file. version: the first 16 hex characters of the image's SHA-256, used in the URL
-- (/avatar/{userId}?v=<version>) so a new picture gets a new URL and browsers can cache each one for a year.
-- Kept in Postgres, not on disk: Railway's disk is wiped on every deploy.
CREATE TABLE user_avatars (
  user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  image BYTEA NOT NULL,
  version VARCHAR(32) NOT NULL,
  updated_at_epoch_ms BIGINT NOT NULL
);
