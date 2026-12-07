# Deploying on Railway

The repo builds with its `Dockerfile` (see `railway.toml`). No SQL is needed: Flyway creates and migrates all tables on startup.

## 1. Services

In the Railway project:
1. **Postgres**: `+ New` → `Database` → `PostgreSQL`. Keep the service name `Postgres` (the variable references below use it).
2. **Ratelog**: the service deployed from GitHub repo `AndreMarinak/ratelog`, branch `master`.

## 2. Variables on the Ratelog service

| Variable | Value |
|---|---|
| `POSTGRES_HOST` | `${{Postgres.PGHOST}}` |
| `POSTGRES_PORT` | `${{Postgres.PGPORT}}` |
| `POSTGRES_DB` | `${{Postgres.PGDATABASE}}` |
| `POSTGRES_USER` | `${{Postgres.PGUSER}}` |
| `POSTGRES_PASSWORD` | `${{Postgres.PGPASSWORD}}` |
| `ADMIN_PASSWORD` | a password of 12+ characters; replaces the seeded `admin`/`admin` login on first start |
| `TMDB_API_KEY` | TMDB v3 "API Key" (32 characters). When set, it overrides the value in Admin > Configuration on every start |
| `PORT` | `8080` (pin it so it matches the domain's target port) |
| `MDBLIST_API_KEY` | optional: [MDBList](https://mdblist.com/preferences/) API key for IMDb / Rotten Tomatoes / Metacritic / Letterboxd scores on title pages (free tier: 1,000 requests/day; scores are cached). Without it the scores are hidden. Easier: paste the key on **Admin → Configuration** ("MDBList API key", like the TMDB key); a saved key wins over this variable and works without a redeploy. |
| `JAVA_TOOL_OPTIONS` | optional: `-XX:MaxRAMPercentage=75` |

Optional security settings (the defaults are right for Railway; see "Security hardening" in [decisions/security-and-limits.md](decisions/security-and-limits.md#security-hardening-2026-11-23)):

| Variable | Default | What it does |
|---|---|---|
| `RATELOG_RATE_LIMIT_ENABLED` | `true` | general "too many requests" limit per account (all its API tokens share it) / signed-out IP (`429` + `Retry-After`) |
| `RATELOG_RATE_LIMIT_READS_PER_MINUTE`, `RATELOG_RATE_LIMIT_READ_BURST` | `600`, `100` | read requests (GET) per minute, plus a burst |
| `RATELOG_RATE_LIMIT_WRITES_PER_MINUTE`, `RATELOG_RATE_LIMIT_WRITE_BURST` | `60`, `30` | writes (POST, PUT, PATCH, DELETE) per minute, plus a burst |
| `RATELOG_API_MAX_BODY_BYTES` | `1048576` | the largest `/api/v1` request body read (1 MB); bigger ones get `413 body_too_large` |
| `RATELOG_CLIENT_IP_STRATEGY` | `header` | how the client address for the sign-in lock and signed-out limits is found: `forwarded-for`, `header` or `socket` (see [Client address](#client-address)) |
| `RATELOG_CLIENT_IP_HEADER` | `X-Real-IP` | the header the `header` strategy reads |
| `RATELOG_TMDB_REQUESTS_PER_SECOND` | `40` | the whole app's TMDB budget (TMDB allows about 50 a second per IP) |
| `RATELOG_TMDB_MAX_WAIT_SECONDS` | `5` | how long a page waits for a TMDB slot before the "TMDB is busy" page / `503 tmdb_busy` |
| `RATELOG_MDBLIST_DAILY_LIMIT` | `1000` | only the "of 1,000" bar on Admin > Usage (MDBList free tier) |
| `RATELOG_TMDB_PER_ACCOUNT_IN_FLIGHT` | `4` | TMDB-using pages, searches and API calls one account may have running at once (`0` = no per-account limits) |
| `RATELOG_TMDB_PER_ACCOUNT_LAZY_IN_FLIGHT` | `4` | the same for a page's lazily loaded rows (related titles, For you, list suggestions, Discover rows), a pool of their own |
| `RATELOG_TMDB_PER_ACCOUNT_REQUESTS_PER_SECOND` | `20` | at most this many of the app's TMDB requests a second go to one account |
| `RATELOG_DB_POOL_SIZE`, `RATELOG_DB_CONNECTION_TIMEOUT_MS` | `10`, `5000` | database connections, and how long a request waits for a free one |
| `RATELOG_CSP_REPORT_ONLY` | `false` | `true` sends the Content-Security-Policy as report-only (browsers log violations instead of blocking): an escape hatch if a page breaks after a change |
| `RATELOG_FEATURES_TAGS` | `false` | `true` shows tags in the web UI |
| `RATELOG_FEATURES_PEOPLE` | `true` | cast and crew names link to person pages (`false` hides the links) |
| `SESSION_COOKIE_SECURE` | `true` | keep it on Railway; `false` only for signing in over plain http from another host |

## 3. Domain

Ratelog service → `Settings` → `Networking` → `Generate Domain` with **target port 8080**. Log in as `admin` with your `ADMIN_PASSWORD`.

A **502** from the domain means nothing healthy is listening: usually missing `POSTGRES_*` variables (the app crash-loops
trying `localhost:5432`), a target port that doesn't match `PORT`, or the app still starting (first boot takes about a minute).
Check the Deploy Logs for `Started RatelogApplicationKt` or the first `Caused by:` line.

## 4. Checks

- Deploy logs should show Flyway migrating to version `1000+` and `Started RatelogApplicationKt`.
- `https://<your-domain>/api/health` returns `{"status":"ok"}`.
- If logs warn that `admin` still uses the default password, `ADMIN_PASSWORD` was missing or under 12 characters: fix it and redeploy, or change the password in the UI right away.
- The first deploy log line `Starting RatelogApplicationKt ... using Java 21.0.X` shows the runtime version: it should match the pinned image in the `Dockerfile` (`21.0.13.1` or later). If it is older, redeploy with the build cache cleared.
- The container runs as an unprivileged user (uid 10001) since 2026-11-23. Nothing on Railway needs changing for it; the app only writes to `/tmp`.
- Response headers include `Content-Security-Policy`, `Referrer-Policy`, `Permissions-Policy` and `X-Frame-Options: DENY`, and the `JSESSIONID` cookie is `Secure; SameSite=Lax`.
- Sign-ins lock for 15 minutes after 10 wrong passwords for one username from one address (or 30 from one address); 50 for one username from anywhere lock it for browsers that have never signed in to it (a signed-in device keeps a cookie that skips that ceiling). The counts live in memory, so a redeploy clears them. Lock events are logged as `Sign-in locked for 15 minutes: ...` with a masked name and address. New and changed passwords need 8+ characters.
- Re-check the client address after moving hosts (next section); it was checked on 2026-12-07.

## Client address

The sign-in lock and the signed-out request limit count per client address. Railway documents an `X-Real-IP` header but not
whether its edge replaces one a client sends, nor how it fills `X-Forwarded-For`, so the strategy is a setting
(`RATELOG_CLIENT_IP_STRATEGY`, details in [decisions/security-and-limits.md](decisions/security-and-limits.md#limits-pass-2026-12-06)).
The default is `header` (`X-Real-IP`). Checked on Railway on 2026-12-07:
- The edge replaces an `X-Real-IP` the client sends with the real address.
- Its `X-Forwarded-For` is `<client>, <edge address>`, so `forwarded-for` would see Railway's edge for every visitor.

Re-check after moving hosts.

**Check it once** with an API token (Profile → key icon), from a device whose public address you know
(`curl -s https://api.ipify.org`):

```bash
curl -s -H "Authorization: Bearer $RATELOG_TOKEN" -H "X-Real-IP: 192.0.2.1" -H "X-Forwarded-For: 192.0.2.2" "$RATELOG_URL/api/v1/me/connection"
```

- `resolvedIp` is your real address (not `192.0.2.1`): **keep the default** (`header`; Railway as of 2026-12-07).
- `resolvedIp` is `192.0.2.1`: the proxy passes the header through. Use `forwarded-for` if `xForwardedFor` ends with your
  address, else `socket`.
- `resolvedIp` is `192.0.2.2`, or an address that is the same for every device (Railway's own): set
  the default `header` is not working here, so use `header` again only if `xRealIp` shows your real address (not `192.0.2.1`), i.e. the edge replaced
  the header you sent.
- Neither shows your real address: set `socket` (every visitor then shares one address: the per-address locks act like
  per-username ones again, which is safe but lets a stranger slow your sign-ins) and note it in `docs/bugs-and-issues.md`.

Changing the variable needs a redeploy (Railway restarts the service; the in-memory counts start empty).

## Reset the admin password

If you're locked out (e.g. `ADMIN_PASSWORD` was set to the wrong text on first start):
1. Generate a bcrypt hash for a new temporary password (Claude can do this; Spring's `BCrypt.hashpw(password, BCrypt.gensalt(10))`).
2. Railway → **Postgres** service → **Console** → `psql -U $PGUSER -d $PGDATABASE`, then at the `railway=#` prompt
   (not in the shell, which would mangle the `$` signs):
   ```sql
   UPDATE users SET password_hash = '<bcrypt hash>' WHERE username = 'admin';
   ```
   Expect `UPDATE 1`, then `\q`.
3. Log in with the temporary password and immediately change it (Profile → pencil).

## Back up an account

`tools/export-account.py` copies one account's data through the API (read-only) into `backups/<username>-<date>-<time>/`,
which `.gitignore` keeps out of git (the files are personal data; never commit or share them). Added 2026-11-24 at the
user's request ("make a copy of all my data so far and keep it git ignored in repo").

```
python tools/export-account.py --token-file path/to/token.txt          # live site by default
python tools/export-account.py --base http://localhost:8085 --token-file t.txt --out backups/test
```

- Token: Profile > key icon (`/settings/api`), in a file (`--token-file`) or `RATELOG_TOKEN`; it is never printed. Any token
  reads everything of its own account, so no special token is needed.
- Files: `ratings.json` (movies, shows with whole-show and season scores, detailed categories, reviews), `statuses.json`
  (statuses and `onWatchlist`), `lists.json` (your lists with their items in order), `saved_lists.json`, `tags.json`,
  `stats_all_time.json`, `me.json`, `ratings.csv` (one row per movie, show and season, for a spreadsheet) and
  `manifest.json` (time, server, counts).
- Not included (no API to read them): people you follow, titles followed for premieres, account settings, API tokens.
- This is not a database backup: for the whole site use Railway's Postgres backups.
