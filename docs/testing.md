# Testing

Two layers:

1. **Unit tests** (`mvn -B -ntp test`, no database): handlers with the in-memory fakes. See CLAUDE.md "Build and test".
2. **Browser walkthroughs** (`tools/uitest/`): Puppeteer drives a real Chrome (or Playwright's WebKit, `--engine webkit`)
   against a running app, at desktop and phone widths, and checks that each screen works end to end with no console errors,
   no failed requests and no sideways scroll. Plus the WebKit tap check and the release gates, and the full matrix that runs
   all of them on the Linux box (below).

## Run the app for tests

Use your own port and database so nothing else is disturbed:

```bash
docker compose up -d postgres
docker exec ratelog-postgres createdb -U postgres ratelog_mytest      # once
mvn -B -ntp -DskipTests package                                         # clean package if Kotlin changed
set -a; . ./.env; set +a                                                # TMDB_API_KEY from the git-ignored .env
POSTGRES_DB=ratelog_mytest PORT=8125 java -jar target/ratelog-1.0-SNAPSHOT.jar
```

- The suites need a TMDB key (home rows, Discover, title pages). It lives in the main repo's git-ignored `.env`
  (`TMDB_API_KEY=...`; agents in a worktree load `C:/Users/amari/Documents/GitHub/ratelog/.env`). The app writes it into its
  database on start. Never copy it between databases or print it (2026-12-07: copying it printed it in an error).
- A fresh database gets the default `admin` / `admin` login, which is what the suite uses.
- Sign-in limits (2026-12-06): the suite signs in from one address, so it never meets the username-wide ceiling (50 failed
  sign-ins) or the slow-down (failures from *other* addresses). A test that wants to check them sends its own
  `X-Forwarded-For` per attempt; unit tests cover them (`LoginThrottleTest`, `LoginLockIntegrationTest`). Search results are
  cached for 10 minutes, so a test that counts TMDB calls uses a fresh query.
- When done: stop the app and `docker exec ratelog-postgres dropdb -U postgres ratelog_mytest`.
- On this laptop `java` on the PATH is a launcher: `Start-Process java` returns the launcher's PID and the app is its child
  (2026-12-06: stopping that PID left the app running and holding the jar). Start `C:\Program Files\Java\jdk-21\bin\java.exe`
  directly, so the PID you stop is the app's.

## Run the suite

```bash
cd tools/uitest && npm ci          # once: puppeteer-core 23.11.1 only, no Chrome download (uses the installed Chrome)
node tools/uitest/run.js --base http://localhost:8125
node tools/uitest/run.js --base http://localhost:8125 --suite home,seen --viewports desktop,phone390
```

- **Time limit:** the full run (9 suites x 3 viewports) took about 35 minutes on 2026-12-07 (11 suites now, so allow about 45), so `timeout 900` or `1200` cuts
  it off mid-suite, and a killed run can't clean up (its token and lists stay; revoke the token in the test database). Use
  `timeout 3000`, or split it with `--suite` (a narrowed run is fine with `timeout 900`).
- **A branch that changes the suite** (e.g. `lib/api.js`) runs its own copy without `npm ci` in the worktree, borrowing the
  main checkout's packages: `NODE_PATH=<main checkout>/tools/uitest/node_modules node tools/uitest/run.js --base ...`.

| Flag | Default | |
|---|---|---|
| `--base` | (required) | app URL, any port |
| `--suite` | all | comma list of suite names (below) |
| `--viewports` | `desktop,phone390,phone375` | `desktop` 1440x900, `laptop` 1280x720, `mac16` 1728x1000, `phone390` 390x844 @3x touch, `phone375` 375x812 @3x (iPhone 13 mini), `phone430` 430x932 @3x (Pro Max), `phone360` 360x740 @2x |
| `--out` | `tools/uitest/screenshots/<stamp>/` | screenshots, one folder per suite, `<viewport>-<nn>-<name>.png` (failures: `...-FAIL-<step>.png`) |
| `--user`, `--password` | `admin` / `admin` (or `UITEST_USER`, `UITEST_PASSWORD`) | the account the suite logs in as |
| `--engine` | `chrome` | `chrome`: Puppeteer + the installed Chrome. `webkit`: Playwright's WebKit (Safari's engine) running the same suite code through `lib/pwcompat.js`; phones use Playwright's device descriptors (`phone375` = `iPhone 13 Mini`, `phone390` = `iPhone 13`, `phone430` = `iPhone 14 Pro Max`: Safari's visible height, e.g. 390x664, touch, @3x, iOS user agent). Needs `playwright-core` (`PLAYWRIGHT_CORE=<path>` or `NODE_PATH`) and an app started with `SESSION_COOKIE_SECURE=false`. `pw-chromium`: Playwright's Chromium through the same wrapper, to tell a wrapper difference from a WebKit one |

**Devices to support (user, 2026-12-07): "iPhone 13+ and newer and any MacBooks from past 5 years".**
- **iPhones:** 375 (13 mini) to 430/440 (Pro Max) wide.
- **MacBooks:** 13-inch Air (about 1440-1470 wide) to 16-inch Pro (about 1728).
- **The user's own laptop** is a Windows laptop, 1920x1080 at 125% scaling. Websites see about 1536x730 (viewport `win1536`).
- **Release gate:** Chrome at `win1536` and WebKit iPhone 13 (390). Add `phone430`/`mac16` when a change is about widths or wrapping.
- **The suite's default after a push:** 1440 / 390 / 375. 360 (Android-size) is no longer a target.

Output: one line per step (`[suite/viewport] OK   step (details)` or `FAIL step: reason`), then `suite: N/M passed` per suite, then
`ALL PASSED` or `FAILED`. The exit code is non-zero on any failing step or an incomplete cleanup. Chrome is found at the usual
Windows / macOS / Linux paths; set `CHROME_PATH` otherwise.

Against a shared app (the long-lived 8110 one): run suites one after another, never in parallel (rate limit: 60 writes/min per
account), and never with a wrong password (login lockout after 10 failures per username in 15 minutes).

**If `setup` fails at `#newTokenValue`**, the test account has hit the 20-token limit. That happened on 2026-12-06, from check
scripts that created tokens and never revoked them. Clear the leftovers in the test database only (never live), and only when no suite or agent is using that account (deleting
every token mid-run broke a running suite on 2026-12-07; prefer deleting by name, e.g. `name like 'sharecheck%'`):
`docker exec ratelog-postgres psql -U postgres -d <test db> -c "delete from api_tokens where user_id=1;"`. Check scripts must
revoke every token they create, even when they fail (`finally`).

## Full matrix on the Linux box (`tools/boxmatrix/`, 2026-12-07)

User, 2026-12-07: "We can run full test suites with all things platforms on linux box." One command from the laptop (Git
Bash, or any bash with `ssh`, `git`, `tar`, `gzip`) builds and tests the working tree on a Linux box over SSH, every browser and
width in parallel, and leaves nothing running there:

```bash
export RATELOG_BOX=<ssh host> RATELOG_BOX_DIR=<folder on the box, relative to its home>   # values: the private notes
tools/boxmatrix/matrix.sh                                     # jar with all unit tests, then every job
tools/boxmatrix/matrix.sh --skip-tests                        # the jar with -DskipTests
tools/boxmatrix/matrix.sh --jobs webkit-390,gates --suite home,seen   # a subset (--suite narrows the suite jobs)
```

1. **Ships** the working tree as `git add -A` would see it (tracked and new files, LF line endings, ignored files left out;
   your own index is untouched) with `git archive | gzip | ssh` to `<box dir>/runs/<id>/src`. Nothing is pushed anywhere.
2. **Builds and runs on the box:** `box-side.sh`, started with `nohup` and a 70-minute limit (no SSH session stays open),
   builds the jar (`mvn clean package`, all unit tests unless `--skip-tests`; a failed build stops the run), then starts the
   jobs. Each job gets **its own app** (own port, `SESSION_COOKIE_SECURE=false` for WebKit, the TMDB key from the box's env
   file; it counts as up only once its own app's log says it listens on that port, since two runs at once can race for a
   port, 2026-12-19) and **its own fresh database** (one Postgres container, one database per job, `admin` / `admin`), because the suites
   share the account and its titles. Browsers run in Playwright's Docker image (Chrome and WebKit with their libraries;
   nothing installed on the box).
3. **Follows** the box's log every 15 seconds and prints each job's result as it finishes, then the summary table. Ctrl-C
   stops the run on the box, which cleans up.
4. **Fetches** the logs and screenshots and exits non-zero on any failure (a failed build, step, crash or timeout).

| Job | Runs |
|---|---|
| `webkit-375` / `webkit-390` / `webkit-430` | every suite in WebKit (`--engine webkit`) as `iPhone 13 Mini` / `iPhone 13` / `iPhone 14 Pro Max` |
| `chrome-1440` / `chrome-1728` / `chrome-1536` | every suite in Chrome: `desktop` 1440x900 (MacBook Air), `mac16` 1728x1000 (16-inch MacBook Pro), `win1536` 1536x730 @1.25 (the user's Windows laptop) |
| `taps` | `webkit-taps.js` on its four devices |
| `gates` | the release gates (`tools/uitest/gates/`, below), one after another |

**Time and memory:** a full run takes about 10 minutes (2026-12-08, six runs: 9 to 11 minutes; ship 10 s, build with the 1,918 unit tests 1 minute, each suite job 7 to 9 minutes, taps 2, gates 1; six jobs at once, taps and gates as the first ones finish), against about 45 minutes for one suite run of three widths on the laptop. Jobs start longest first, at most 6 at once (the box is shared), as memory allows: a job starts only while the
estimates of the running jobs (WebKit about 2.4 GB for app + browser, Chrome about 1.8 GB) fit in what was free at the start
minus a reserve, and the box still has room right now, so other services on the box are never squeezed. Each browser
container is capped at 3 GB.

**Results** land in `tools/uitest/screenshots/box-<id>/` on the laptop: `summary.txt`, `matrix.log`, `build.log`, and per job
`jobs/<job>/test.log` (the runner's own output), `jobs/<job>/app.log`, the failure screenshots (`*FAIL*.png`) and all tap /
gate screenshots (`--fetch all`: every screenshot; `--fetch none`: nothing). The box keeps its last 5 runs in
`<box dir>/runs/`.

**Reading a failure:** the table lists each failing step as `<suite/viewport>: <step>` under its job. The full line (reason,
retry) is in `jobs/<job>/test.log`, its screenshot in `jobs/<job>/out/<suite>/<viewport>-NN-FAIL-<step>.png`. A step that
fails in a WebKit job but passes in Chrome at a similar width is a Safari difference: rerun it with `--engine pw-chromium`
(same wrapper, Chromium) to rule out the wrapper, then treat it as an iPhone bug. A job with `exit N` and no failing step
crashed or hit its time limit: read the end of its `test.log` and `app.log`.

**Box setup:** Docker, Java 21, Python 3, Maven, `ss` and `curl`; an env file with `TMDB_API_KEY` (mode 600, never printed).
Optional `<box dir>/box.conf` (shell variables, kept on the box): `MVN`, `M2_REPO`, `ENV_FILE` (default `<box dir>/.env`),
`NAME_PREFIX` (container names), `PORT_FROM` / `PG_PORT_FROM` (first ports tried; busy ones are skipped), `MAX_PARALLEL`,
`MEM_RESERVE_MB`, `MEM_WEBKIT_MB`, `MEM_CHROME_MB`, `CONTAINER_MEM`, `APP_XMX`, `JOB_TIMEOUT` (default 3000 s), `KEEP_RUNS`. The first
run installs `puppeteer-core` (the version in `tools/uitest/package.json`) and `playwright-core` (the image's version) into
`<box dir>/deps` with the image's npm.

**Cleanup**, also on Ctrl-C, a stop signal or the time limit: apps stopped by their PIDs, containers removed by name (with
their volumes), the Postgres container and with it every job database, and the build output. The Kotlin compile daemon is
off for these builds (it stayed behind holding 3 GB). Nothing else on the box is touched.

## The self-seeding rule

Every suite must pass on a fresh database, on a database full of leftover data, and on a second run in a row. So:

- **The runner makes its own API token** through `/settings/api` (named `uitest <stamp>`), typing the account password
  (`--password`, the same one it signs in with) into the form, which asks for it since 2026-12-07. It is kept in memory
  only: never printed, never written to a file. It is revoked at the end.
- **Before anything runs, it snapshots** every rating and status of the account (`GET /api/v1/ratings`, `/api/v1/statuses`;
  since 2026-11-24 a status also records `onWatchlist`, so a Watched title on the watchlist is put back as both).
  At the end it puts back every rating / status that differs (whatever a step changed, even a title it picked at random) and
  deletes every list whose name starts with `uitest <stamp>`. Ctrl-C runs the same cleanup.
- **Each suite seeds what it uses**: `setup()` once (lists, with unique `uitest <stamp> ...` names; ids come from the API
  response) and `reset()` before each viewport (exact ratings / statuses on the titles the steps touch, because the previous
  viewport changed them).
- **Rewatches** (2026-11-24) are not in the snapshot: a step that logs one removes it again (the toast's Undo) and compares
  `watchCount` (`GET /api/v1/titles/...`) before and after, so a row left by a failed run never breaks the next.
- **Steps never use fixed list ids or "whatever is in the database".** A title id is fine only if `reset()` put that title in
  the state the step expects. Dates move: the "upcoming" movie is taken from TMDB's coming-soon row at run time, not hard-coded.
- Known noise is ignored centrally (`lib/browser.js` `IGNORED`): YouTube's missing `maxresdefault` thumbnails and
  `favicon.ico`, and YouTube's player erroring on the trailer video (`googlevideo.com`) when the next step navigates away. Any other console error, page error or HTTP 4xx/5xx fails the step it happened in; a step that expects one
  passes `{ allow: /regex/ }`.

## Suites

| Suite | Covers | Seeds |
|---|---|---|
| `home` | home rows, poster sharpness, row scroll, bookmark in place, header search (`/`), search Year menu (a decade keeps the menu open and filters the results, an exact year, "Type a year" with an invalid then a valid year, in place, one Back leaves), person page "Show appearances" switch (in place, Acting count grows, "Self" roles, tabs keep it), Discover rows / grid / load more / `/browse` redirect, title page actions + rate modal, add / remove from a list in place, official list mark (through the category dialog since 2026-12-06) / Lists tab / Discover row / unmark, Lists tab, list page back link + progress + tabs in place, phone bottom nav + menu sheet, nav links, Ratings tab switch + filters, tags hidden | two lists (Toy Story rated, Inside Out + WALL-E unseen; one public for the official step) |
| `seen` | Upcoming badge (home, search, title page, list), home / Discover / search tiles Seen + Watchlist in place, Lion King's four actions, Seen -> "Rate it?" -> Skip, Watchlist on a seen title (no confirm, stays seen; 2026-11-24), quick rating from the nudge + locked Seen, Rate / Add to list sheets, follow bell (upcoming movie, returning vs ended show), TV Watching / Seen, /watchlist Remove + Undo, Seen / Watching move tiles, rewatch log (2026-11-24): Seen's menu on a seen title (Watched again in place, toast Undo; a rated movie's menu explains; Severance un-seen through "Mark as not seen"), To watch's Watched again (logs it, leaves To watch, Undo puts both back, Remove keeps it seen), counts read from the API before and after, list tick-off mode across tab swaps | watchlist (Up, Dune: Part Two, The Bear, The Last of Us, the upcoming movie), show statuses, Coco Watched, two lists Its reset clears Coco's rating and the whole-show scores of Severance and Breaking Bad (a whole-show score locks Seen, 2026-12-06). |
| `tilerate` | tile star picker (sheet on phones), every copy updates, tiles fit their actions, Coming soon tiles have no star, add to list from a tile, edit / delete a quick rating from search, detailed rating -> title page edit modal, `?rate=detailed`, TV tile score links to seasons, Discover grid, watchlist rows + rating from the star, list page rate in place + progress, tick-off "Rate it?" prompt moving, ranking cards, To rate view, no-JS star link; **poster ladder** (2026-12-07): every poster shows at most one of ★ / eye / ☰ and the right one for its state, search (one title per rung, the ☰ label "On your watchlist", "In N of your lists", "On your watchlist and in N lists"), Home's trending row and Discover with titles seeded at run time, no ☰ in Home's Up next row, on your own list's posters or the watchlist, ☰ appearing and going in place from the poster's watchlist toggle and the list sheet | Matrix 8.5, Interstellar 9, Heat detailed, Toy Story + Inception seen unrated, The Bear S1 8, watchlist titles, a 10-title list, a one-title list and an empty "ladder" list (the ladder steps re-seed Matrix, Toy Story, Pulp Fiction, Dune: Part Two, Severance and Fight Club, and put run-time trending / Discover movies in each state) |
| `title` | trailer thumbnail size on a movie and a show (fills the column on desktop, HD image or fallback; on phones a compact button: at most 60px tall and under 70% of the width), trailer modal, movie Rate modal in place (quick create, quick edit, detailed edit with bars, delete; panel score, Seen, toast, no reload), `?rate=edit` saving in place with the URL replaced, Delete rating in the movie editor in place (confirmation, API says gone, create mode has no delete), Delete rating for a TV season, 404 pages instead of a JSON 500 | The Incredibles rated 7.5, Breaking Bad season 1 rated 9, Parasite unrated with no status |
| `recs` | series row and More like this: skeleton in the first HTML, lazy rows, order and current tile, poster sizes, Seen on a series tile and the page Seen button move the progress (desktop), bookmark in place + Seen hides it next visit (desktop), no series row for a film outside a collection, the upcoming movie's series entry, TV rows after the seasons, phone rows scroll inside | the Toy Story films unseen |
| `backnav` | back link on title pages: Home for a direct open, Discover grid (URL + scroll restored), Discover row -> related -> related with the previous-title step, reload keeps it, browser Back restores the row, Search results, a list's name (tab + scroll kept), each page's own label, pending state from a title, no-JS Referer link, long names on one line | a 20-title Disney list with six titles unseen |
| `sharelinks` | official list categories and share links (2026-12-06): `/lists/official` Series tab and All in place (URL replaced, no history entries), Discover's "Movie series in order" row, the Share button on a list (share sheet stubbed: URL, title, "3 movies · Ratelog"; without one: "Link copied"), and as a **signed-out visitor** (a fresh browser context, `t.newVisitor()`): the shared list read-only (Log in bar, no signed-in controls, ranks, lazy CDN posters, every card to `/login?next=`), its Open Graph tags and 1200x630 preview PNG, the visitor's Share, hidden / ordinary lists, a title page, Lists and Discover going to the login page, tap a title -> log in -> back on the list, `/lists/official` read-only with tabs and Share of the open tab; **private share links** (2026-12-07): the owner's Share on a private list makes a `/s/{token}` link and shows "Link sharing: On" in the menu, a visitor sees it read-only ("A list by ...", cards to `/login?next=/s/...`, `/list/{id}` still to the login page), New link kills the old link and Turn off the new one (both show the "turned off" page) | an official public "... Movies in Order" list (Series), a hidden official list, an ordinary public list, a private list (its link is turned off on reset) |
| `listsuggest` | Suggested for this list (2026-12-07): the row's "More" is Discover's link (no circular arrow) and opens the grid in place (URL replaced with `?suggest=all`, no history entry, 3 columns on phones), Load more appends a batch with no repeats and no list titles, + Add turns the tile "Added" and the title joins the list in place, a reload and Back from a title reopen the grid with its batches and scroll, one Back leaves the list | a fresh six-film Pixar list per viewport |
| `savedlists` | Save on an official card on the Lists tab (in place, toast, the card moves first), Save beside an official list title (in place), `/lists/official` saved lists first in its Saved row (newest save first), title page "Official lists" chips with saved ones first and ranks, un-save puts the list back | two official public lists with Pulp Fiction at #3 and #1 (saves dropped with the lists) |
| `surprise` | Surprise me (2026-12-06): on a list each tab (switched in place) picks only its own titles over several Pick agains, never the same twice in a row; Open then one Back returns to the same tab with the sheet closed; an empty tab says "Nothing to pick from"; ✕, Esc and a tap outside close the sheet; on the Watchlist the picks are tiles of the Movies tab, then of the TV tab after the in-place switch | a six-title list (three Watched, three with no status or rating), a one-title list, two movies and a show on the watchlist |
| `tonight` | What fits tonight (2026-12-06): waits until the seeded titles' lengths are stored (looked up in the background on the first visits), then on the Watchlist Length (Under 90 min / Under 2 hours / 2 hours+: the seeded titles and every tile's shown length), the count line, Genre + Year (a decade keeps the menu open, then an exact year), Reset, each sort (Shortest first, Highest rated, Newest / Oldest release, Title A-Z, checked on the shown lengths / scores / years / titles), all in place with no new history entry; reload and Back from a title keep the filters and the Seen tab link keeps them; Surprise me's 10 picks are all filtered tiles; TV keeps the genre and drops the length, episode lengths (Under 1 hour, checked against the lengths shown: TMDB gives The Office its finale's 45 min) | eight movies (81 to 228 minutes, three comedies, 1962 to 2019) and two shows (The Office, Breaking Bad) on the watchlist |

Not ported yet from the old scratchpad scripts (still to do; each needs its own seeding first): `inlists` (the add-to-list
sheet in depth: ranks, rapid taps, cancel, many lists), `listorder` (sort menu, reorder by drag / arrows / number, numbered vs
plain lists, non-owner view), the rest of `listsuggest` (Not interested, Start over, official lists of other users; the
grid flow is ported), `smallfixes` (Ratings filters applying in place, the page loader, hidden official lists seen by a second
user) and `secfix` (security headers / rate-limit / lockout checks). Several of them need a second user account, which the runner
does not create yet.

## Status

Full matrix on the Linux box (2026-12-08, `feat/boxmatrix` on master `f64d847a`): seven end-to-end runs. Build 1 minute, 1,918
unit tests, 0 failures every time; Chrome 1440 / 1728 / 1536 130 steps each, WebKit 375 / 390 / 430 132 each, taps 47, gates 82.
- Run 1: every WebKit job hung in `backnav`'s no-JS step until its time limit (fixed, [bugs-and-issues.md](bugs-and-issues.md#fixed)).
- Run 2 (11m10s): Chrome, taps and gates all passed; WebKit failed on a wrapper gap (`overridePermissions`, fixed) and on the
  `title` trailer check at 430, which fails the same way in Chrome (a fixed `< 260` px threshold; now a shape check).
- Run 3 (9m27s): 914/915. One WebKit 390 page error, "NetworkError: A network error occurred.", in the step right after the
  YouTube trailer player; the step's own checks passed and it did not come back. Page errors now name their source script.
- Runs 4 (9m18s) and 5 (9m36s): the box lost TMDB for a few minutes ("No route to host", `ERR_NETWORK_CHANGED`: it is on
  Wi-Fi), failing 6 and 1 TMDB-dependent steps; and once `listsuggest/win1536` "reload keeps the open grid" could not click
  the 22nd tile (also retried once in run 2; a timing flake at 1536x730).
- Run 6 (box part 9.5 minutes): 914/915; the one failure was that page error again (WebKit 430), now traced by its source to
  YouTube's player (`googlevideo.com/videoplayback`: the trailer video cut off by the next step's navigation; WebKit reports
  an iframe's errors as page errors, Puppeteer's Chrome doesn't). Ignored as known noise; parallelism capped at 6 (shared box).
- **Run 7 (10m44s): all passed, 915/915 in 8 jobs, no retries** (build 59 s; suite jobs 7 to 8 minutes, taps 2, gates 1).

iPhone taps (2026-12-07, `feat/b1taps` on master `0c94050`, fresh `ratelog_b1taps` database, port 8251): new WebKit tap
check (`tools/uitest/webkit-taps.js`, above) **all passed** in WebKit iPhone 13, 13 mini (375) and 14 Pro Max (430) (14
checks each) and Chrome 1536x730 @1.25 (5 checks). Suite `home,tilerate,seen,savedlists`, desktop / 390 / 375: **207/207** (home 64, tilerate 69, seen 56, savedlists 18).

What fits tonight (2026-12-07, `feat/tonight` on master `8d7d3b1`, fresh `ratelog_tonight` database, port 8224): new `tonight`
suite (8 steps). Desktop / 390 / 375: **377 steps run, 0 failures** (home 64, seen 56, tilerate 54, title 27, recs 25, tonight
24, surprise 15, listsuggest 18, savedlists 18, sharelinks 39, backnav 37 of 39): `backnav`'s "no JS" step hung at 375 in both
runs ([bugs-and-issues.md](bugs-and-issues.md#open)), so its last two 375 steps never ran. Release gate (Playwright) in
Chromium 1440 and WebKit iPhone 13: each length, genre + decade + year, Reset, the five sorts, reload and Back from a title, 10
Surprise picks inside the filter, TV episode lengths, no history entries, no console or CSP errors; 375 and 430: no overflow,
pills and the Year panel inside the screen.

Poster ladder (2026-12-07, `feat/ladder`, fresh `ratelog_ladder` database, port 8234): full suite desktop / 390 / 375
**389/390** (home 64, seen 56, tilerate 69 with the 6 new ladder steps, title 27, recs 25, backnav 39, listsuggest 17/18,
savedlists 18, sharelinks 39, surprise 15). The one failure is an intermittent scroll race in the suggestions grid (passed at
375 on a re-run, then failed at 430; logged under Open in bugs-and-issues.md). Release gate in Chromium 1440 and WebKit
iPhone 13, 13 mini (375) and 14 Pro Max (430), 16 checks each: search per rung with labels, Home trending titles seeded at
run time (rated / seen / watchlist / list), an upcoming title's ☰ top right clear of the badges, no ☰ in Up next, on your own
list or the watchlist, Discover rows + grid, ☰ in and out in place from the poster; no console / CSP / HTTP errors, no overflow.

Private share links (2026-12-07, `feat/privateshare`, fresh `ratelog_privateshare` database, port 8184): full suite desktop / 390 / 360 **334/337** (home 64, seen 56,
tilerate 54, title 27, recs 25, backnav 39, savedlists 18, sharelinks 36/39, surprise 15): the 3 failures were the new step's
deliberate 404s ("turned off" page) caught by the console check; with `allow` for `/s/` 404s, `sharelinks` re-run **39/39**.
`sharelinks` gained 3 steps. Release gate in Chromium 1440 and WebKit iPhone 13: Share on a private list (share sheet
stubbed), "Link sharing: On" in the menu, the visitor page ("A list by admin", ranks, no ratings or seen marks, preview PNG),
tap a title -> log in -> back on `/s/...` with the app's header, New link (old link 404, toast "New link copied"), Turn off
(404, API `shareLink` null, `/list/{id}` still to the login page); no console or CSP errors, no overflow.

Updated for the surprise branch (2026-12-06, `feat/surprise` on master `47d96a4`): new `surprise` suite (15 steps). Run on a
fresh `ratelog_surprise` database, port 8154, desktop / 390 / 360: **328/328** (home 64, seen 56, tilerate 54, title 27, recs
25, backnav 39, savedlists 18, sharelinks 30, surprise 15). Also checked in Chromium 1440 and WebKit iPhone 13: each list tab
over 10 picks, the Watchlist Movies / TV tabs, Pick again, Open + Back, ✕ / Esc / tap outside, the Share button beside it.

Official list categories + share links (2026-12-06, `feat/officialshare`, fresh `ratelog_officialshare` database, port 8124,
desktop / 390 / 360): **313/313** (home 64, seen 56, tilerate 54, title 27, recs 25, backnav 39, savedlists 18, sharelinks 30).
New suite `sharelinks`; `savedlists` reads the Saved row of `/lists/official` (its All tab is rows now) and `home` makes a list
official through the category dialog. A first run lost its Chrome mid-way (`Protocol error: Connection closed` in seen/360,
nothing to do with the change) and was run again in full. Also checked in Chrome (1440 / 390 / 360) and Playwright WebKit
(iPhone 13 and 1440), signed in and out: tabs, Discover's series row, the Lists tab's series line, Share (stubbed
`navigator.share`, then "Link copied"), the logged-out list and `/lists/official`, other lists / title pages going to the
login page, tap -> login -> back (Chrome; WebKit on Windows drops the Secure cookie over http), the preview images, no console
or CSP errors, no overflow.

Master `5b4b9c0` (2026-11-24, searchyear + apiguide + rewatchlog merged), main session's port 8110 app, desktop / 390 / 360:
**283/283** (home 64, seen 56, tilerate 54, title 27, recs 25, backnav 39, savedlists 18). Also checked in WebKit (iPhone 13
and 1440): search Year menu, whole search pages, the appearances switch, the API guide, and Watched again from the Seen menu
(bottom sheet on the phone) with Undo.

Updated for the searchyear branch (2026-11-24, `feat/searchyear`): `home` gains "search Year menu" and "person page: Show
appearances switch" (64 steps). Run on a fresh `ratelog_searchyear` database, port 8121, desktop / 390 / 360: **280/280**
(home 64, seen 53, tilerate 54, title 27, recs 25, backnav 39, savedlists 18).

Updated for master `5a03f3d` (2026-11-23): Classics is checked on Discover (it left Home), the Ratings step no longer expects the
count select (rankings load as you scroll), and the phone menu sheet has 5 items (Stats added). Run against the main session's
port 8110 app on `5a03f3d`: home 58/58 (after the update), seen 50/50, tilerate 54/54, title 21/21, recs 25/25, backnav 39/39.

Updated for the rewatch branch (2026-11-24, `feat/rewatch`): the watchlist is independent of Seen, so the seen suite expects the
bookmark on seen tiles and no confirm on the title page, and adds a "Rewatch" step on /watchlist (53 steps). `setTitle`, the
snapshot and the restore know `onWatchlist`. Run on `feat/rewatch` (fresh `ratelog_rewatch` database, port 8235, desktop / 390 /
360): **250/250** (home 58, seen 53, tilerate 54, title 21, recs 25, backnav 39).

Updated for the rewatch log (2026-11-24, `feat/rewatchlog`): on a seen title the title page's Seen opens a menu, so the
seen suite un-sees Severance through "Mark as not seen" and checks the rated Lion King's menu instead of a locked toast; the old
"Rewatch" tag step became two self-seeding Watched again steps (title page menu + Undo, To watch + Undo + Remove) that compare
`watchCount` before and after. Run on `feat/rewatchlog` (`ratelog_rewatchlog` database with leftover data, port 8122, desktop /
390 / 360): **277/277** (home 58, seen 56, tilerate 54, title 27, recs 25, backnav 39, savedlists 18).

Updated for master `7addbcf` (2026-11-23): poster actions go through `t.tileAct()` (the "⋯" chooser on touch, hover + click
with a mouse), the official toggle is used from the list's "⋯" List actions menu (with its confirm), list tabs replace the URL
(one Back leaves the list), the watchlist is opened per type (`?type=movie` / `?type=tv`; it opens on Movies), a show rated by
season links its ★ to the seasons, and TV season deletes save in place.

Last verification (2026-11-23, master `7addbcf`, fresh `ratelog_uitests` database on port 8125, desktop / 390 / 360): two
full runs in a row, both **247/247** (home 58, seen 50, tilerate 54, title 21, recs 25, backnav 39), no retries, nothing
skipped; each run's cleanup left the account with no ratings, statuses or `uitest` lists (the next run's snapshot read 0).

## Safari (iPhone): `--engine webkit`, the full matrix, and the release gate

The suite's default engine is Chrome; its phone viewports emulate an iPhone's size, touch and user agent, not Safari's layout
engine. On 2026-11-24 a WebKit-only layout bug (the poster "⋯" 12px from the corner, see [bugs-and-issues.md](bugs-and-issues.md#fixed))
passed every check here and reached the user's iPhone. Since 2026-12-07 the same suite runs in WebKit too (`--engine webkit`,
above), and the full matrix on the Linux box runs it at 375 / 390 / 430 on every run. Before a push, still check layout
changes to posters, sheets and sticky bars in WebKit: Playwright's WebKit with `devices['iPhone 13']` measures the same boxes (log in from Node
and hand WebKit the session cookie with `addCookies`: WebKit on Windows drops the app's Secure cookie over plain http; or start
the app with `SESSION_COOKIE_SECURE=false` to sign in through the page). Playwright's WebKit on Windows reports every cookie as
`SameSite=None`, the session cookie too, so check SameSite in Chromium (2026-12-06).

### WebKit tap check (`tools/uitest/webkit-taps.js`, 2026-12-07)

Chrome's phone emulation sends a tap's click to whatever is under the finger; iPhone Safari sends it only to something
clickable (a link, a form control, an element with its own click listener). Two bugs passed the suite for that reason (the
poster ☰ opened the title page; taps outside menus and sheets did nothing). The suite drives Puppeteer + Chrome and can't run
WebKit, so this separate Playwright script is the reusable check. It runs WebKit `iPhone 13`, `iPhone 13 Mini` (375) and
`iPhone 14 Pro Max` (430), and Chrome at 1536x730 @1.25 (the user's laptop):

- tap ☰, the eye and ★ on posters: the "⋯" chooser opens, no navigation;
- the chooser, the rate picker, the add-to-list sheet, the search Year menu, a Discover filter menu, a Watchlist "What fits
  tonight" menu and a list's Sort menu: a tap inside keeps it open, a drag outside (pointer events, a scroll) keeps it open,
  a tap outside closes it (and opens nothing);
- after tapping a list tab or an official lists tab exactly one tab looks selected and none has a focus ring (screenshots);
  on the laptop a keyboard Tab still shows the ring (also after Enter swaps the tabs) and a mouse click shows none;
- a show rated as a whole: no "Mark as not seen" in the chooser, the eye says "you rated it";
- no console, page or CSP errors.

```bash
# app started with SESSION_COOKIE_SECURE=false (WebKit on Windows drops the Secure cookie over http)
PLAYWRIGHT_CORE=C:/Users/amari/Documents/GitHub/AIReminder/node_modules/playwright-core   timeout 900 node tools/uitest/webkit-taps.js --base http://localhost:8251 [--devices ip13,ip375,ip430,laptop] [--out dir]
```

It seeds its own data through the API like the suite (a `webkittaps <stamp>` token made with the account password and
revoked in `finally`; two `webkittaps <stamp> ...` lists, one official and public, deleted at the end; Whiplash, Toy Story,
Inception, Up, Coco and The Office put back to their earlier rating / status / watchlist state). Output: one `OK` / `FAIL`
line per check, `results.txt` and screenshots in `tools/uitest/screenshots/webkit-taps-<stamp>/`; exit code 1 on any failure.
The add-to-list sheet's backdrop tap is measured (half-way up the dimmed strip above the sheet), because the sheet grows
with the account's list count: on `ratelog_uitest`'s admin (65 lists) its top sits at 53px on an iPhone 13, so a fixed
point landed inside it. A full run (four devices) takes about 6 minutes. Playwright's browsers come from that `playwright-core` (never `npm ci` for it).

### Release-gate checks (`tools/uitest/gates/`, 2026-12-07)

The Playwright scripts that gated the 2026-12-07 releases, kept as reusable checks (they lived in a scratchpad that gets
wiped). Each runs the laptop (Chrome 1536x730 @1.25, or `laptop1440` for 1440x900) and WebKit iPhones, **seeds its own data** through the API (a
`<gate> <stamp>` token made with the account password and revoked in `finally`; lists named `<gate> <stamp> ...`, deleted at
the end), so it passes on a fresh database. Output: `[gate/device] OK|FAIL step` lines like the suite, `== gate: N/M passed`,
`results.txt` and screenshots in `--out` (default `tools/uitest/screenshots/<gate>-<stamp>/`), exit code 1 on any failure.
Shared plumbing: `lib/gate.js`.

| Gate | Checks | Seeds |
|---|---|---|
| `official-back` | localized (English) titles on a list page, signed out and on a private `/s/` link; "← Official lists" from an official card kept through Mark seen, Done, a reload, Edit order and Edit list → Save, and back to the same tab; signed out (2026-12-22, laptop and iPhone 13): "← Official lists" on an official list (to All when opened directly, to the same tab from a card, also after a reload), none on a secret `/s/` link, and the login page's "Browse the Official lists" link opens them; a control character before the user name never signs in. Laptop + iPhone 13 | an official public list (category `best`), a private list with a share link |
| `official-grid` | Official lists' Sections \| Grid switch: Sections by default, Grid shows every official list, no sideways overflow, a reload keeps it, "← Official lists" leads back to the grid, no switch on a category tab; signed out the same way back to the grid (2026-12-22). Laptop, iPhone 13, 13 mini, laptop signed out | two official public lists (`best`, `genres`) |
| `list-search` | the two search boxes (2026-12-13): on `/lists/official` typing narrows the list cards by name and hides a category row with nothing left, in Sections and in the Grid; inside an official list and inside your own, typing narrows the titles; "No list matches." / "Nothing in this list matches." when nothing does; the ✕ puts everything back; the text survives a tab switch; the box fits the screen, is big enough to type in and the ✕ is at least 30px. Signed out (2026-12-13): the same box on a secret `/s/{token}` link and on a shared official list, which stay read-only. Laptop at 1440 and at 1536 @1.25, iPhone 13 | two official public lists (`best`, `genres`, one with a very long name), one ordinary list and a secret link to it |
| `asset-sweep` | the login page is gzipped and links content-hashed files, a hashed file is cached a year, its plain URL still served (revalidated); 11 main pages on the laptop and iPhone 13 load only hashed JS / CSS, no static file fails, no console / CSP errors | one list (for `/list/{id}`) |
| `community-more` | Community's feed (2026-12-20): a throwaway account follows the admin, who has 25 seeded ratings; scrolling loads the next items by itself with no jump, no duplicates and one fetch per step, ends with no link, the URL carries the limit and a reload keeps it; with auto-loading off the link appends 10 items in place without moving the scroll. Laptop 1536 @1.25, iPhone 13, 13 mini, 14 Pro Max | an account and 25 admin ratings (removed at the end) |
| `sheet-lock` | an open sheet locks the page behind it on phones (2026-12-26): the poster ⋯ menu sheet, the ★ rating sheet, the add-to-list modal and the phone menu sheet each lock the page (html `overflow: hidden`), cancel a swipe that starts on the sheet or its backdrop, and leave the page where it was; closed, the page scrolls again; the ★ sheet's Private row is fully on screen; a title page's Rate modal keeps the Private box above Save, at the top and the end of the form (2026-12-27); a swipe on the page itself is left alone. Laptop: the ★ popover locks nothing. iPhone 13, 13 mini, 14 Pro Max, laptop | a list of 12 movies |
| `live-search` | the header search's live dropdown (2026-12-27): typing "inception" shows titles with small `image.tmdb.org` posters and sends fewer suggestion requests than keystrokes; a canned "busy" answer keeps the rows shown and backspacing to text already asked sends nothing; a slow canned answer for "matr" never replaces the one for "matrix"; laptop: ArrowDown + Enter opens the title page, Escape and a click outside close it, no page lock; phones: a tap on a row opens its title page, the dropdown fits the screen's width and ends on screen (also in a 380px-tall window standing in for the keyboard), rows are at least 40px, the page is locked while open and scrolls again after a tap outside closes it; Enter with nothing picked still opens `/?q=heat`; signed out: no header search and `/search/suggest` gives nothing; no console or CSP errors. Laptop, iPhone 13, 13 mini, 14 Pro Max | nothing (busy, stale and short answers are canned with `page.route`) |
| `tick-cancel` | Cancel in list tick-off mode (2026-12-28): All seen / Cancel / Done on one row with 44px targets; Cancel with no change just leaves; after taps (mark, unmark, a watchlisted title) it asks with the count and puts all back; after All seen + tab switch + reload too; a failed undo toasts and stays; Done keeps changes. Laptop and iPhone 375 / 390 / 430; seeds its own list and clears its titles |
| `admin-users` | Admin > Users (2026-12-28): three tabs (Configuration, Users, Usage) with the right one active on each page and no accounts left on Configuration; 22 throwaway accounts sharing a prefix: searching it in other capitals shows "22 accounts match", 20 newest first on page 1 and 2 on page 2 (Next, page marked current, a reload keeps both); Edit (new email) and Delete from page 2 come back to page 2 of the same search with the success message; the email matches too, a typed `_` matches only itself, nothing matching shows the empty state; the admin changes a card's picture in place (menu on screen and above the next card, toast, a 256 px square) and removes it (the initial is back, the picture URL a 404), on the laptop and each iPhone; phones: the search box spans the width beside its Search button at 44px / 16px text with one 44px ✕ inside (no second browser ✕), cards stack, every page link and button is at least 44px, the page row fits one line, tapping Next / Previous works; nothing wider than the screen, no console or CSP errors. Laptop 1536 @1.25, iPhone 13, 13 mini, 14 Pro Max | 22 accounts (deleted at the end) |
| `private-ratings` | private ratings (2026-12-19) with two accounts: A (the gate's account) rates privately and publicly through the API, B (created by the gate) follows A. B never sees A's private ratings in Activity, on A's profile, in A's People count or through B's own token, and sees a flip (PATCH) at once both ways; A sees the lock in Activity, on the movie page and the show's card, the movie and season modals open with Private ticked, unticking in the modal makes it visible to B at once (laptop); the ★ picker saves a private rating when ticked before a score and flips a rated title at once (laptop by click, iPhones through "⋯"); the Private rows fit and are tappable. Laptop 1536 @1.25, iPhone 13, 13 mini, 14 Pro Max | A's ratings of 4 titles (put back after), one list, account B (deleted at the end) |
| `avatars` | profile pictures (2026-12-19): a throwaway account (made in Admin > Users, deleted at the end) uploads a 4032 x 3024 JPEG of about 4-5 MB with an EXIF orientation and a GPS tag; the browser sends only a few dozen KB; stored as a 256 px JPEG without EXIF, turned upright, cached a year (private, immutable) with nosniff; shown round on the profile and in the header (laptop link, iPhone menu sheet) and still there on another page; the admin sees it in Community > People, on the profile (no edit menu), in the people search and Admin > Users; Remove brings the initial and the person icon back (404 for the picture); without JS the plain form uploads and the server shrinks it and strips EXIF; signed out the picture URL redirects to the login page. Laptop 1536 @1.25, iPhone 13, 13 mini, 14 Pro Max; the other account on laptop + iPhone 13 | an account (deleted at the end, its picture with it) |
| `share-avatar` | the owner's picture on a secret share link (2026-12-20), signed out: a throwaway account (made in Admin > Users, deleted at the end) shares a private list; with no picture the visitor sees its initial beside "A list by" and the link's `/s/{token}/avatar` is a 404; after it uploads one (API) the visitor sees it through that URL (256 px, red left / blue right, round at 28 px in line with the text, a nosniff JPEG cached a year, private); signed in, the admin sees it too; `/avatar/{id}` still redirects to the login page; a shared official list (signed out) still shows no owner and no picture; turning the link off makes its picture URL a 404. Laptop 1536 @1.25, iPhone 13, 13 mini, 14 Pro Max | an account with a private list and a share link (deleted at the end), an official public list |

```bash
# app started with SESSION_COOKIE_SECURE=false (WebKit)
PLAYWRIGHT_CORE=<path to playwright-core> timeout 900 node tools/uitest/gates/official-grid.js --base http://localhost:8251 [--out dir]
```

The first four take about a minute and a half together on the box; `avatars` about another minute, `private-ratings` about
two, `share-avatar` about half a minute. On the box, `--jobs gates --suite avatars` runs only the gates named in `--suite` (2026-12-19).

## Add a step

Suites are `tools/uitest/suites/<name>.js` modules: `{ name, description, setup(env), reset(env, data), run(t) }`. Inside
`run`, each check is a `t.step(name, async () => { ...; return 'detail for the report'; })`. Helpers on `t`
(`lib/browser.js`):

- `t.go(url)`, `t.navClick(sel)`, `t.press(handle)` / `t.pressSel(sel)` (tap on phones, click on desktop), `t.waitFor(fn, arg, ms)`
- `t.newTab(js = true)`: a second tab in the same session (same cookies), watched like the main one; `js = false` turns JavaScript off (used by `backnav`).
- `t.newVisitor()`: a signed-out page (fresh browser context, no cookies, watched like the main page; `t.go(url, p)`,
  `t.navClick(sel, p)`, `t.shot(name, false, p)` and `t.noOverflow(p)` take it); `t.submitLogin(p)` signs in on a login page
  that is already open (e.g. `/login?next=/list/12`). Close it with `await p.browserContext().close()`.
- `t.tileAct(stack, 'watchlist' | 'seen' | 'rate' | 'lists')`: a poster's quick action as a person uses it (opens the "⋯"
  chooser on touch viewports, hovers the poster with a mouse). Never click the hidden poster buttons by script.
- `t.mark()` + `t.stillHere(token)`: the action saved in place (no reload / navigation)
- `t.toast(text?)`, `t.noOverflow()`, `t.shot(name, fullPage?)`, `t.assert(cond, msg)`
- `t.api.must(method, path, body)` / `t.api.call(...)` (the run's token), `t.data` (what `setup` returned, plus `prefix`), `t.mobile`, `t.vp`

Rules: wait on events (`waitFor`, `waitForNavigation`), not fixed sleeps; the laptop is often busy. A step that times out (or
reads a page that a navigation just replaced) is retried once and the report says so; pass `{ retry: false }` when a step can't be repeated safely. If the step needs data, seed it
in `reset()` (or at the start of the step) through the API, by the ids or names you created. Register a new suite name in
`ORDER` in `run.js`.
