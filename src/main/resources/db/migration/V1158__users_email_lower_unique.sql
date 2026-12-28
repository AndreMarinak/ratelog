-- Fork (2026-12-28): emails are unique ignoring case (sign-in accepts the email in any capitals; the app checks it on
-- create and edit too). Like V1148 for usernames: added only when no two existing emails differ just by case, so this
-- migration never fails on existing data; if such a pair exists, sign-in resolves neither spelling (security/LoginName).
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM users GROUP BY LOWER(email) HAVING COUNT(*) > 1) THEN
        RAISE NOTICE 'users: emails that differ only by case exist; unique index on LOWER(email) not created';
    ELSE
        CREATE UNIQUE INDEX IF NOT EXISTS users_email_lower_key ON users (LOWER(email));
    END IF;
END
$$;
