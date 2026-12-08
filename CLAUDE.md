# Ratelog (personal fork)

Fork of [golmenero/ratelog](https://github.com/golmenero/ratelog): self-hosted, Letterboxd-style ratings for movies and TV.
Kotlin 2.4 + Spring Boot 3.5 (Thymeleaf server-rendered UI, Spring Data JDBC, Flyway, PostgreSQL), Arrow `Either` for errors, TMDB for metadata.
Live: https://ratelog-production.up.railway.app (Railway deploys `master` on every push).

## TOP PRIORITY: run agents so work never backs up

The user wants many things built in parallel, but on 2026-11-23 six agents at once (each running Maven, a copy of the app and
Chrome) pushed this laptop to 100% CPU, a "small popup" agent took 2+ hours, and finished branches waited for each other. Rules:

1. **At most 3 coding agents at once.** Research / list-import agents (no builds) may run alongside, at most 5 agents total.
   New requests wait in a queue (tell the user what's queued); start the next agent the moment one finishes.
2. **One feature per agent, small and specific.** Never pile new requests onto a running agent. Only a tiny tweak to the exact
   screen it is building, sent early, may be added; anything else becomes its own queued agent.
3. **Time-box every agent:** the brief says "commit a working checkpoint within 45 minutes and report within about 75". Big
   features are split into phases, each its own commit and report. If an agent is late, tell it to wrap up and ship what works.
4. **Agents test their feature, then the suite once.** While building: the targeted unit tests. At the end: ONE full clean
   build (0 failures), a SHORT browser check of their feature on laptop (Chromium 1440) and iPhone (WebKit iPhone 13), which
   gates the release, and one run of the repo suite (`tools/uitest`, rule 12). The main session re-runs the suite after the push.
5. **Merge and ship continuously.** Merge each finished branch right away (keep both sides of docs / `messages.properties`
   conflicts), then one clean build + the laptop + iPhone gate, then push; the full walkthrough runs **after** the push (see
   "Before every push"). Never let more than 2 finished branches wait.
6. **Start agents from the latest master**, give each its own port and database, and don't run two agents on the same
   files at once (run them one after the other instead).
7. **Browser tests seed their own data** (create their own lists / ratings through the API, never rely on ids or titles left
   in a database), so they pass on any database and on a second run.
8. **Status on request:** for each agent, how long it has run, its stage (building / testing / docs / committed) and what's queued.

### Token efficiency (user, 2026-11-24: "do an analysis of why token usage is so high ... anything be more efficient?" then
"yes go ahead, use sonnet for the routine ones too, but make sure we DO NOT compromise on feature quality AT ALL")

Feature quality and the test rules below are never traded for tokens. These cut the waste around them:

9. **Model per agent.** Opus for features: anything with a new flow, data model / migration, several layers, or UI design
   judgement. Sonnet for routine work with a precise spec: list research and imports, test-suite upkeep, docs restructuring,
   and small fixes where the brief names the exact files and expected behaviour. A Sonnet agent meets the exact same bar
   (full clean build, browser check, repo suite, docs); if its result is shaky or misses the brief, redo it with Opus.
   When unsure, use Opus.
10. **Tiny fixes in the main session.** A change of a few lines in known files (a CSS tweak, one attribute, a label) is done
    directly by the main session (with the same tests before pushing) instead of starting an agent, which pays ~50k tokens of
    reading before it writes anything.
11. **Brief agents with a context pack:** the exact files to read and change, the relevant doc sections by heading, ports and
    DB names, and what is out of scope. Agents read `docs/code-map.md` first to find files (packages, templates, static, tests), then `docs/` sections they need (by heading), not whole files; for decisions they read the `docs/design-decisions.md` index and only the `docs/decisions/<topic>.md` files they need.
12. **One test path.** Agents run their own feature check plus `node tools/uitest/run.js` (the repo suite) once at the end; the
    main session runs the suite once per merged batch. No extra copies of walkthrough scripts. Read screenshots only to judge a
    layout or when a check fails, not one per step.
13. **Short reports:** at most ~250 words: commits, test counts, browser/suite results, failures and open items, and one
    screenshot folder path (no per-file lists).
14. **Clean up before reporting:** stop every app, browser and background job the agent started and drop its database. An agent
    that leaves a job running stays alive and keeps using tokens (one did: 723k tokens over 13 hours, mostly idle).
    **Only ever stop processes you started** (by the PID you launched, or `browser.close()`); never kill Chrome / java / node
    by name or command-line pattern: on 2026-11-24 one agent force-stopped every test Chrome on the machine and crashed the
    other agents' and the main session's suite runs.
    **Secrets come from the git-ignored `.env`, never from a database:** the main repo's `.env` holds every key and password
    (user 2026-12-07: "store passwords and keep api in env"): `TMDB_API_KEY` (the test key), `RATELOG_URL`, `RATELOG_TOKEN`
    (andre, live), `RATELOG_ADMIN_TOKEN` (admin, live), `TMDB_TEST_USERNAME` / `_EMAIL` / `_PASSWORD` (the TMDB test account).
    Read a value inside a script (`set -a; . .env`); never print one. Start a local app with it loaded
    (`set -a; . C:/Users/amari/Documents/GitHub/ratelog/.env; set +a` before `java -jar`; the app writes it into its own
    database on start). Never copy a key between databases, paste it into a command, `cat` / `SELECT` / echo it: on
    2026-12-07 an agent copying it between databases printed it in a failed insert's error message.
15. **Fresh main session per day:** start from a short handoff (what's live, what's queued, open questions) instead of carrying
    a whole long conversation forward.
16. **What the 2026-12-06 measurement showed** (69 agents + the main session since 2026-11-22): ~60% of the cost is re-reading
    the conversation every turn, so cost grows with turns × context size (agents reach 300-700k tokens). File reads were 86% of
    everything tools returned. So: find with Grep and Read only line ranges; don't re-read a file after editing it; keep command
    output short (`-q`, log to a file, `tail`/`grep`); wait for builds with `run_in_background` + one Monitor, not repeated sleep
    polls; never `npm ci` in a worktree (one took 19 minutes): run the main checkout's `tools/uitest/run.js` with `--base`.
    **Every background run gets a time limit** sized to the job (`timeout 900` for a build or a few suites, about
    `timeout 3300` for the full walkthrough, which takes about 35 minutes). On 2026-12-07 a suite run hung without
    exiting, so the agent waited idle for 30 minutes on a notification that never came.
    **Each agent keeps its scripts in its own scratchpad subfolder** (`scratchpad/<agent-name>/`): the scratchpad is shared,
    and on 2026-12-07 one audit agent overwrote another's `lib.js`.
17. **Keep improving this file and the docs** (user, 2026-12-06: keep documentation correct and self-improve on how agents are
    used).
    - **After each agent report and each push batch:** ask whether anything wasted time or tokens, broke, or had to be redone.
      If the lesson will come up again, add or adjust a rule here, dated and with the why. Delete or rewrite rules that no
      longer hold. Keep the file short: replace rules, don't pile them on.
    - **Every ~10 pushes,** or after a batch that touched many areas, one Sonnet agent checks `docs/` against the code by
      grepping, without reading whole files. It fixes stale statements in a docs-only commit and lists what it changed. Run `python tools/check-doc-links.py` after any docs change (0 broken links).

## Documentation: keep it current (required)

All documentation lives under `docs/`. **A change is not done until its docs are updated, in the same commit** (or the same merge for
agent branches). Before every commit and push, check each file below and update the ones the change touches:

| File | Update it when |
|---|---|
| [docs/design-decisions.md](docs/design-decisions.md) (index) + `docs/decisions/<topic>.md` | you choose how something works or looks: write the decision **and why** (user request with date, data, trade-off) |
| [docs/bugs-and-issues.md](docs/bugs-and-issues.md) | you find a bug (cause + fix), or leave one open (move it from Open to Fixed when fixed) |
| [docs/roadmap.md](docs/roadmap.md) | a feature is requested, started or finished; new migration ranges |
| [docs/api.md](docs/api.md) | any `/api/v1` endpoint, field or error code changes |
| `src/main/resources/api-guide.md` | `docs/api.md` changes (an endpoint, field, rule or limit): it is the copy-paste "API guide for AI assistants" on `/settings/api`; keep its endpoints and rules the same |
| [docs/deploy-railway.md](docs/deploy-railway.md) | env vars, Railway setup or recovery steps change |
| [docs/competitor-gaps.md](docs/competitor-gaps.md) | a researched gap is built or re-ranked |
| [docs/testing.md](docs/testing.md) | a browser suite, step or the way the app is run for tests changes |
| [docs/code-map.md](docs/code-map.md) | a package, template, static file or test folder is added, moved or renamed |

- Edit statements that are no longer true; don't leave stale text. A replaced decision stays, marked *(Superseded by ...)*.
- Record the user's own requests and preferences as decisions, with the date (they explain the "why" later).
- Parallel agents update docs in their branch; on merge, keep both sides of doc conflicts.
- Nothing outside `docs/` except this file, `README.md`, upstream's `CHANGELOG.md` and the `tools/` scripts.

## Build and test

- Java 21. Maven is not on PATH here: use `C:/Users/amari/tools/apache-maven-3.9.11/bin/mvn` (no wrapper in the repo).
- `mvn -B -ntp test`: unit tests only, no DB needed (handlers tested with `src/test/kotlin/org/ratelog/test/InMemory*Repository` fakes and mockito-kotlin mocks of `TmdbClient`).
- Use `mvn -B -ntp clean package` after merging branches: incremental Kotlin compiles keep stale classes (`NoSuchMethodError` in tests).
- Run locally: `docker compose up -d postgres`, then `mvn -DskipTests package` and `POSTGRES_DB=<db> PORT=8085 java -jar target/ratelog-1.0-SNAPSHOT.jar`. Default login `admin` / `admin`. Use a separate database and port per agent.
- TMDB key: the `TMDB_API_KEY` env var (v3 "API Key"), which wins over Admin > Configuration on every start. Locally it's in the
  git-ignored `.env` at the repo root (see rule 14). Unit tests don't need it; the browser suite and the gates do.

## Before every push (the user's rule: "don't compromise on tests")

The user uses the site on a **laptop and an iPhone**. Their rule (2026-12-06): test those two first, push, then run the rest of
the testing afterwards ("prioritize the testing and UI for iphone and laptop, push, then do testing after for other things").

1. Full test suite on a clean build, 0 failures (count from `target/surefire-reports`).
2. **Release gate: laptop + iPhone.** Every changed page and flow, end to end, in the real app: laptop in Chrome at **1536px,
   deviceScaleFactor 1.25** (the user's own Windows laptop, 1920x1080 at 125%; MacBooks 1440-1728 are covered by the suite), and
   iPhone in Playwright WebKit with `devices['iPhone 13']` ([docs/testing.md](docs/testing.md) "Safari (iPhone)"). No console or CSP
   errors, layout fits, the change works. Screenshots only to judge a layout or a failure.
3. Docs updated (see above). Then push `master` and confirm the Railway deploy came up (`/api/health`).
4. **After the push:** the full walkthrough suite `node tools/uitest/run.js --base http://localhost:PORT` (all suites, 1440 / 390 /
   375 = iPhone 13 mini; the user's devices are iPhone 13 and newer and MacBooks from the last 5 years, docs/testing.md; it seeds and cleans up its own data, `--suite home,seen` to narrow it) and any other checks (other widths, unchanged pages).
   A failure there is fixed straight away in a follow-up push and logged in `docs/bugs-and-issues.md`.
   **Fast way to run step 4:** `tools/boxmatrix/matrix.sh` builds and runs every suite in Chrome (1440 / 1728 / 1536 @1.25) and WebKit (iPhone 13 mini / 13 / 14 Pro Max), the tap check and the release gates on the Linux box in about 10 minutes (docs/testing.md "Full matrix on the Linux box").
5. Write the update note for the user (2026-12-06). There is ONE file, `../Movies/H-MMAM/PM_YYYY-MM-DD_UPDATES.md`
   (e.g. `9-25PM_2026-12-06_UPDATES.md`).
   - Add an entry at its top, condensed and feature by feature: one bullet per feature (bold name, then one line on what it
     does or where it is), then one "Tested:" line.
   - Then rename the file to this push's local time.
   That folder is private and outside this repo.

## Code conventions (follow upstream's style)

- Vertical slices: `feature/action/XxxController.kt` -> `XxxHandler.kt` (returns `Either<XxxError, T>`, errors are a sealed interface) -> `XxxRepository` (interface + `Impl`) -> `XxxDAO.kt` (Spring Data JDBC entity + `CrudRepository`).
- Value objects live in `VOs.kt`; `MediaType` is `movie` / `tvshow`.
- UI strings go in `src/main/resources/messages.properties` (English; other languages fall back to it). Templates in `templates/`, modals in `templates/fragments/`. Icons are Lucide (`<i data-lucide="name">`).
- Every new handler gets a unit test using the in-memory fakes.

## Fork rules

- **Migrations:** fork migrations are numbered `V1000+` (`spring.flyway.out-of-order: true`) so upstream's `V22`, `V23`... never collide. Never edit an existing migration. Use the feature's reserved range in [docs/roadmap.md](docs/roadmap.md).
- Prefer new files and new packages over editing upstream files; keep edits to upstream files small (`@ControllerAdvice`, interceptors, repository decorators, one `th:replace` line per template). Merging upstream: `git fetch upstream && git merge upstream/master`.
- New JSON endpoints go under `/api/v1/` in `org.ratelog.api` and are covered by `ApiSecurityConfig` (token auth, stateless, no CSRF). Errors: throw `ApiException` / `badRequest()` / `notFound()`.
- **Parallel work:** one git worktree per feature (`../ratelog-worktrees/<name>`, branch `feat/<name>`), append-only `messages.properties` sections per feature, merged into `master` with `--no-ff` one at a time, tested after each merge.
- **Small actions save in place** (no reload, a toast confirms): add `data-inplace="<regions>"` to the form (`static/inplace.js`). Navigation and whole-result changes load a page. The audit table is in [docs/decisions/navigation-and-reloads.md](docs/decisions/navigation-and-reloads.md#when-the-page-reloads-audit-2026-11-23); add new actions to it.
- **Feature flags:** `ratelog.features.*` in `application.yml`, exposed to templates by `system/FeatureFlagsAdvice.kt` (tags are hidden: `tagsEnabled`).
- Buttons ignore `hidden` (base `button { display: inline-flex }`): add `&[hidden] { display: none }` to any button you toggle.
- **Stay inside the Content-Security-Policy** (`security/SecurityHeaders.kt`): scripts, styles and fonts only from the app itself
  (no CDNs), images only from the app, `data:`, `image.tmdb.org` and `i.ytimg.com`, iframes only from `www.youtube-nocookie.com`.
  Prefer static `.js` files over new inline `<script>` blocks and `on*=` handlers. The browser check must show no CSP errors.
- In-place `fetch` handlers must cope with `429` (request rate limit): show the response's message as a toast, don't re-post.

## Importing lists for the user (Claude workflow)

The user wants Claude to build lists from research ("best heist films", "underrated 2010s sci-fi") and import them. Full reference: [docs/api.md](docs/api.md).

1. Needs `RATELOG_URL` and `RATELOG_TOKEN` (token from the profile's key icon, `/settings/api`). Ask the user if missing; never print the token back.
2. Research the list. For each entry record **title + release year + type** (`movie` or `tv`). Years matter: without one, remakes and same-name titles come back as ambiguous.
3. `POST /api/v1/lists` with `{"name": ..., "items": [{"title": ..., "year": ..., "type": ...}]}` (max 100 items per request; send more with `POST /api/v1/lists/{id}/items`).
   Items keep the order sent (ranked lists: send them in rank order). Fix the order later with `"position"` on an item, `PATCH .../items/{type}/{tmdbId}` or `PUT .../order`; unranked collections get `"numbered": false`.
4. Read `unresolved` in the response. For `ambiguous`/`not_found`, pick the right entry from `candidates` (or `GET /api/v1/search?q=...`) and re-send it as `{"tmdbId": ..., "type": ...}`. Never guess silently; tell the user about anything you couldn't place.
5. Report the summary and the list URL (`$RATELOG_URL/list/{id}`).
6. Researched site-wide lists go on the **admin** account and only the main ones are marked official (`PATCH /api/v1/lists/{id}` `{"isOfficial": true, "isPublic": true}`: marking alone never publishes, and a private official list stays hidden); the user's second account (`andre`) only gets lists the user asks for.
