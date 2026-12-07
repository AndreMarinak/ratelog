-- Fork (2026-12-06): usernames are unique ignoring case (the app checks it on create and rename too). Added only when
-- no two existing usernames differ just by case, so this migration never fails on existing data; if such a pair exists,
-- the app-level check still applies and a notice is logged by PostgreSQL.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM users GROUP BY LOWER(username) HAVING COUNT(*) > 1) THEN
        RAISE NOTICE 'users: usernames that differ only by case exist; unique index on LOWER(username) not created';
    ELSE
        CREATE UNIQUE INDEX IF NOT EXISTS users_username_lower_key ON users (LOWER(username));
    END IF;
END
$$;
