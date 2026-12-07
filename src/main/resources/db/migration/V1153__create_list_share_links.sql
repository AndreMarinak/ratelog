-- Secret share links for your own lists (fork, private share links 2026-12-07; V1153-V1154 reserved). One row per list
-- whose owner turned link sharing on: "Turn off" deletes the row, "New link" replaces it, deleting the list deletes it.
-- token: the secret part of /s/{token} (128 random bits, base64url, 22 characters), kept so the owner's Share button and
-- the API can hand out the same link again. token_hash: its SHA-256 (hex); visitors are looked up by the hash, never by
-- the token, so the database comparison can't be timed to guess a token.
CREATE TABLE list_share_links (
  list_id BIGINT PRIMARY KEY REFERENCES custom_lists(id) ON DELETE CASCADE,
  token VARCHAR(64) NOT NULL,
  token_hash CHAR(64) NOT NULL UNIQUE,
  created_at_epoch_ms BIGINT NOT NULL
);
