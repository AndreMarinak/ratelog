# Bugs and issues

Problems found while building and running the fork: what happened, the cause, and the fix (or why it's still open). Newest at the top of each section. Related: [design-decisions.md](design-decisions.md).

## Open

- **YouTube's trailer player can fail a "no console errors" step** (WebKit 390, 2026-12-27, `title` suite "movie rate
  modal"): `pageerror: .../www.youtube-nocookie.com/youtubei/v1/next ... due to access control checks`, raised inside the
  embedded player's own frame, not by the app; the rate steps themselves passed, and the same step passed on 375 / 430 and
  in Chrome. If it repeats, the console check could ignore page errors from `youtube-nocookie.com` only.

- **The Linux box's network drops for a moment during matrix runs** (`net::ERR_NETWORK_CHANGED` on TMDB posters, then a
  "no console errors" step fails): 22 Dec, and 3 runs on 26-27 Dec (up to 19 steps, Chrome jobs and the laptop gate steps).
  Not the app: the same pages pass in the same run on other sizes, and on a rerun. Box-side (its network interface
  re-configuring); not fixed. If it keeps happening, the console checks could ignore `ERR_NETWORK_CHANGED` on
  `image.tmdb.org` only, or the box's network setup could be looked at by its owner.

- **The `seen` suite's upcoming movie can be one the app doesn't treat as upcoming** (box matrix 2026-12-22, 4 steps on every
  browser size; unrelated to that day's change). `findUpcomingMovie` (`tools/uitest/lib/api.js`) takes the first movie in
  Home's Coming soon row more than 3 days out: "Look Back" (TMDB 1591675, "Upcoming Dec 30"). Its own page showed no Upcoming
  badge and a list offered Seen on it, and searching its title found an older film of the same name (1244492). So either the
  row and the title page read different release dates (worth checking in the app), or the pick needs a title whose page
  agrees. Next: compare the row's date with the title page's for that id, then fix the app or make the pick check the page.

- **Admin > Users: deleting an account that follows someone fails with a 500** (found 2026-12-20 by the `community-more` gate).
  `POST /admin/users/{id}/delete` throws `DataIntegrityViolationException`: `users_follows_follower_id_fkey` has no
  `ON DELETE CASCADE`, so the user's own follow rows block the delete (unfollow first and it works). Not fixed here; the gate
  unfollows before deleting. Likely fix: a migration making both `users_follows` foreign keys cascade.

- **Admin → delete user fails for an account that follows someone, follows a title or has ratings** (found 2026-12-19 by
  the `private-ratings` gate, which creates and deletes a second account). `DELETE FROM users` hits foreign keys without
  `ON DELETE CASCADE` from upstream's early tables: `users_follows` (both sides), `movie_follows` / `tv_follows`,
  `movie_ratings`, `tv_ratings`, `season_ratings` (later fork tables cascade). PostgreSQL refuses with
  `users_follows_follower_id_fkey` and the admin page shows an error. Not fixed here (not this feature's scope); the gate
  unfollows before deleting its account. Fix idea: delete those rows in `DeleteUserHandler` first (one transaction), or a
  migration that adds `ON DELETE CASCADE` to those keys.
- **Chrome: `backnav` "reload keeps the origin" fails with a 404 for a hashed script** (found 2026-12-20 by the box matrix
  for profile pictures, and reproduced on unchanged master `66b3d2c7`, so it predates that branch). After `page.reload()` on
  a title page, Chrome reports `404` for `/title-page-7e0a6bbb38dbae44c9ac40e831430bed.js`, though that is the file's
  correct MD5 (the same hash loads on the first visit). All three Chrome widths (1440 / 1728 / 1536), not WebKit. Likely the
  reload's revalidation request for a content-hashed URL (`assets/StaticResources`, `AssetCacheFilter`); the back link
  itself is right after the reload. Not yet investigated.

- **iPhone: tapping a movie tile felt slow, or as if the tap didn't register** (reported by the user 2026-12-08 ~10 PM, on
  list pages and other pages; checked, **not reproduced**; the user: "could have been my device"). Live at the time: 80
  requests, median 0.19 s, max 0.47 s, none over 1 s; signed-in API (Home, Discover, title) 0.2-0.4 s. On master in WebKit
  (iPhone 13, touch), 10/10 first taps on list-page tiles opened the title page in 0.3-0.6 s (laptop Chrome 0.2-0.3 s). List
  tiles have no `:hover` rule that shows anything on a touch screen (iOS Safari spends the first tap on hover when one does);
  three such rules exist outside `@media (hover: hover)` (Discover's old `.browse-bookmark-btn`, Home's `.home-quick`,
  `.list-suggest-dismiss`), but the last two are already visible on touch screens. Limits: Playwright's WebKit is not iOS
  Safari, and signed-in HTML pages on live can't be timed from here. Things that would make a tap feel dead: a title page
  makes 2-3 TMDB calls in a row with no cache for details (`movieDetails`, translations the first time, watch providers), so
  a slow TMDB is a slow tap; the loading bar waits 400 ms, and whether it shows under the status bar in the home-screen app
  is unchecked. If it comes back, note the page, the time, Wi-Fi or cellular, and Safari or the home-screen app.
- **A push can show a 502 for a few seconds** (2026-12-08, 1:35 PM push): one `/api/health` 502 "Application failed to respond"
  right after the push, healthy 15 s later, even though `railway.toml` has a health check. Likely Railway's switch-over to the
  new deployment; harmless so far. Check the deploy log if it lasts longer.
- **Suggestions grid: Back can return to the top after a quick tap following a reload** (found 2026-12-07 by the suite, step
  `listsuggest` "reload keeps the open grid...", intermittent: failed once at 375, then passed at 375 and failed at 430):
  `list-suggest.js` `restoreScroll()` sets `restoring` for 950 ms and `saveGrid()` ignores everything meanwhile, the
  link-click and `pagehide` saves too. A title tapped within a second of the grid coming back is opened without its scroll
  position being recorded, so Back restores the older one (y≈2). Fix idea: let the click / `pagehide` saves through while
  restoring (only skip the scroll-event saves). Not caused by the poster ladder (it adds no layout to the tiles).

- **`SecurityChainIntegrationTest` can fail at random** (seen once, 2026-11-24, searchyear branch; passed on the re-run):
  "posts still need the CSRF token" got `/login?error=true` when signing in. Likely cause: each test signs in from
  `198.51.100.(nanoTime % 250)`, so two tests can share an address, and the lockout test's wrong passwords then count
  against the other's login. Fix: a distinct address per test (a counter), not a random one.
- **Without JS, the title page can't log a rewatch** (rewatch log, 2026-11-24): "Watched again" lives in the Seen button's
  menu, which needs JS; without it Seen toggles as before. The watchlist's To watch button and the API work without JS. Left
  as is (the menu would have to be a separate control without JS, which the user asked not to have).
- **No way to remove an older rewatch in the UI** (rewatch log, 2026-11-24): only the toast's Undo (right after logging) and
  `DELETE /api/v1/rewatches/{id}` remove one. A list of your watches belongs to the diary (roadmap #5, on hold for 2026).
- **An admin can "Save" their own official list, and it doesn't stick on screen** (found 2026-11-24): the toggle is offered
  on every official card, the save is stored and the toast says "first in Official lists now", but pages leave out your own
  saved lists (`GetSavedListsHandler(includeOwn = false)`), so after a reload the card reads "Save" again and keeps its usual
  place. Admins only (only they own official lists). Fix: no Save toggle on your own lists, or count your own saves on pages.
- **A Watching show with rated seasons, moved to To watch from its title page, counts as seen** (rewatch, 2026-11-24): adding
  to the watchlist replaces Watching / Dropped (as before), and a show with rated seasons and no status is seen by the old
  rule for shows rated before statuses existed, so it shows as a Rewatch. Rare (the poster bookmark doesn't touch Watching
  shows); a fix would be to keep such a show Watching, or drop the legacy rule.
- **Remove on the Seen tab keeps a rewatch's `rewatch` flag** (2026-11-24): the flag is set when
  a title is added (seen then or not) and reset by the eye's un-see, but not by "Remove" on the Seen tab (so its Undo restores
  exactly). A title un-seen that way and rated later stays on the watchlist instead of leaving it. Harmless (Remove takes it off).

- **The "Add N unseen to watchlist" count in a list's "⋯" menu can lag behind a poster tap** (compact header, 2026-11-23):
  ticking a poster Seen or Watchlist in place updates the progress line and the tab counts (`list-tick.js`) but not N, until
  the next tab / Sort switch or reload. Pre-existing (the old orange button had the same count); harmless because the server
  recounts when the form is posted, and the confirmation shows the stale N only.
- **On touch screens the poster's "⋯" needs JS** (poster chooser, 2026-11-23): without JS it is a plain button that does
  nothing, and the four controls it stands for stay hidden; the title page still has every action. Showing the four until the
  script runs would flash them on every page load. A Watching / Dropped status and "on your watchlist" are no longer visible on
  posters at rest (by design: only Seen and your score are), only on hover or in the chooser's header and rows.
- **Without JS, the phone title page's "Play trailer" pill overlaps a "Watch the trailer on YouTube" link** (seen in the
  back-link no-JS check at 360px, 2026-11-23): the no-JS fallback link of the trailer is drawn over the pill. Cosmetic and
  only without JS; pre-existing (`fragments/title-info.html` / `title-info.css`).
- **"Not interested" on a suggestion only lasts for the browser session** (`sessionStorage`), so a dismissed title can come back
  the next day. Chosen as the cheap version (2026-11-23); a lasting "never suggest this for this list" needs a small table.
- **List suggestions only find a series through the sampled titles** (lists of more than 10 use 10 of them): the 25-film "Best
  of the 2000s" test list has The Fellowship of the Ring and The Return of the King but no The Two Towers, and when neither is
  sampled the series isn't read, so The Two Towers isn't pinned first. Ratelog doesn't store a movie's TMDB collection; keeping
  it at import (a column or a small table) would let every list title count without extra TMDB calls.
- **"+ Add" on a suggestion reloads the whole list region from the server** (the same view, fetched again, `#listRegion`
  swapped), so on a very long list each add re-renders every item (upstream's list handler reads titles one by one). Fine at
  the sizes in use (25-100 titles); a per-item fragment would be cheaper for lists of several hundred.
- **The first suggestions request after a restart is slow** (3.6 s and once 9 s on the busy dev machine on 2026-11-23, against
  0.8-1.2 s for a list nobody had opened since): the JVM's first TMDB calls pay for TLS setup and class loading. The row is lazy and shows
  a skeleton meanwhile, so the page itself isn't held up.
- **TMDB's recommendations are noisy for some titles** (Inception's include Paycheck, Push and The Dark Tower; The Office's
  include 25-vote sitcoms), so one-title lists can get odd suggestions. The vote floor (50) and the quality factor keep most of
  it out; nothing else to fix on our side without another data source.

- **Series headings mix languages for non-English metadata:** "Part of the {name}" is an English UI string, while the collection name
  comes from TMDB in the metadata language, so a Spanish metadata setting reads "Part of the Toy Story - Colección". The UI strings
  are English-only anyway; fix together with real translations (e.g. `recs.series.title` per language).
- **The old score badges are still in the tile markup, hidden by CSS** (`.home-score`, `.browse-user-score`, the list badge,
  hidden with `:has(.tile-rate)`), so tick-off mode and rated upcoming titles keep showing a score. Harmless; drop them from the
  templates once nothing needs them.
- **The tile's rating picker only gives whole scores (1-10).** A quick rating of 7.75 (from the title page slider) is shown as
  "7.8" on the chip and in the picker, with no score highlighted; finer scores stay on the title page ("Detailed rating…").
- **Opening a tile's add-to-list sheet loads every list with its items** (`CustomListRepository.findByUserId`, one query per
  list, as on title pages). Fine at the admin's ~30 lists; a lighter "my lists" query would help if lists grow a lot.
- **Rating (or listing) a title from a tile is slow the first time it is used** (seen 2026-11-23 in the browser check: one
  rating took more than 8 s): a title from a TMDB row that Ratelog hasn't stored yet is imported first (TMDB details and
  translations), the same as the bookmark and the eye. The tapped score stays dimmed (busy) until it is saved; later taps are
  fast. Idea: import in the background and answer from the stored title once it exists.
- **The To rate view stops at 200 titles per tab** (newest Seen first); rating some makes room. No paging yet.

- **Discover's "Hide titles I've seen" still uses the old TV rule:** it hides a show with any rated season (`LibraryMark.seen` = rated or Watched), while tiles, title pages and list progress now treat a show that is Watching / Want to watch / Dropped as not seen even with rated seasons. Left alone because Discover was being changed on master at the same time; fix by passing the media type into `LibraryMark.seen`.
- **Old bookmark handlers are unused after the Seen merge:** the `.home-quick` fetch handler in `home.js` and the bookmark code in `discover.js` (`form.home-quick`) and `browse.js` (`form.browse-bookmark`), plus their CSS. Home, Discover rows and the grid now render the shared quick-action stack (`fragments/tile-actions.html`), saved in place by `tile-actions.js` with the same `type:tmdbId` key. Safe to delete; `home.js`'s scroll restore is still used by `tile-actions.js`'s fallback. Left in place because Discover was being edited on master.
- **Aired seasons are approximate for shows with three or more unaired seasons** (`AiredSeasons` only sees the last season's date and the next future date). Needs per-season air dates stored, or a TMDB call, to be exact.
- **Owner-only modals on the profile page use `th:if` + `th:replace` on one element** (upstream, `profile.html`: Letterboxd import and create-list modals). `th:replace` runs before `th:if`, so they render on other people's profiles too. Harmless (hidden, and the server checks ownership), but the same pattern made the list page 500 (see Fixed). Fix: wrap in `<th:block th:if>`.
- **The API can't read progress on other people's public lists:** `GET /api/v1/lists/{id}` only serves your own lists and public official lists (other lists are 404 by design), while the web page shows your progress on any public list.
- **The web switch can't mark another user's private list**: upstream's list page refuses to open it, even for admins. Use `PATCH /api/v1/lists/{id}` with `{"isOfficial": true}` (it stays private, i.e. hidden, until its owner makes it public).
- **Title matcher is strict with same-name knockoffs.** Aladdin (1992), Mulan (1998), Hercules (1997), Pocahontas (1995), The Hunchback of Notre Dame (1996) and Strange World (2022) came back `ambiguous` because TMDB has budget animated films with the same title and year. TMDB also dates some films differently (Hamilton 2025, Snow White 1938). Workaround: send `tmdbId`. Idea: tie-break by TMDB vote count when one candidate dwarfs the others.
- **TMDB release-date changes break year matching.** Hamilton (2020) is dated 2025 on TMDB after its theatrical re-release, outside the ±1 year slack. Workaround: `tmdbId`.
- **Old Letterboxd imports look "detailed":** before quick rating existed, imports stored the same score in all five categories. They can't be told apart from a real detailed rating with equal scores, so they were not converted.
- **Float noise in category scores from the API:** categories sent through the API that aren't multiples of 0.25 (e.g. 8.3) display as `8.300000190734863` on the web page because category columns have lower precision. The API itself rounds to 2 decimals; the sliders only produce 0.25 steps.

- **Rating breakdown uses a decimal comma** ("9,00") on title pages in every language (upstream `breakdown.js` replaces `.` with `,`), while the rest of the UI shows "9.05". Cosmetic; left as upstream.
- **"Rate seasons" wraps onto two lines at 360px** in the TV page's phone action row (found in the In-your-lists check,
  2026-11-23). It still fits (no overflow; the row grows a little); the other three tiles stay on one line. Pre-existing.
- **A console 404 on title pages whose trailer has no 1280px YouTube thumbnail** (seen on Finding Nemo and Toy Story,
  2026-11-23): `title-page.js` probes `maxresdefault.jpg`, which YouTube sometimes answers with a 404 instead of its
  120x90 placeholder. The page keeps the 480px thumbnail, so only the console shows it. Pre-existing.
- **`delete-tvshow-rating-modal.html` declares a top-level `const modal`** in a plain `<script>`. Any other top-level `const modal` on the TV page would throw a redeclaration error; wrap it in an IIFE if that page gets more inline scripts.

- **Sorting a list then using "Add the N unseen to my watchlist" drops the sort** after the redirect (the bulk form only sends
  `show` back). Harmless (the list shows in list order again); the bulk form belongs to list progress.
- **Two tabs reordering the same list:** each move is applied to the order saved at that moment (the list is locked per move), so
  nothing is lost or duplicated, but a tab that was open during another tab's moves shows its old order until the next move
  answers with the saved order (then it catches up) or the page reloads.
- **The suite hangs in `backnav`'s "no JS" step at 375 wide** (seen twice on 2026-12-07, `feat/tonight` on a fresh database):
  the step after "title from title is pending on the server" (a new tab with JavaScript off, `t.newTab(false)`) never
  returns on `phone375`, past its own 30 s / 90 s timeouts, so the runner sits until its `timeout` kills it (no cleanup: its
  token, lists and restored statuses are left behind). Desktop and 390 pass the same step. Looks like a puppeteer hang around
  the JS-disabled tab, not an app error; until it is found, run the suite under `timeout` and check the log's last line.

## Fixed

- **Bug sweep, first fixes** (2026-12-28; a code review of the whole app in 20 parts, findings kept privately):
  - *The edit-profile form only on your own profile.* It was included, hidden, on every profile page and filled in with
    that account's details. Now it, and the email, are only on your own (`profile.html`, `ProfileController`).
  - *Passwords are used exactly as typed in the edit form.* It trimmed spaces at either end, while sign-in and account
    creation don't, so such a password was saved one way and checked another (`EditUserController`).
  - *Spring's form-body filter for PUT/PATCH/DELETE is off* (`spring.mvc.formcontent.filter.enabled: false`). Nothing
    used it (pages post forms; PUT/PATCH/DELETE exist only on `/api/v1`, which takes JSON or image bytes), and it read
    those bodies with no size limit before the API's own cap. It also emptied an avatar `PUT` sent with curl's default
    content type.

- **Test clash: the admin-users check hit the write limit** (2026-12-28, first gates run after merging tick-cancel and
  admin-users). Both run as the same admin account; tick-cancel's saves just before spent most of the account's write
  bucket (60 a minute, burst 30), so 11 of admin-users' 22 account creations got `429`. Not an app bug. Fix: the check
  waits for `Retry-After` and retries (up to 5 times), then pauses 45 s so the bucket refills before its later edits,
  deletes and picture changes (a refused delete was the second symptom).

- **Under Community you couldn't open someone else's profile** (user, 2026-12-28: "Under community tab I cant click
  someone elses profile"). The Activity feed showed the poster's name as plain text and drew the avatar without a user id
  (the feed query carried only the username; initials or a picture looked up by name). Only the People panel linked to
  profiles. Fix: the feed carries the poster's id and the picture and name link to `/profile/{id}`
  ([decision](decisions/community-and-accounts.md#activity-posts-link-to-the-posters-profile-2026-12-28)).

- **A friend couldn't sign in** (user, 2026-12-28). His username is `Nicholas`; the live request log shows four failed
  sign-ins, then two more right after an admin reset of his account. Sign-in matched the username exactly (capitals
  included) and ignored emails, although the box says "Username or Email", so `nicholas` or his email address both
  failed with "Invalid username or password." Fix: `security/LoginName` (email or any capitals, one lock per account) and
  no auto-capitalize on the field. Also found: an *admin* (not superadmin) resetting someone else's password must enter
  their own current password; the form says so only to superadmins.

- **Community "Load more" scrolled you back to the top** (user, 2026-12-20: "load more on community makes u scroll up").
  Cause: it was a plain link `/community?limit=N+10`, which reloads the page; the feed is re-queried from the start with a
  bigger `limit`, so it isn't a "page 2" that `data-append` could simply add. Fix: `inplace.js` `data-append-more` fetches
  the longer page, appends only the items after the ones already shown, and `history.replaceState`s the URL to the new
  limit (reload and Back keep the longer feed). On the user's follow-up ("maybe have it auto load as u scroll") the link also
  loads by itself (`data-append-auto`, IntersectionObserver, 150% of a screen ahead, one load at a time, the first failure
  stops it and the link stays to tap). The link is only rendered while `hasMore` and `limit < PageLimits.MAX`. Gate
  `community-more`. Known limit: an item rated by someone you follow between two loads shifts the list by one, so one
  item could appear twice or be skipped (the position-based append has no cursor).
- **Box matrix: a job could test another run's app** (2026-12-19, tooling, `tools/boxmatrix/box-side.sh`): two matrix runs
  at once (two agents) picked the same free port a second apart; the app that lost the race exited ("Port 8301 was already
  in use"), but its job's readiness check only asked `/login` on that port, got the other run's app, and ran its gates
  against it (wrong code, and seeding into the other run's database). A job now counts as up only once its own app's log
  says "Tomcat started on port N", so a lost race ends as "the app did not start" instead.
- **Test processes left running after a run** (2026-12-07/08, tooling): an agent reported its cleanup but left its app running
  on port 8261 for a day, and Maven builds on the Linux box leave a Kotlin build daemon behind. Found and stopped by PID. After
  any run, list your own java/node processes and containers and stop each by PID or name (never by pattern).
- **The iPhone tap check's add-to-list step tapped inside the sheet** (2026-12-07, `webkit-taps.js`): it tapped a fixed point
  to close the sheet, but with 65 lists the sheet reaches 53 px from the top, so the tap landed on the sheet. It now measures
  the sheet and taps halfway up the strip above it (docs/testing.md, WebKit tap check).
- **`PrivateShareLinksSecurityTest` could miss the 429 under load** (2026-12-07): it made a fixed number of visits and expected
  the last to be limited, but a slow machine let the rate window roll over. It now keeps visiting until the 429 (at most 60)
  and checks that the first 30 were 200.
- **The suite hung for 50 minutes in WebKit on the no-JavaScript step** (box matrix, 2026-12-07; test tooling, not the app):
  `t.shot()` waited for two animation frames with `page.evaluate(() => new Promise(r => requestAnimationFrame(...)))`. In a
  WebKit page with JavaScript off, animation frames and timers never fire (Chrome still runs them), so the promise never
  settled; at the job's time limit Docker's stop signal made Playwright close the browser and every later suite failed with
  "browser has been closed". Fix: the waits in `t.shot()` are capped at 3 s, every step attempt is failed as hung after 5
  minutes, `run.js` starts a new browser when one died (before the next suite and before cleanup) and caps `browser.close()`.

- **A show rated as a whole still offered "Mark as not seen" on its poster** (audit, 2026-12-07): the poster's view never knew
  a show's score was a whole-show one, so its Seen wasn't locked; the chooser offered "Mark as not seen" (the server then
  refused it with a toast) and the eye read "Seen (tap to unmark)". `TileMarks.seenLocked()` now locks it from the page's one
  season-ratings query, like the title page ("You rated it, so it stays seen").

- **A tapped tab or pill looked selected twice** (user, 2026-12-07: "when I click a filter, it kinda has two selected or looks
  like it with orange rings"): after an in-place swap the script puts focus back on the tapped tab, and Safari (which never
  focuses what you tap) drew that as keyboard focus, a ring around the active border. On touch screens a pill's hover look
  (an accent border or a filled background) also stayed on the last pill tapped. Focus a script restores after a tap or click
  now shows no ring (`Taps.focus` in `modal.js`; keys still get it), and the tabs', pills' and chips' hover looks only apply
  with a mouse (`@media (hover: hover)`).

- **Tapping outside didn't close menus and sheets on an iPhone** (found 2026-12-06 in WebKit, confirmed by the 2026-12-07
  audit): every outside-close listened for `click` on `document`, and iPhone Safari only turns a tap into a click on something
  clickable, so a tap on a dimmed backdrop or on plain page text did nothing (a tap on a poster closed the menu and opened the
  title). Backdrops now listen for clicks themselves (`Taps.tappable`: every `.modal`, the poster chooser, the rate picker, the
  title page's Seen menu), and the `<details>` menus (search / Discover / Watchlist bar menus, list Sort and "⋯") also close on
  `ratelog:tap`, a tap measured from pointer events. The note that the site header stayed above the backdrop was not
  reproduced (the backdrop covers it).

- **Tapping the ☰ on an iPhone opened the title page** (audit, 2026-12-07): the poster ladder's ☰ was a plain `<span>`, and
  iPhone Safari sends a tap only to something clickable, so it went to the poster link under it instead of opening the "⋯"
  chooser (Chrome's phone emulation sent it to the ☰, so the suite passed). The ☰ is a `<button>` now
  ([posters-and-tiles.md](decisions/posters-and-tiles.md#the-poster-ladder-one-badge-spot-for-score-seen-saved-2026-12-07)).

- **The sign-in lock read usernames differently from the login form** (review, 2026-12-07): the form ignored leading and
  trailing control characters that the lock kept, so the same account got separate counters per spelling; and failures
  from other addresses could stop a signed-in owner from making an API token. Usernames now have one reading for every
  counter, names with control or invisible characters are refused before the password check, and the token form checks
  the owner's lock ([decision](decisions/security-and-limits.md#limits-pass-2026-12-06)).

- **"← Official lists" turned back into "← Lists"** (review, 2026-12-07): after Mark what you've seen, Done, Edit order, an
  admin's Rename, any form that reloads the list, or a reload, because the link only read the `Referer`. The origin now
  rides in the list's URL (`?from=official&cat=...`), kept by the page's own links (`list-origin.js`) and redirects
  (`OfficialOriginRedirectInterceptor`)
  ([decision](decisions/navigation-and-reloads.md#an-official-list-remembers-it-was-opened-from-official-lists-2026-12-07)).

- **List pages showed original-language titles** (review, 2026-12-07): "千と千尋の神隠し" instead of "Spirited Away" on list
  pages, official list pages, secret links and the Edit order toast, because they read the original title while title
  pages and tiles read the stored translation. They now use the viewer's metadata language, else English, else the
  original (signed out: the owner's), from stored data only, and a small backfill stores missing translations for list
  titles ([decision](decisions/official-and-saved-lists.md#lists-name-titles-in-your-language-share-views-too-2026-12-07)).

- **Watchlist, slow pages and a busy title page** (speed review, 2026-12-07):
  - The Watchlist read each title separately (its status, title, rating and one or two descriptions: about eight SQL
    statements per title, 974 for a tab of 120 movies). `GetWatchlistHandler` now loads them per media type in a few batch
    queries (`findByMovieIdsAndUserId`, `findByTvShowIdsAndUserId`, `findByTmdbIdsAndLangs`): 20 statements per view in
    all (session and tile marks included), and on a busy test laptop 6.0 s to 0.5 s per view (filtered: 7.3 s to 0.3 s).
    `GetWatchlistQueryCountTest` checks the number of queries no longer grows with the tab.
  - No compression and no static caching: every page re-downloaded all its JS and CSS (about 0.9 MB), pages were 0.2-0.7 MB
    of HTML. Now gzip (the 120-title Watchlist: 686 KB to 29 KB) and content-hashed static URLs cached for a year (a
    return visit downloads 0 bytes of JS/CSS). Upstream's own `/**` resource mapping meant Spring Boot's
    `spring.web.resources` settings had no effect, so the chain is set in that mapping (`assets/StaticResources`).
    Decision in [platform-and-deploy](decisions/platform-and-deploy.md).
  - Lists (and official lists) loaded every poster at once (150 for a 150-title list); list, ranking and tag posters are now
    lazy after the first row (`loading="lazy"`, `decoding="async"`, width/height so nothing jumps): about 94 of 150 at 1536 px
    and 20 on an iPhone 13 before scrolling.
  - With TMDB slow, a title page's own lazy rows used up the account's 3 TMDB slots, so the page or a search got "TMDB is
    busy". Rows now have their own slots ([security-and-limits](decisions/security-and-limits.md)). Checked with a TMDB
    stand-in answering in 3 s: title page and search load while three related rows run (no busy page).

- **The list toolbar was wider than an iPhone** (audit, 2026-12-07): the phone label "Surprise" next to the dice pushed the
  toolbar past 375-430 px, so the Seen tab and Mark seen were cut off on every list (hidden by `overflow-x: clip`, which is why
  the suite didn't catch it). Phones show the dice alone again (`surprise.css`).

- **API tokens outlived a password change** (review, 2026-12-07): changing or resetting a password ended browser sessions
  but left the account's API tokens working, and admins had no way to cancel them. Now a new password revokes them all
  (`EditUserHandler`), and Admin > Users has "Revoke API tokens".

- **The AI guide had no rule for text written by others** (review, 2026-12-07): list names, reviews and TMDB text reach the
  assistant, and the guide didn't say to treat them as data or to confirm deletes. The guide now opens with "Safety rules"
  (also in `GET /api/v1/me` `rules`).

- **No size cap on API request bodies** (review, 2026-12-07): very large JSON bodies were read in full before validation, so a
  burst of them could use a lot of memory. Bodies over 1 MB now get `413 body_too_large` (`ApiBodyLimitFilter`).

- **An official list's owner could rename it after it was marked** (review, 2026-12-07): the name every account sees could be
  changed without an admin. Now only admins rename official lists (`UpdateListHandler`; `403 official_name_locked`).

- **Creating an API token didn't ask for the password** (review, 2026-12-07): a signed-in session was enough. The form now
  asks for the account password, counted by the sign-in throttle (`CreateApiTokenHandler`, `ApiSettingsController`).
- **Poster ladder, caught before release (2026-12-07):** (1) on upcoming posters the ☰ sat under the "Upcoming · Dec 11" badge,
  which nearly fills a phone poster (WebKit release gate); it moved top right. (2) `position: relative` on the bottom group
  (to overlay the ☰ on the ★'s slot) re-anchored list tick-off mode's check, which is `position: absolute` top right of the
  poster, to the bottom group, so the suite's phone tick-off step couldn't reach it; tick-off mode sets the group back to
  `position: static`. Lesson: a new positioned ancestor moves every absolute descendant, check the tick-off and Upcoming states.

- **A list opened from Official lists went back to Lists** (user, 2026-12-07): official lists always showed "← Lists". Opened
  from `/lists/official` (any tab) the link now reads "← Official lists" and returns to that tab
  (`OfficialListBackLinkInterceptor`, same-app Referer only). Other entry points keep "← Lists". *(The Referer alone was lost
  after a reload or mode switch; fixed the same day, see above.)*

- **Two Stats buttons on the laptop profile** (user, 2026-12-07): the header's Stats icon and the profile's own Stats button showed
  at the same time from 901px. The profile one is now phones-only (`follow.css`); on phones the header icons are hidden.

- **Every visitor looked like the same address on Railway (2026-12-07, fixed the same night).**
  - The new client-address default, `forwarded-for`, took the right-most `X-Forwarded-For` entry. On Railway that
    entry is the edge's own public address, so the sign-in lock and the signed-out request limit counted all visitors
    together.
  - Found by checking `GET /api/v1/me/connection` on live right after release: the resolved address matched the last
    `X-Forwarded-For` entry, not `X-Real-IP`.
  - Fix: the default is now `header` (`X-Real-IP`), which Railway's edge always replaces with the real address (verified
    with a spoofed value). The tests that vary the address through `X-Forwarded-For` pin that strategy.

- **Searching for text with braces or a plus sign** (found 2026-12-06): `GET /api/v1/search?q={x}` answered `500`, and `C++`
  reached TMDB as `C  `. Cause: the query was put into the TMDB URL as part of the URI template. Fix: it is a URI variable
  now (`TmdbClient`), so any text is sent literally. Test: `TmdbClientYearTest`.
- **A rewatch date with an extreme year gave a `500`** (found 2026-12-06): `watchedAt` years far outside the calendar
  overflowed the epoch milliseconds, and `0001-01-01` was accepted. Fix: such input is `400 invalid_date`, and dates before
  1870 are refused (`ApiRewatchController`, `LogRewatchHandler`).
- **Slow TMDB answers could slow every page** (found 2026-12-06): searches and title pages held a database connection while
  waiting for TMDB, so many slow TMDB requests at once left none for other pages. Fixed by the limits pass
  ([security-and-limits.md](decisions/security-and-limits.md#limits-pass-2026-12-06)).

- **A Thymeleaf fragment named like an HTML element pulls in every such element** (found 2026-12-06 building Surprise me,
  before release): `~{fragments/surprise :: button(...)}` is also a markup selector, so it rendered the fragment *and* the
  sheet's `<button data-close-modal>` from elsewhere in the file, a stray ✕ next to the button. The fragment is `trigger`
  now, and a test checks the rendered trigger has one link and no close button. Name fragments so they can't match a tag
  (`button`, `form`, `a`, `nav`...) when the file has other elements of that name; `share :: button` is safe only because its
  file has no other `<button>`.
- **The same title could be rated twice** (found 2026-12-06): nothing in the database stopped two overlapping first ratings
  (two quick taps on the poster's score picker, two tabs, an API retry), so 8 overlapping `PUT /api/v1/ratings/movie/949`
  left 8 rows (listed 8 times, Stats counting 8, deleting one left a "ghost" with another score). Fix: `V1151` merges any
  duplicates (the newest row keeps its scores, with the earliest date and any review only an older copy had; shows keep the
  newest whole-show score and get their score recomputed) and adds unique keys on `movie_ratings (user_id, movie_id)`,
  `tv_ratings (user_id, tv_show_id)` and `season_ratings (user_id, tv_show_id, season_number)`. A new movie rating is an
  upsert on that key (`RatingDAO.upsert`), TV saves are serialized per show (above), and the API's movie PUT updates the
  rating another request just created instead of answering 409. Test: `ApiRatingControllerTest`; the migration was run on a
  database seeded with duplicates.

- **Two quick TV rating saves could drop a season** (found 2026-12-06): every TV save deleted all of the show's season rows and
  re-inserted the list read at the start of the request, so overlapping saves undid each other (seasons 2-7 rated in
  overlapping pairs kept only 1, 2, 5, 6; a season saved with a whole-show score was lost), all with a success message.
  Fix: `TvRatingRepositoryImpl.save` takes a per-user, per-show transaction lock (`pg_advisory_xact_lock`, works before the
  rating row exists) and writes only what changed since the rating was read (`TvRating.stored`, `TvRatingChanges`): the
  seasons added, changed or deleted and the whole-show score; the show's score is then recomputed from the rows in SQL.
  Removing an emptied rating row skips it if a season was saved meanwhile. Test: `TvRatingChangesTest`.

- **"Mark as not seen" on a show rated as a whole moved it to Watching** (found 2026-12-06): the Seen toggle sent every
  seen, rated show back to Watching, and "rated" includes a whole-show score, so a show with one score and no rated seasons
  landed in Continue watching with the toast "you rated seasons of it". Fix: a show rated as a whole is like a rated movie
  (`SeenState.ratedAsWhole`): while it's seen, its Seen is locked by the score (the title page hides "Mark as not seen" and
  says the rating keeps it seen; the toggle answers "You rated it... Delete the rating to un-see it"). Making it truly not
  seen would mean deleting the score or changing the seen rule in every query; shows rated by season still go back to
  Watching. Test: `ToggleSeenHandlerTest`, `ActionsViewTest`.
- **Rating a title from its poster ★ on the watchlist's To watch tab broke the tile** (found 2026-12-06): `tile-rate.js`
  dropped the Remove button of any rated, Watched tile (meant for the Seen tab only), so a rewatch lost its Remove; and a
  title rated before statuses existed (no status, on the watchlist) went from "Want to watch" to "Watched", which the script
  read as leaving the tab: the tile vanished and the counts moved while it was still on the watchlist. Fix:
  `applyWatchlistPage` checks the open tab: To watch keeps a tile while it's on the watchlist, Seen while it's seen, other tabs
  follow the status; Remove is dropped only on the Seen tab.
- **Titles rated before statuses existed were missing from the Seen tab** (found 2026-12-06): they count as seen everywhere
  (title pages, tiles, list progress, Stats), but the Seen tab and `GET /api/v1/statuses?status=watched` only listed Watched
  status rows, and `V1020` (statuses) backfilled none. Fix, without rewriting data: `LegacySeenRepository` (one query: a rating
  and no status) adds them to the Seen tab, the unfiltered API list and `counts.watched`, as Watched dated by the rating.
  Test: `GetWatchlistHandlerTest`.

- **The API key icon was off the screen on phones** (user, 2026-12-06: "can I see the token icon on mobile and click it?"):
  on your own profile the header row (name + edit / import / stats / key icons) didn't wrap, because its wrap rule lives in
  `follow.css`, which `profile.html` only loaded on other people's profiles (for the Follow button). On a 390px iPhone the key
  started 2px from the right edge. `follow.css` now loads on every profile; the icons wrap under the name. Found in WebKit.
- **Search results skip most of each TMDB page** (upstream, found 2026-11-24 building the search Year menu): results page N
  shows the first 9 titles of TMDB page N (Any: of movies and shows interleaved) and page N+1 starts at TMDB page N+1, so
  titles 10-20 of every TMDB page (and most shows for Any) never appear, however far you scroll. `SearchHandler`'s
  `take(PAGE_SIZE)`. A decade (fork) shows every match of the pages it reads, so it is not affected.
  **Fixed 2026-11-24:** a results page is now the whole TMDB page (20; 40 for Any), `hasMore` from TMDB's page count.
- **"⋯" not in the corner on iPhone, eye / ★ too high** (user, 2026-11-24: "the 3 dots ... are NOT at the top right" on Home
  and Discover, after the 2026-11-23 fix): Safari (WebKit) sizes an absolutely positioned box with `left: 0; right: 0`, an
  `aspect-ratio` and padding 8px too narrow (90px on a 98px poster), so the overlay holding "⋯" and the marks was smaller than
  the poster: "⋯" 12px from the right edge, the marks 16px from the bottom. Chrome (and its phone emulation, which every check
  used) draws it correctly. Found with Playwright's WebKit on an emulated iPhone 13; fixed by `width: 100%` in `.tile-actions`
  (the Ratings cards, positioned from the right, reset it to `auto`). Lists and the watchlist were fine: their overlay has a
  fixed height, no aspect-ratio.
- **Deleting a list went to your profile** (user, 2026-11-24: "deleting a list takes me to the community page?"): it now goes
  to the Lists tab with "List deleted."; new-list errors go back to the page you were on, not the profile. See
  [navigation-and-reloads.md](decisions/navigation-and-reloads.md#where-actions-land-audit-2026-11-24).

- **"Rate it?" after Seen on a movie page reloaded the page** (left from the movie in-place rating fix, fixed 2026-11-24): the
  prompt's form in `fragments/title-actions.html` had no `data-inplace`; it now swaps `#your-rating, .title-panel` like the Rate
  modal (inplace.js sends the tapped score button's value). The `seen` suite step waits for the in-place update.
- **Year menu closed itself after picking a decade** (user, 2026-11-24: "I never see the popup it kinda glitches real quick …
  I'd have to click back on year to then see those popup"): choosing 2020s applied the filter in place, and the swap redrew the
  bar with every menu closed, so the decade's years (2020-2027) only appeared after opening Year again. Two causes made it look
  like a glitch: the menu closing, and the bar showing **unstyled for ~0.5 s after every in-place filter**, because the bar's
  own `<link rel="stylesheet">` was swapped in again and re-downloaded (static files are `no-store`). Fix: decade options
  (and streaming services) carry `data-keep-open`, and `view-swap.js` re-opens that menu on the new bar with focus on the
  same option and the years scrolled into view; region stylesheets stay loaded in `<head>`, so nothing flashes. Covered by
  `BrowseBarViewsTest`, `BrowseTemplatesTest` and the feature's browser check (1440 / 390 / 360).
- **The open filter panel ran under the phone's bottom nav** (found in the browser check, 360x740, 2026-11-24): panels are
  up to 60vh tall and open under the bar, so on a short phone the last rows sat behind the fixed bottom nav and a tap there
  hit the nav (Home). `browse-bar.js` now ends the panel above the nav, scrolling the page up a little when there's less than
  240px of room.

- **Typing in the header search scrolled the page up** (user, laptop, 2026-11-24: "as I type in search bar it scrolls me up,
  check all the search bars"): every keystroke moved the page up ~64px on every page, laptop and phone. Cause:
  `html { scroll-padding-top: 88px }` (meant to keep anchor jumps clear of the sticky header) made Chrome treat the search box
  inside that sticky header as hidden under the padding, so it scrolled to reveal it on each keystroke; the box moves with the
  page, so it never got there. Fix: the 88px offset is now a zero-specificity `scroll-margin-top` on jump/focus targets
  (`:target`, `[id]`, links, buttons, inputs…) with the header's own controls at 0 (`nav.css`). Checked: no jump on Home,
  Discover, Ratings, Lists, Community and search results at 1440 and 390; `#seasons` and Tab focus still land below the header.
  The Ratings name filter and Community user search only scroll to bring an off-screen box into view (normal browser behaviour).

- **Saving or deleting a movie rating reloaded the whole title page** (user, 2026-11-24: "also does editing the rating when clicked on movie cause a refresh?"): the
  Rate modal (quick and detailed, create and edit) and the delete confirmation were plain posts that redirected back to
  `/movie/{id}`. Both now save in place like the TV seasons (`data-inplace="#your-rating, .title-panel"`): toast, "Your
  rating" and the action panel are swapped in. The unrated page renders an empty `hidden` `#your-rating` stand-in so the card
  has a region to land in (inplace.js reloads when a region's count differs). Without JS still a post and redirect. Covered by
  `MovieRatingTemplatesTest` and the `title` browser suite (create, edit quick, edit detailed, delete, `?rate=edit`, each
  with the page marker surviving).
- **"Recommended for you" never loaded after switching Discover between Movies and TV in place** (found in the browser check
  while building the row, 2026-11-23, never shipped): the row's placeholder carried `<noscript><style>...is-pending { display:
  none }</style></noscript>`. `view-swap.js` parses the new view with `DOMParser`, which runs without scripting, so the
  `<noscript>` content became a real `<style>` once imported: the placeholder was hidden, never intersected the viewport and
  was never fetched. The `<noscript>` now sits outside the row, on Home only (Home has no in-place swap); Discover's
  placeholder has none, like its other pending rows. `ForYouTemplatesTest` checks it.

- **The To rate view's All / Movies / TV tabs added a Back step each** (found in the phone-Back work, 2026-11-23): they were
  plain links, and `ratings-unrated.js` kept the section it found on load, so swapping the section in place would have left
  its "rated, leave the view" handler working on a detached copy. The section is now a view-swap.js region (the tabs replace
  the URL) and the script looks it up on each event. See [decisions/ratings.md](decisions/ratings.md#ratings-load-as-you-scroll-2026-11-23).
- **Paged rankings could repeat or skip a title** (ranking scroll, 2026-11-23, caught before shipping):
  `ROW_NUMBER() OVER (ORDER BY score DESC)` had no tiebreaker, so titles with the same score could come back in a different
  order in the next page's query. Ties now rank by rating id in both ranking queries (and in the in-memory test fakes).
- **Discover's TV mode showed movie lists in its Official lists row** (user, 2026-11-23): `DiscoverOfficialListsAdvice` loaded
  every official list whatever the mode, so `/discover?type=tv` showed "AFI 100" and the other film lists. It now passes Discover's
  `type` to the lists query, which keeps only lists with at least one title of that type (`findOfficialContaining`); none = no
  row. See [decisions/watchlist-and-seen.md](decisions/watchlist-and-seen.md) ("Watchlist opens on Movies; Discover's Official lists follow Movies / TV").

- **User search was case-sensitive, and `_` was a wildcard** (upstream, found 2026-11-23 building Community's People list):
  `UserDAO` searched `username LIKE CONCAT('%', :username, '%')`, so "Mari" missed "marisol", and since usernames may contain
  `_`, "a_b" also matched "axb". Now `LOWER(username) LIKE LOWER(:pattern) ESCAPE '!'` with `_`, `%` and `!` escaped in the
  pattern (`UsernameSearch.likePattern`), results A-Z. Still: the box needs 3+ characters (usernames' minimum length), so "an"
  finds nobody; the People list shows everyone anyway.
- **The profile follow button was an unlabeled icon** (user, 2026-11-23: "its not very clear"): a user-round-check icon to
  follow and user-round-x to unfollow, with no text and only a tooltip. Replaced by the labelled Follow / Following button; see
  [decisions/community-and-accounts.md](decisions/community-and-accounts.md) ("Community: People and Follow buttons").
- **Rating several seasons of a show reloaded the TV page after each one** (user, 2026-11-23: "on a tv show rating when im
  rating mult seasons it reloads the page after each rating"): the season rate modal and the delete confirmation were plain
  form posts that redirected back to `/tv/{id}`, so every season cost a full page load (and a TMDB call) and the scroll
  jumped. Both forms now save in place (`data-inplace="#seasons, .title-panel"`, `static/inplace.js`): the modal closes, a
  toast confirms, the season cards and the action panel (your overall score, Seen) are swapped in from the page. The cards'
  expand handler moved from an inline script to a delegated `static/tv-seasons.js` (an open card stays open after the swap),
  and `breakdown.js` redraws category bars in swapped-in regions (`inplace:swapped` event). Without JS it is still a post and
  a redirect.
- **Two search boxes on the search results page** (user, phone, 2026-11-23): the earlier fix removed the Browse bar's field on
  Home, but `/?q=…` still had its own "Search movies & TV shows" box under the header search. It's gone; see [decisions/home-and-discover.md](decisions/home-and-discover.md).
- **Going back to Discover's grid or search results only showed the first page again** (found building the back links,
  fixed 2026-11-23 in "One Back leaves the page"): every page is sent with `Cache-Control: no-store` (Spring Security's
  default), so Chrome keeps no page in its back/forward cache and Back (or the title page's back link) reloads the page, losing
  the pages "Load more" / infinite scroll had added. `browse.js` and `search.js` now remember the loaded pages and the scroll
  position per tab and, on Back / Forward, reload or the "← Discover" / "← Search results" link, fetch those pages again and
  scroll back. Allowing the back/forward cache was the other idea; it would also keep stale Seen / bookmark states.
- **Every Ratings filter and list tab added a history entry** (2026-11-23, user: "the back button thing is REAL annoying on the
  phone"): `ratings-filters.js` and `list-filter.js` used `history.pushState`, so the phone's Back stepped back through each filter
  before leaving the page. They now replace the URL (keeping back-nav.js's state); Discover, the list Sort menu and the watchlist
  tabs switch in place too instead of loading a page. Housekeeping in the same change: `browse.js` still had a grid bookmark
  handler for `form.browse-bookmark`, which no template renders since the poster quick actions (`tile-actions.js`); removed.
- **Poster buttons kept their hover look after a tap on phones** (found building the poster chooser, 2026-11-23): touch
  browsers keep `:hover` on the last element tapped, so a tapped bookmark / eye / ★ stayed enlarged and recoloured, and the
  new "⋯" turned orange-on-orange (dots invisible) while its chooser was open. Hover styles on poster buttons now only apply
  under `@media (hover: hover)`.
- **Tapping the dimmed page around the phone rating picker opened the poster under it** (tile rating, found in the poster
  chooser's browser check at 360px, 2026-11-23): `tile-rate.js` closed the picker on `pointerdown`, which hid the backdrop
  before the tap's `click`, so the click landed on whatever poster was underneath and opened that title. The backdrop now
  closes the picker on its own click (the chooser's backdrop works the same way).
- **The rating picker and the tile list sheet gave the focus back to a hidden button** (2026-11-23): on touch screens the ★ and
  list buttons are now hidden (the chooser opens them), and `focus()` on a hidden element does nothing, so the focus was lost.
  On touch screens `tile-rate.js` now returns it to the poster's "⋯" (the button the chooser was opened from), and points
  the picker at "⋯" while the ★ is hidden. A score tapped on a phone doesn't always take the focus either, so a focus left on
  nothing is also given back.

- **The login page loaded no fonts** (upstream, found 2026-11-23 in a browser check): `/fonts/**` wasn't public, so a signed-out
  visitor's font requests were redirected to the login page and the browser got HTML ("OTS parsing error: invalid sfntVersion").
  `/fonts/**` is now public like the stylesheets.
- **Suggestion tiles and the tile sheet's "New list" after merging** (2026-11-23): suggestion tiles now pass your score to the poster
  ★ (the rule for every tile source), and "New list" in a tile's sheet shows the rate-limit message instead of re-posting the form.
- **Series / "More like this" tiles showed an empty ★ on rated titles** (found merging tile rating with the title-page rows,
  2026-11-23): `TileActionsView.of(...)` needs `score` since tile rating; `RelatedRowViews` now passes it (test added). Rule for
  any new tile source: pass `score` (and `detailed` when known).
- **Letterboxd import messages never showed** (upstream, found 2026-11-23): the import redirected to `/profile`, which redirects
  again to `/profile/{id}`, and flash messages only survive one redirect, so "Could not parse the CSV file" was never seen. The
  import now redirects straight to `/profile/{id}`.
- **Kotlin default values on a `@Configuration` constructor broke startup** (found 2026-11-23 by the new security-chain test):
  `SecurityConfig(..., @Value(...) val x: Boolean = false)` makes Kotlin add a second constructor; Spring then could not pick
  the primary constructor of the CGLIB subclass ("No default constructor found"). The defaults live in the `@Value`
  expressions instead.
- **Cross-origin requests were allowed with credentials** (upstream `WebConfig`: any origin plus `allowCredentials(true)`).
  The mapping no longer allows credentials, and the session and remember-me cookies are `SameSite=Lax` (2026-11-23).
- **Upstream follow buttons, rating deletes and `/status` redirected to the raw `Referer`.** They now use `BackPath`, so only a
  same-site path is used (security hardening, 2026-11-23).
- **`limit` query parameters reached the database unchecked** (`/community`, `/profile/{id}`, `/movies`, `/tvshows`): a
  negative value returned a 500. Clamped to 1-1000 (2026-11-23).
- **A superadmin could change their own password without the current one**, and the profile form hid the field for them.
  Changing your own account now always asks for it (2026-11-23).
- **Errors in `GlobalExceptionHandler` left no trace** (upstream): it turned every exception into a 500 without logging.
  It now logs the method, path and a redacted stack trace (2026-11-23).

- **Two search boxes on Home** (user, 2026-11-23): the header search and the Browse bar's "Find a title" both searched titles. The bar's field is gone; the header search is on every page.
- **"← Best Disney Movies" opened the list at the top** (found in the back-link browser check, 2026-11-23): the label and
  URL were right, but the list page never named itself, so `back-nav.js` didn't treat it as a page to come back to and the
  title kept the server's link (from the Referer), a plain link that loads the list fresh. Cause: `BackNavInterceptor` read the
  model's `list` as upstream's `CustomList`, while the list controller puts a `ListDetail` there (the unit test had used the
  wrong type too). It now reads `ListDetail`, and the test uses what the controller really adds. While checking, `back-nav.js`
  also learned to put the scroll position (and a row's sideways scroll, which no browser restores) back on Back / Forward to
  the page a title was opened from, unless the browser already did or you have scrolled yourself.
- **The back link first pushed the phone title down 28px instead of 16px** (same check): the header's bottom margin and the
  link's negative margin collapse into one, so the first margins left a bigger gap than planned. Margins now account for the
  collapse (`back-nav.css`); the title moves 16px on phones and desktop.
- **A Seen toggle on any poster outside the list changed the list's "You've seen 9 of 25"** (found 2026-11-23 while building list
  suggestions): `list-tick.js` updates the progress from every `tile:changed` event on the page, and until now every poster on a
  list page was a list title. The suggestions row's posters aren't, so `list-suggest.js` stops their event (capture phase on
  `document`) unless the tile has just been added to the list. Checked in the browser: toggling a suggestion's eye leaves
  "You've seen 1 of 10" alone.

- **No way to delete a rating from the rating editor** (user, 2026-11-23: "im not able to delete a rating when i go to edit"): the
  panel's "Edit rating" opens the rate modal, which only had Quick / Detailed / Save; the delete was a 28px trash icon at the bottom
  of the "Your rating" card. Both rate modals (movie, TV season) now show "Delete rating" under Save in edit mode; it closes the
  editor and opens the existing confirmation (`title-page.js`, the TV season travels on `data-season`).
- **Ranking cards' quick actions sat at the bottom of the page** (found 2026-11-23 in the browser check of the tile rating
  work): the new `.tile-actions` overlay is positioned against its wrapper, and the Ratings tab's new `.rank-item` wrapper had no
  `position: relative`, so every card's actions stacked in the page's bottom-right corner. Fixed in `tile-actions.css`; the same
  check added `position: relative` to `.watchlist-item`.
- **A tile's add-to-list sheet would have relabelled the title page's "In N lists" button** (found 2026-11-23 while wiring the
  tile sheet): `list-membership.js` updated every `[data-list-button]` on the page after any toggle. On a title page with
  recommendation tiles, ticking a list for a recommended title would have shown its count on the page's own button. It now
  leaves the page's button alone when the sheet belongs to a tile (`[data-tile-sheet]`) and tells the tile with a
  `list:membership` event.

- **The add-to-list toast was hidden behind the sheet** (found in the In-your-lists browser check, 2026-11-23): once the
  sheet stayed open after a tap, the "Added to X" toast (z-index 90) sat under the modal backdrop (z-index 1000). It now
  shows above the backdrop while the sheet is open, and on phones at the top of the screen so it doesn't cover the lists.
- **A just-unticked list still looked selected on phones** (same check): touch screens keep `:hover` on the last tapped
  row, and the hover style (accent border and name) read like a tick. Hover styles are now neutral on `(hover: none)`.
- **Lazily loaded title-page rows came in unstyled** (found in the browser check of "More like this", 2026-11-23): the skeleton
  section carried the `<link>`s for `home.css` / `title-related.css`, and `title-related.js` replaces that section with the fetched
  rows, so the styles were removed with it and the posters stacked as a plain list. The links now sit beside the section, and a
  template test checks they come before it. Rule for any swapped-in fragment: keep its styles outside the element that gets replaced.
- **Unchecking "Public" on an official list did nothing, silently** (open since official lists; fixed 2026-11-23): the
  `OfficialListsStayPublicRepository` decorator turned every save of an official list back to public. With official lists allowed
  to be private (hidden), the decorator is gone and the edit modal's checkbox works; the list then reads "Official · Hidden".
- **An admin marking someone else's private list official made it public** (audit-style side effect of "official implies
  public", via `PATCH /api/v1/lists/{id}`): marking and un-marking no longer change visibility, so the owner's choice stands.
- **Full-screen loader on every navigation** (user, 2026-11-23, on the watchlist): upstream's `beforeunload` overlay covered the
  page for every link, even fast ones. Replaced by a thin top bar that only appears after 400 ms.
- **Ratings count dropdown cut its number off on phones** (found in the 360px screenshots, 2026-11-23): the phone filter grid gives
  the count a quarter of the row (~76px at 360px), which leaves ~16px of text once the chevron or ✕ is in it ("25" showed as
  "2", and "100" never fit, also before). With JS the count is now a fixed 96px; the no-JS grid is unchanged.
- **Headless Chrome hangs on a screenshot taken while a navigation is pending** (browser checks, not the app): a
  `page.screenshot` between a click and the next page's commit timed out after the protocol timeout. Check the progress bar by
  sampling it in the old page (`requestAnimationFrame` into `sessionStorage`, read on the new page) or on in-place loads instead.
- **Unknown URLs answered with a JSON 500** (upstream, found 2026-11-23 while checking the trailer change): logged in, `/no-such-page`,
  `/movie/abc` or a missing `.css` returned `{"message":"Internal server error"}`. Upstream's `GlobalExceptionHandler` catches every
  `Exception`, including Spring's `NoResourceFoundException`. `system/NotFoundAdvice.kt` (ordered before it) now answers a "Page not
  found" page with a 404 (405 for a wrong method), a JSON 404 under `/api/`, and an empty 404 for missing files.
- **Trailer thumbnail only 300px wide on desktop**, leaving half the middle column empty (user screenshot, 2026-11-23). It now fills
  the column (up to 720px) with the 1280px YouTube thumbnail where one exists.
- **List items could only be appended** (2026-11-22, fixed 2026-11-23): there was no reorder or insert-at-position, so restoring a
  removed title to its rank (Coco at #3 in the Disney list) meant deleting and recreating the list. Now: reorder mode on the list
  page, `position` on API items, `PATCH .../items/{type}/{tmdbId}` and `PUT .../order` (roadmap 19).
- **Reorder mode's number field showed no digits on phones** (found in the list-order walkthrough, 2026-11-23): form.css's
  `input:not([type="checkbox"])` (18px side padding, 40px height) outweighed `.list-order-input`, leaving 4px for the number in a
  40px field. Fixed with a more specific selector (`.list-order-place input.list-order-input`); keep that in mind for any small input.
- **Drag auto-scroll crawled upwards on long lists** (found in the 40-title walkthrough, 2026-11-23): `generic.css` sets
  `scroll-behavior: smooth` on the page, so each per-frame `scrollBy` restarted a smooth scroll instead of moving. The page
  now scrolls instantly while a drag is in progress (the inline style is removed when the drag ends).
- **A moved row could end up under the fixed bottom bar**: after an arrow move the row is scrolled into view with
  `scrollIntoView({block: 'nearest'})`, which put it at the very bottom of the screen, behind the "Editing the order" bar (and the
  phone tab bar). Rows now carry `scroll-margin` for the sticky header and the bar.
- **API `position` had gaps after removals** and ties after old appends, so it didn't match the rank on the page. It is now the
  1-based place in list order (position, then id), the same number the page shows; every reorder also rewrites the stored
  positions as 1..n.

- **Official list pages said "← admin's profile"** (found in the official-lists walkthrough, 2026-11-23): the back link pointed at the owner's profile, exposing an owner the cards deliberately hide. Official lists now go back to Lists.
- **"Remove from official" wrapped onto two lines on phones**: the list title column is narrow next to the owner's Public tag and buttons. Shorter labels ("Make official" / "Remove official") that never wrap; checked at 390 and 360px.
- **api.md's Tags example swallowed the Ratings heading:** its `curl` code block was never closed.
- **TV auto-Watched was premature** (open since the statuses feature; user asked 2026-11-23): rating any season marked the whole show Watched. Now rating a season makes it Watching, and Watched only once every aired season is rated (see design decisions).
- **"Hard to change status or remove" on /watchlist** (user, 2026-11-23): tiles were plain links with no actions. Every tile now has Seen / Watching / Remove buttons, in place, with Undo.
- **Watchlist toasts wrapped onto four lines on phones** (found in the 360px screenshots): a toast fixed at `left: 50%` shrink-wraps to half the screen. `width: max-content` (capped at the screen width) fixes it; the same applies to any centered fixed toast.
- **"Watching" was cut to "Watc..." on watchlist tiles** at desktop and phone widths: three labelled buttons didn't fit a card. Narrow cards now give the first action its own row and make Remove a square ✕ (container query on the card).
- **The Upcoming badge looked indented when it wrapped inside the title** (`h1`): it now sits on its own line right under the title.
- **`hidden` loses to `display` rules again** (see the button note below): the tile stack's forms and the watchlist tiles set `display`, so `[hidden]` needed explicit `display: none` rules (`tile-actions.css`, `watchlist.css`).
- **Kotlin test names can't contain `;`** (or `:`, `.`, `/`, `<`, `>`, `[`): `Name contains illegal characters` at test-compile. Use commas or "and".

- **Ratings page posters stretched on phones.** Upstream `.card img:first-child` stretched to the card height, which grows when genre chips wrap. ratings.css keeps a 2:3 box on phones and crops with object-fit: cover elsewhere.
- **Discover genre rows were nearly all current releases** (TMDB popularity sort). Now all-time most-voted, rated 7+.

- **Flaky Discover timing test.** `GetDiscoverRowsHandlerTest` gave the instant rows only 300 ms; under parallel builds one missed it and showed as pending. The test now waits up to 1.5 s (the slow row stays blocked on a latch, so the assertion still proves the timeout path).

- **Stale classes after merging branches (local builds only).** After merging `feat/listprogress`, `HomeDashboardViewTest` failed with `NoSuchMethodError: toCard(ListSummary, boolean)`: the branch added a defaulted parameter, and Maven's incremental Kotlin compile didn't recompile `HomeDashboardView.kt`, which calls it. `mvn clean package` fixes it. Run `clean` after merges that change signatures. Railway's Docker build always starts clean, so production is not affected.

- **List page 500 for a missing or private list** (upstream, found 2026-11-23 while testing list progress): `list-detail.html` had `th:if="${isOwner}"` and `th:replace` (edit/delete modals) on the same element. Thymeleaf runs `th:replace` first, so the modals rendered with a null list ("Property 'id' cannot be found on null") instead of the "not authorized" message, and were also rendered (hidden) for non-owners. Fixed with a `<th:block th:if="${isOwner}">` wrapper.
- **No way back from a list page** (2026-11-23): you had to tap the Lists tab again. Added a "← Lists" / "← {owner}'s profile" link above the title.
- **Home "Coming soon" More link opened the unfiltered grid** (found 2026-11-23 while renaming Browse). It used `decade=upcoming`, which the parser rejects (a decade looks like `2010s`) and the page silently ignores. Now `year=upcoming`; "In theaters" also moved from the alias `sort=release_desc` to the canonical `sort=newest`. A test parses every home row's More link and fails on any ignored parameter.
- **api.md's Browse section rendered as one code block:** the Home section's `curl` example was never closed.
- **"Find a title" wrapped onto its own line in the bar at desktop widths** once a menu showed its value ("Genre · Horror"), leaving a mostly empty second row. Flex lines break on an item's basis (260px), not its 180px minimum, so the field wrapped although it fit. It now starts at 180px and grows to 260px (`browse-bar.css`); found in the Discover screenshots at 1440px.

- **White flashes when scrolling on phones.** The dark background was a gradient on `body` only (no background color), so the canvas behind it showed white during overscroll / browser-toolbar resizes. `html` now has a solid `var(--bg)` and `color-scheme: dark` (generic.css).

- **Mobile bottom nav had 6 items** after Watchlist was added. Now 5: Home (leftmost), Movies, TV, Watchlist, Lists; Browse, Tags, Community, Profile and Configuration moved into the menu sheet. (Later the same day Movies + TV became one Ratings tab, which freed the slot for Discover.)
- **Home page posters were blurry** (upstream `w185` stretched). The new home rows load `w342` (+ `w500` for 2x screens); search results and list covers too.

- **Title detail page 500 when TMDB can't load the title** (upstream, 2026-11-23): the templates read `movie.posterPath` / `show.posterPath` with no movie or show in the model. The layout and modals now render only when the title loaded; otherwise the error message and "Movie not found" / "TV show not found" show.
- **Infinite-scroll search results were blurry and built differently** (upstream `search.js`): later pages loaded `w185` posters without `srcset`, in a card structure that differed from the server-rendered one. They now build the same tile as `search.html` (`w342` + `w500`).
- **Buttons ignore the `hidden` attribute** (found 2026-11-23): the base `button { display: inline-flex }` in `form.css` beats the browser's `[hidden] { display: none }`, so the overview "More" toggle showed on desktop. Fixed with `&[hidden] { display: none }` on that button; remember it for any button toggled with `hidden`.
- **Blurry posters** (2026-11-22): tiles loaded TMDB `w185` images stretched to ~230px (worse on 2x screens). Fixed with size-appropriate images + `srcset` (see design decisions).
- **Rating modal taller than the screen** (2026-11-22): modals had no max height, so the rate modal (5 sliders + mode toggle + review) overflowed with no way to scroll. Fixed: viewport cap + internal scroll; bottom sheet on phones.
- **Title page wasted space** (2026-11-22): only the overview/genres sat beside the poster; status, providers, tags, scores and rating were stacked under it. Fixed with the two-column layout.
- **No confirmation before removing a list item** (2026-11-22): one click removed Coco from the Disney list. Fixed with `data-confirm` on remove/untag/revoke forms; Coco restored.
- **No obvious way to add to the watchlist** (2026-11-22): only the status buttons on title pages did it, unlabeled. Fixed: labeled status control ("Your watchlist") and bookmark buttons on poster tiles (`POST /watchlist/toggle`).
- **Home page too short / trending thin** (upstream): only TMDB's top 5 movies + top 5 shows, so e.g. the new Hunger Games film was missing. Replaced by the home dashboard (roadmap #10, done).
- **Secrets could reach logs** (security review): logging `RestClientException` messages would include TMDB URLs with `api_key`. Now only the exception class and status code are logged, in both the HTML and API error handlers.
- **Redirects used `http://` behind Railway's TLS proxy.** Fixed with `server.forward-headers-strategy: framework`.
- **Home/search returned `{"message":"Internal server error"}`** when TMDB rejected the key (upstream: RestClient exceptions weren't handled). Now a readable "TMDB unavailable" page (`TmdbErrorAdvice`).
- **Locked out of admin + home page 500 on first Railway deploy** (2026-11-22). Cause: the Railway variables were pasted with the setup guide's placeholders still in them, so `ADMIN_PASSWORD` became the placeholder text and `TMDB_API_KEY` stored `<your TMDB "API Key">`; upstream only reads `TMDB_API_KEY` on first start, so fixing the variable later did nothing. Fixes: admin password reset via SQL (procedure in [deploy-railway.md](deploy-railway.md#reset-the-admin-password)), env-var TMDB key now always wins and placeholders are refused, setup guide uses obvious `REPLACE_ME_...` values.
- **Railway 502 / crash loop on first deploy:** the app started without `POSTGRES_*` variables and kept trying `localhost:5432`. Fixed by adding the Postgres service and variable references; documented in [deploy-railway.md](deploy-railway.md).
- **`/**` inside a KDoc comment broke compilation:** Kotlin treats `/*` inside a comment as a nested comment opener. Don't write `/api/v1/**` in comments.
