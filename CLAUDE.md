# Ratelog (personal fork)

Fork of [golmenero/ratelog](https://github.com/golmenero/ratelog): self-hosted, Letterboxd-style ratings for movies and TV.
Kotlin 2.4 + Spring Boot 3.5 (Thymeleaf, Spring Data JDBC, Flyway, PostgreSQL), Arrow `Either` for errors, TMDB for metadata.
Live: https://ratelog-production.up.railway.app (Railway deploys `master` on every push).

## Agents (main session)

Never trade feature quality or the test rules below for speed or tokens (user, 2026-11-24).

1. **At most 3 coding agents at once** (research / list-import agents without builds may run alongside, 5 total). Queue new
   requests, tell the user what's queued, and start the next agent the moment one finishes. (6 at once maxed the laptop.)
2. **One small, specific feature per agent.** Never pile new requests onto a running agent; only a tiny tweak to the exact
   screen it is building, sent early. Big features split into phases, each its own commit and report.
3. **Time-box:** "commit a working checkpoint within 45 minutes, report within about 75". If late, tell it to wrap up.
4. **Model:** Opus for features (a new flow, migration, several layers, UI judgement); Sonnet for routine work with a precise
   spec (list imports, test upkeep, docs, small fixes with named files). Same bar for both; redo with Opus if shaky. Unsure: Opus.
5. **Do tiny fixes yourself** (a few lines in known files): an agent spends ~50k tokens reading before it writes.
6. **Brief with a context pack:** files to read and change, doc sections by heading, port and database, what's out of scope.
   Start each agent on the latest master in its own worktree (`../ratelog-worktrees/<name>`, branch `feat/<name>`); never two
   agents on the same files at once.
7. **Merge and ship continuously:** merge each finished branch right away with `--no-ff` (keep both sides of docs /
   `messages.properties` conflicts), test, push. Never more than 2 finished branches waiting.
8. **Status on request:** per agent, how long it has run, its stage, and what's queued.
9. **After each report or push batch,** if something wasted time or tokens or had to be redone and will come up again, fix
   the rule here (dated, with the why). Replace rules, don't pile them on; keep this file short. Every ~10 pushes a Sonnet agent
   checks `docs/` against the code by grepping and fixes stale statements (docs-only commit).

## Working efficiently (every session and agent)

The 2026-12-06 measurement: ~60% of the cost is re-reading the conversation each turn (agents reach 300-700k tokens), and
file reads were 86% of tool output. So:
- Find files in `docs/code-map.md`, then Grep; Read only the line ranges you need; never re-read a file after editing it.
  For decisions, read the `docs/design-decisions.md` index and only the `docs/decisions/<topic>.md` you need.
- Keep command output short: `-q`, log to a file, then `tail` / `grep` it.
- Long jobs: `run_in_background` with a `timeout` sized to the job (a hung run once left an agent idle 30 minutes), then wait
  for the notification. No sleep-poll loops. Never `npm ci` in a worktree (19 minutes once): use the main checkout's
  `tools/uitest`.
- Screenshots: read one only to judge a layout or a failure.
- Scripts go in your own scratchpad subfolder (`scratchpad/<agent-name>/`); the scratchpad is shared.
- **Clean up before reporting:** stop every app, browser and job you started and drop your database (an idle leftover job
  kept one agent alive 13 hours). **Only stop processes you started** (by PID or `browser.close()`), never by name or
  pattern: one agent once killed every test Chrome on the machine.
- **Reports:** at most ~250 words: commits, test counts, browser / matrix results, failures, open items, one screenshot folder.

## Secrets

All keys and passwords are in the git-ignored `.env` at the main checkout's root: `TMDB_API_KEY` (test key), `RATELOG_URL`,
`RATELOG_TOKEN` (andre, live), `RATELOG_ADMIN_TOKEN` (admin, live), `TMDB_TEST_USERNAME` / `_EMAIL` / `_PASSWORD`. Read them
inside a script (`set -a; . C:/Users/amari/Documents/GitHub/ratelog/.env; set +a`, also before `java -jar`: the app stores
the key on start). Never print, echo, `cat` or `SELECT` one, paste it into a command, or copy it between databases (a failed
insert once printed a key in its error).

## Documentation (required, same commit as the change)

| File | Update it when |
|---|---|
| [docs/design-decisions.md](docs/design-decisions.md) (index) + `docs/decisions/<topic>.md` | you choose how something works or looks: the decision **and why** (user request with date, data, trade-off) |
| [docs/bugs-and-issues.md](docs/bugs-and-issues.md) | you find a bug (cause + fix) or leave one open; also reported problems not reproduced, deploy hiccups, test flakes |
| [docs/roadmap.md](docs/roadmap.md) | a feature is requested, started or finished; migration ranges |
| [docs/api.md](docs/api.md) + `src/main/resources/api-guide.md` | any `/api/v1` endpoint, field, error code, rule or limit (keep both the same) |
| [docs/deploy-railway.md](docs/deploy-railway.md) | env vars, Railway setup or recovery steps |
| [docs/competitor-gaps.md](docs/competitor-gaps.md) | a researched gap is built or re-ranked |
| [docs/testing.md](docs/testing.md) | a browser suite, gate, step or the way tests run |
| [docs/code-map.md](docs/code-map.md) | a package, template, static file or test folder is added, moved or renamed |

Edit statements that are no longer true; a replaced decision stays, marked *(Superseded by ...)*. Record the user's requests
and preferences as decisions, dated. Nothing outside `docs/` except this file, `README.md`, upstream's `CHANGELOG.md` and
`tools/`. After a docs change: `python tools/check-doc-links.py` (0 broken links).

## Build and test

- Java 21. Maven: `C:/Users/amari/tools/apache-maven-3.9.11/bin/mvn` (not on PATH, no wrapper). `mvn -B -ntp -q test`: unit
  tests, no DB (in-memory fakes in `src/test/kotlin/org/ratelog/test/`, mockito-kotlin for `TmdbClient`). One class:
  `-Dtest=XxxTest -Dsurefire.failIfNoSpecifiedTests=false`. Use `clean package` after merges (stale Kotlin classes).
- Run locally: `docker compose up -d postgres`, `mvn -q -DskipTests package`, `POSTGRES_DB=<db> PORT=<port> java -jar
  target/ratelog-1.0-SNAPSHOT.jar` with `.env` loaded. Login `admin` / `admin`. Own database and port per agent.
- **Browser tests seed their own data** through the API (never rely on ids or titles in a database).
- **The Linux box runs tests fastest and keeps the laptop free** (docs/testing.md "Full matrix on the Linux box"). From a
  checkout in Git Bash, in the background: `RATELOG_BOX=andre-linux RATELOG_BOX_DIR=ratelog-work/matrix bash
  tools/boxmatrix/matrix.sh` ships the working tree (uncommitted changes too), builds, runs the unit tests, then every suite
  in Chrome 1440 / 1728 / 1536 @1.25 and WebKit 375 / 390 / 430, the tap check and the gates, in ~12 minutes. Narrow it with
  `--jobs gates`, `--suite x,y` or `--skip-tests`. Failures' logs and screenshots land in `tools/uitest/screenshots/box-<id>/`.

## Before every push (user: "don't compromise on tests")

The user uses a **laptop and an iPhone**: test those first, push, then the rest (2026-12-06).
1. Unit tests on a clean build, 0 failures.
2. **Release gate:** every changed page and flow in the real app on the laptop (Chrome **1536px @1.25**, the user's Windows
   laptop) and iPhone (WebKit `devices['iPhone 13']`): it works, fits, no console or CSP errors. A new or changed flow gets a
   gate in `tools/uitest/gates/` (it then runs in every matrix). On the box: `matrix.sh --jobs gates`.
3. Docs updated. Push `master`; confirm the deploy (`/api/health` plus something only the new version has).
4. **After the push:** the full matrix (above). Fix a failure in a follow-up push and log it in `docs/bugs-and-issues.md`.
   One matrix covering steps 1, 2 and 4 before the push is fine when it's no slower.
5. Update note: ONE file `../Movies/H-MMAM/PM_YYYY-MM-DD_UPDATES.md`. New entry on top, feature by feature (bold name, one
   line each), then one "Tested:" line; rename the file to this push's local time. Private, outside the repo.

## Code conventions (upstream's style)

- Vertical slices: `feature/action/XxxController.kt` -> `XxxHandler.kt` (returns `Either<XxxError, T>`, sealed errors) ->
  `XxxRepository` (interface + `Impl`) -> `XxxDAO.kt` (Spring Data JDBC entity + `CrudRepository`). Every new handler gets a
  unit test with the in-memory fakes.
- Value objects in `VOs.kt`; `MediaType` is `movie` / `tvshow`.
- UI strings in `messages.properties` (English; other languages fall back to it; append-only section per feature). Templates
  in `templates/`, modals in `templates/fragments/`. Icons: Lucide (`<i data-lucide="name">`).

## Fork rules

- **Migrations:** `V1000+` (`spring.flyway.out-of-order: true`), never edit an existing one; ranges in docs/roadmap.md.
- Prefer new files and packages over editing upstream files; keep upstream edits small (`@ControllerAdvice`, interceptors,
  repository decorators, one `th:replace` per template). Upstream: `git fetch upstream && git merge upstream/master`.
- JSON endpoints under `/api/v1/` in `org.ratelog.api`, covered by `ApiSecurityConfig` (token, stateless, no CSRF). Errors:
  `ApiException` / `badRequest()` / `notFound()`.
- **Small actions save in place** (`data-inplace="<regions>"`, `static/inplace.js`, a toast confirms); navigation loads a
  page. Add new actions to the audit table in [docs/decisions/navigation-and-reloads.md](docs/decisions/navigation-and-reloads.md#when-the-page-reloads-audit-2026-11-23).
- Feature flags: `ratelog.features.*` in `application.yml`, exposed by `system/FeatureFlagsAdvice.kt`.
- Buttons ignore `hidden` (base `button { display: inline-flex }`): add `&[hidden] { display: none }` to a toggled button.
- **Content-Security-Policy** (`security/SecurityHeaders.kt`): scripts, styles, fonts only from the app (no CDNs); images
  from the app, `data:`, `image.tmdb.org`, `i.ytimg.com`; iframes only `www.youtube-nocookie.com`. Static `.js` files, no
  inline `<script>` or `on*=` handlers.
- In-place `fetch` handlers cope with `429`: show the response's message as a toast, don't re-post.

## Importing lists for the user

Claude builds researched lists ("best heist films") and imports them. Full reference: [docs/api.md](docs/api.md).
1. Needs `RATELOG_URL` and `RATELOG_TOKEN` from `.env`; never print the token.
2. Each entry: **title + release year + type** (`movie` / `tv`); years settle remakes and same-name titles.
3. `POST /api/v1/lists` `{"name", "items": [{"title", "year", "type"}]}` (max 100 per request; more via
   `POST /api/v1/lists/{id}/items`). Items keep the order sent; fix it with `"position"`, `PATCH .../items/{type}/{tmdbId}`
   or `PUT .../order`; unranked collections get `"numbered": false`.
4. For `unresolved` (`ambiguous` / `not_found`), pick from `candidates` or `GET /api/v1/search?q=` and re-send
   `{"tmdbId", "type"}`. Never guess silently; tell the user what you couldn't place.
5. Report the summary and `$RATELOG_URL/list/{id}`.
6. Site-wide lists go on the **admin** account; only the main ones are made official (`PATCH /api/v1/lists/{id}`
   `{"isOfficial": true, "isPublic": true}`; a private official list stays hidden). The `andre` account only gets lists the
   user asks for.
