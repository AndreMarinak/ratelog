# Fork roadmap

Goal: a self-hosted, Letterboxd-style tracker for movies and TV that Claude can fill with researched lists.
Base: [golmenero/ratelog](https://github.com/golmenero/ratelog). Conventions: [CLAUDE.md](../CLAUDE.md).

Reserved migration numbers (so parallel work never collides): API tokens `V1000`, quick rating `V1010–1019`,
statuses/watchlist `V1020–1029`, tags `V1030–1039`, diary `V1040–1049`, imports/export `V1050–1059`,
smart lists `V1060–1069`, stats `V1070–1079`, external scores `V1080–1089`, dashboard `V1090–1099`,
lists (official lists and later list features) `V1120–1129` (`V1120` official lists, `V1121` list options),
accounts and roles `V1130–1139`, TV whole-show rating `V1140` (`tv_ratings.show_score`), watchlist entries `V1141`
(`watchlist_entries`, the watchlist independent of the status), saved lists `V1142` (`saved_lists`), title credits `V1143`
(`title_extras.credits_json`), rewatch log `V1144–1145` (`V1144` `rewatches`), official list categories and share links
`V1146` (`official_lists.category`; `V1147` unused), security limits pass `V1148–1149` (`V1148` case-insensitive unique
usernames, created only when no clash exists), rating integrity fixes `V1151–1152` (`V1151` merges duplicate ratings and
adds unique keys on `movie_ratings`, `tv_ratings`, `season_ratings`), private share links `V1153–1154` (`V1153` `list_share_links`),
usage meter `V1155` (`api_usage_daily`), private ratings `V1156` (`is_private` on `movie_ratings` and `tv_ratings`),
profile pictures `V1157` (`user_avatars`). Next free: `V1158`.

## Build now (in suggested order)

- [x] **1. API for Claude**: token auth (`/settings/api`), lists CRUD, add titles by TMDB id or by title + year with strict matching. See [docs/api.md](api.md). No MCP connector.
- [x] **2. Optional quick rating**: one 0–10 score as an alternative to the 5 category sliders. Rankings must handle both kinds. API: `/api/v1/ratings` ([docs/api.md](api.md#ratings)).
- [x] **3. Watchlist and statuses**: Want to watch, Watching, Watched, Dropped on every title; `/watchlist` page; rating auto-sets Watched. API: `/api/v1/statuses`. Simplified in the UI by #16.
- [x] **4. Custom tags and categories**: user-defined tags with colors on title pages, `/tags` management, tag filter on Top pages, tags during list import. API: `/api/v1/tags`.
- [ ] **5. Watch diary and history**: log each watch with a date, including rewatches. Timeline/history page.
- [ ] **6. CSV export and more imports**: full export, plus imports from IMDb (ratings/watchlist CSV), Trakt, and a generic CSV format (title, year, tmdb_id, rating, status, date, tags, list).
- [ ] **7. Smart lists**: lists that fill themselves from rules (e.g. "Sci-fi rated 8+", "Watched in 2026", tag = X).
- [ ] **8. Stats page**: hours watched, watches per month, rating distribution, top genres and tags, streaks.
  **Mostly covered (2026-11-23, #31):** `/stats` per year. Still open: tags, streaks (needs the diary, #5), TV hours.
- [x] **9. External scores and trailers on title pages**: TMDB score, runtime and click-to-load trailers from TMDB; IMDb / Rotten Tomatoes / Metacritic / Letterboxd scores via MDBList (optional `MDBLIST_API_KEY`), cached in `title_extras`. Also `GET /api/v1/titles/{type}/{tmdbId}`.
- [x] **10. Home dashboard + Lists tab + Browse**: scrollable rows (Continue watching, Up next, Recently rated, Your lists, Trending movies/TV, In theaters, Coming soon, Popular TV; Popular TV moved to Discover in 29) with one-click watchlist bookmarks; Lists tab (`/lists`: mine, people I follow, other public lists); sticky header search (`/` shortcut) and "Ratelog" wordmark; `/browse` with the Letterboxd-style "Browse by" bar (also on the home page). API: `/api/v1/home`, `/api/v1/browse`.
- [ ] **11. Finish the series** (home row): for movies you've watched/rated that belong to a TMDB collection (e.g. Toy Story),
  show the entries you haven't seen yet, in release order ("You've seen Toy Story and Toy Story 2 -> next: Toy Story 3").
  Optional TV counterpart: "New season of a show you've watched".
  **Partly covered (2026-11-23, #17):** every movie page in a collection shows the whole series with your Seen marks and
  "You've seen 2 of 5 · Next: Toy Story 3". Still open: the home row that gathers series you've started.
- [x] **12. List progress**: on `/list/{id}` (yours or someone's public list) each poster shows its rank, your status and your score;
  "You've seen 9 of 25" with a bar; All · Not seen · Seen tabs (`?show=unseen|seen`, ranks never renumber); "Add the N unseen to my watchlist"
  (only titles with no status). "9/25 seen" on `/lists` cards, a back link above the title. API: `status`/`score`/`seen` per item and
  `progress` on `GET /api/v1/lists/{id}` ([docs/api.md](api.md#list-progress)).
- [ ] **13. Poster hover card**: hovering (or long-pressing on phones) a poster anywhere shows a small card with the year, basic
  scores (TMDB / IMDb, your rating) and quick actions: add to watchlist, add to a list. Requested 2026-11-23. First step done in #16:
  every poster has Seen and Watchlist toggles (always visible on touch); #18 added your rating, ★ and Add to list on every poster.
- [x] **14. Discover** (was Browse): `/discover` with category rows (Popular now + genres, movies and TV) when no filter is set,
  the poster grid otherwise, and a "Hide titles I've seen" switch that is on by default. `/browse` redirects; API alias `/api/v1/discover`.
  No migration needed (`V1100–1109` stay reserved for browse/discover). Requested 2026-11-23.
- [x] **15. Official lists** (Letterboxd-style): admins mark any list official (switch under the list title, or `isOfficial`
  in the API); public official lists are shown to every account in an "Official lists" row at the top of the Lists tab,
  a row on the Discover landing right after Popular now, and `/lists/official`, each with the viewer's own "9/25 seen".
  API: `isOfficial` on lists, `GET /api/v1/lists/official`, any token can read a public official list ([docs/api.md](api.md#official-lists)).
  Table `official_lists` (`V1120`). Requested 2026-11-23 for the admin's 26 researched lists. Since 2026-11-23 (later request) an
  official list can be private = **hidden** ("Official · Hidden", its owner's only) until made public; marking never changes visibility.
- [x] **16. Seen and Watchlist, Letterboxd-simple** (requested 2026-11-23): title pages have four equal toggles (Seen, Watchlist,
  Rate, Add to list; shows add a small Watching / Dropped control); the follow bell only where it does something; "Rate it?" after
  Seen on unrated movies (optional). Poster tiles everywhere get a Seen eye beside the bookmark. `/watchlist` tabs read To watch ·
  Watching · Seen · Dropped, with Seen / Watching / Remove (Undo) on every tile. Lists get "Mark what you've seen" tick-off mode.
  "Upcoming · Dec 18" badges on tiles and title pages. Rating a show's season makes it Watching, Watched once every aired season
  is rated. All in place, no reloads. No migration (data model and API unchanged).
- [x] **17. In your lists** (requested 2026-11-23): the title page's add-to-list sheet ticks the lists that already have the
  title ("In 2 of your lists", its place as "#3"), lists with it first; a tap adds it or takes it out (removing asks first,
  naming its rank) and the sheet stays open. The title page button reads "In 2 lists" once it's in any. "New list" moved to
  the top of the sheet. All in place. API: `inLists` on `GET /api/v1/titles/{type}/{tmdbId}` ([docs/api.md](api.md#title-details-scores-and-trailers)).
  No migration.
- [x] **18. Series and "More like this" on title pages** (requested 2026-11-23): movies in a TMDB collection get "Part of the Toy
  Story Collection" (every entry in release order, "You're here", your Seen marks, "You've seen 2 of 5 · Next: Toy Story 3"); movies
  and shows get "More like this" (TMDB recommendations, seen titles hidden). Loaded lazily under the page, TMDB cached (a day; a week
  for collections), quick actions in place. API: `GET /api/v1/titles/{type}/{tmdbId}/recommendations`
  ([docs/api.md](api.md#recommendations)). No migration.
- [x] **19. List order**: every list has an editable order. Owners get "Edit order" on `/list/{id}` (`?reorder=1`): the list becomes thin
  rows (grip, rank, poster, title) to drag up or down (mouse anywhere on the row, touch by the grip, auto-scroll at the edges),
  or type a new number, or use top / up / down / bottom; every move saves in place
  with a toast, and the forms work without JS. A "Numbered list" setting (create / edit list modals, default on) shows ranks;
  plain lists are collections without numbers. Everyone gets a "Sort" menu (list order, reverse, title, newest / oldest release,
  your rating, recently added) that never changes the saved order. API: `numbered` on lists, `position` when adding items,
  `PATCH /api/v1/lists/{id}/items/{type}/{tmdbId}` and `PUT /api/v1/lists/{id}/order` ([docs/api.md](api.md#list-order)).
  Table `custom_list_options` (`V1121`). Requested 2026-11-23 ("are lists able to have some more order?").
- [x] **20. Rate and add to list from every poster** (requested 2026-11-23): every poster (home, Discover, search, lists, the
  Ratings tab, the watchlist, title pages) gets Add to list and a ★ in its bottom-right corner, beside the bookmark and eye. ★ on a
  movie opens a 1-10 quick-rating picker (popover / phone bottom sheet) that saves in place; once rated the poster always shows
  "★ 8.5" and the picker edits it (a detailed rating opens the title page's edit modal instead, never flattened); shows go to
  their seasons. Add to list opens the title page's sheet in place. "Rate it?" after Seen on any poster and in tick-off mode
  (optional, can be turned off). Ratings tab: a "To rate" view of titles seen but not rated (`/ratings/unrated`). Watchlist
  buttons line up the same way on every tile (Watching stays for shows). No migration; no API change.
- [x] **21. Manager role** (requested 2026-11-23): a user who can also add plain user accounts (`/accounts/new`, "Add account" in
  the header and the phone menu). Admins give or take the role in the admin page. No migration needed (`V1130–1139` reserved for
  accounts and roles). `GET /api/v1/me` reports `MANAGER`.
- [x] **Security hardening** (2026-11-23): role, deletion and password changes apply to open sessions; sign-in throttling;
  8-character minimum for new passwords; request rate limit (`429`); Letterboxd import limits (2 MB, 10,000 rows, background);
  Secure / SameSite cookies, trusted proxy headers only, CSP and other browser headers; masked TMDB key in the admin page;
  same-site-only redirects; no secrets in logs; non-root container; patched Tomcat, pgjdbc, Jackson, Logback, Thymeleaf,
  Hibernate Validator. Details in [decisions/security-and-limits.md](decisions/security-and-limits.md#security-hardening-2026-11-23).
- [x] **22. Back links on title pages** (requested 2026-11-23): movie and TV pages show "← Discover" / "← Search results" /
  "← Best Disney Movies" / "← Watchlist"... above the title, back to the page you opened it from with its URL and scroll as you
  left them. Title-to-title taps keep the first page as the target (no growing trail), plus one step to the title right before
  ("← Discover › Toy Story 3"). Opened directly: "← Home". Works without JS (from the Referer). No migration, no API change.
- [x] **23. Suggested for this list** (requested 2026-11-23, "like Spotify's Recommended songs under a playlist"): your own
  list pages get a lazy "Suggested for this list" row under the list: poster tiles from the TMDB recommendations of up to 10 of
  the list's titles (scored by how many recommend each and how high, weighted by TMDB popularity and rating), a franchise's
  missing entries first, the list's own movie / show mix, titles already in it left out. "+ Add" saves in place (the tile turns
  "Added", the list grows with the new rank, toast), "More suggestions" gives a new batch *(since 2026-12-07: "More" opens
  them as Discover's grid in place, `?suggest=all`, with "Load more" at the bottom)*, "Not interested" hides one for the
  session. Not on other people's lists, empty lists, Edit order or tick-off. API: `GET /api/v1/lists/{id}/suggestions`
  ([docs/api.md](api.md#list-suggestions)). No migration.
- [x] **26. Community People and clear Follow buttons** (requested 2026-11-23): Community lists every other account (A-Z, initial,
  rating count, profile link) with a Follow button, beside the Activity feed (People first on phones); "Following 2 of 5".
  Follow buttons on Community and profiles are labelled: "+ Follow" / "✓ Following" (reads "Unfollow" on hover; touch screens
  ask before unfollowing), same size in every state, in place, and they post the state they show (`POST /user/follow/set`).
  User search is case-insensitive. Admins are listed like everyone else. No migration, no API change.
- [x] **29. Home vs Discover; Recommended for you** (decided 2026-11-23: keep trending / in theaters / coming soon on top of
  Home, "Recommended for you on discover is good", no "Because you watched X", "recommended for you is based on rating"): one
  lazy "Recommended for you" row on Home (movies + TV, after Up next) and Discover (the Movies / TV mode, after Popular now),
  from TMDB recommendations of your titles rated 8+ (else your best-rated; up to 5, merged round-robin), never anything you've
  rated or given a status. Classics and Popular TV left Home; Classics is a Discover Movies row (TV's Popular now already is
  Popular TV). API: `GET /api/v1/recommendations` ([docs/api.md](api.md#recommended-for-you)). No migration. Details in
  [decisions/home-and-discover.md](decisions/home-and-discover.md#home-vs-discover-recommended-for-you-2026-11-23).
- [x] **30. Ratings load as you scroll** (requested 2026-11-23, "can we just have it load more as u scroll?"): the Movies and TV
  rankings show 30, then the next 30 as you near the end (ranks continue, filters apply to every page, "That's all 45" at the
  end), with a "Show more" link as the fallback (works without JS). No history entry per page; a reload or Back shows what you
  had loaded. The count select is gone. The To rate tabs also switch in place now. No migration, no API change.
- [x] **34. Discover: several streaming services, Year menu fixes** (requested 2026-11-24): the Service menu is multi-select
  (`provider=8|15|1899`, OR'ed; old single-id links keep working) and opens on Netflix, Prime Video, Disney+, HBO Max, Hulu,
  Apple TV+, Peacock and Paramount+ with logos, then "Show all services" with a search box; the chip reads "Netflix + 2".
  The Year menu gets "This year" / "Last year" and stays open on a decade's years after picking the decade. No migration;
  API: `providers` in `filters`. See [decisions/home-and-discover.md](decisions/home-and-discover.md#discover-several-streaming-services-the-year-menu-stays-open-on-a-decade-2026-11-24).
- [x] **31. Stats: your year in movies** (picked 2026-11-23 from the later-features list: "go with the stats"): `/stats`
  (profile, phone menu sheet, desktop header icon) for your own ratings, with a year switcher (this year, earlier years with
  data, All time; it switches in place and replaces the URL). Movies, TV shows (and seasons rated), ratings, average score,
  hours watched (movies only, from the cached runtimes, looked up in the background: "based on N of M movies" until
  complete), a 1-10 rating distribution, month by month (year by year for All time) split into movies and TV, top genres
  with your average (plus most generous / harshest genre), release decades, your 10 highest rated as posters, and an empty
  state. API: `GET /api/v1/stats?year=YYYY|all` ([docs/api.md](api.md#stats)). No migration. Follow-ups: other people's
  stats, TV hours (episode counts), tags, streaks. Details in
  [decisions/stats.md](decisions/stats.md#stats-your-year-in-movies-2026-11-23).
- [x] **32. Rewatch: seen titles on the watchlist** (requested 2026-11-24: "on movies I've already seen I should still be able
  to add it to the general watchlist"): the watchlist is its own table (`watchlist_entries`, migration `V1141`; Want to watch
  rows moved over), independent of the status, so a Watched or rated movie or show can be on it and stays seen everywhere.
  The bookmark shows on seen and rated posters and the title page's Watchlist no longer asks; To watch tags them "Rewatch"
  (only Remove, which keeps them seen); Home "Up next" includes them. Seeing an unseen watchlist title still takes it off;
  rating a rewatch doesn't. API: `onWatchlist` on statuses, list items, Home, Discover and recommendations, plus
  `PUT/DELETE /api/v1/watchlist/{type}/{tmdbId}` ([docs/api.md](api.md#watchlist)); `/api/v1/statuses` stays compatible.
  Details in [decisions/watchlist-and-seen.md](decisions/watchlist-and-seen.md#rewatch-the-watchlist-is-independent-of-seen-2026-11-24).
- [x] **33. Saved lists** (requested 2026-11-24: "being able to favorite an official list and that pins it to front of official
  lists and then when I go to add that movie to list that one shows up but I can't check or uncheck bc its official"; the
  user will say whether they like it): a Save / Saved toggle on official list pages and cards (in place). Saved lists come first
  in every Official lists section (Lists tab, `/lists/official`, Discover, still by Movies / TV) and show under My lists and the
  home "Your lists" row with your progress. Title pages show every public official list with the title as chips ("#12 in IMDb
  Top 250", saved ones first and highlighted, three then "+N more"); the add-to-list sheet stays your own lists plus one
  read-only "Also in your saved lists" line. Hidden or un-marked lists keep the save but are shown nowhere. API:
  `PUT` / `DELETE /api/v1/lists/{id}/saved`, `GET /api/v1/lists/saved`, `officialLists` on title details
  ([docs/api.md](api.md#saved-lists)). Migration `V1142`. Details in
  [decisions/official-and-saved-lists.md](decisions/official-and-saved-lists.md#saved-lists-save-an-official-list-and-it-comes-first-2026-11-24).
- [x] **35. Credits on title pages** (asked 2026-11-24, "is there more data we can get, director? Cast?"): director / writers,
  the top 10 cast with photos and characters, the US age rating and the tagline, from the same TMDB extras request (cached in
  `title_extras.credits_json`, migration `V1143`). Laptop: Details and Cast cards under the action panel (user's idea); tablet
  and phone: a "Directed by · Written by" line, a sideways cast row and a collapsed "More details". Names link to person pages
  only behind `ratelog.features.people`. API: `credits` on `GET /api/v1/titles/{type}/{tmdbId}`.
  Details in [decisions/people-and-credits.md](decisions/people-and-credits.md#credits-on-title-pages-director-writers-cast-age-rating-tagline-2026-11-24).
- [x] **36. People: person pages and People in search** (asked 2026-11-24: "am I able to click on a name like tom hanks and
  see his movies by search"): `/person/{id}` with photo, known for, dates, a short bio (More), and the filmography as poster
  tiles with quick actions: department tabs (Acting, Directing, ...), All / Movies / TV, Newest / Most popular, applied in
  place. Search shows a People row above the titles (Any type), and a Year box next to Any / Movies / TV. One cached TMDB
  request per person. API: `GET /api/v1/people/{id}`, `people=true` on `GET /api/v1/search`
  ([docs/api.md](api.md#people)). No migration. Title-page credits link here (flag `ratelog.features.people`, on). Details in
  [decisions/people-and-credits.md](decisions/people-and-credits.md#people-person-pages-and-people-in-search-2026-11-24).
- [x] **37. Rewatch log: "Watched again"** (requested 2026-11-24: the To watch "Rewatch" tag "isn't clickable, maybe if I've
  seen it already it should be a watched again button?", "how should it work with stats? maybe some ability to mark a movie
  as rewatched?", and logging must not take "two clicks to add to watchlist then click watched again"). One row per rewatch
  (`rewatches`, migration `V1144`); the watch count is 1 + rewatches while the title is seen (un-seeing keeps the rows, not
  counted). On a seen title the Seen button opens a menu (user: "click the same button instead of another one"): Watched
  again (in place, toast with Undo and "Update your rating?"), then Mark as not seen (or, rated, why it stays seen); "Seen 2×
  · last Nov 24, 2026" under the toggles. The poster "⋯" chooser does the same on seen titles. The watchlist's dead tag is a
  Watched again button that also takes the title off the watchlist (Undo). Stats: a rewatch counts in its period ("112 titles
  · 9 rewatches", hours per rewatch, watches per month, All time's Most rewatched). API: `POST /api/v1/rewatches/{type}/{tmdbId}`,
  `DELETE /api/v1/rewatches/{id}`, `watchCount` / `lastWatchedAt` on statuses and title details, stats totals
  ([docs/api.md](api.md#rewatches)). Details in
  [decisions/watchlist-and-seen.md](decisions/watchlist-and-seen.md#rewatch-log-watched-again-2026-11-24) and
  [decisions/stats.md](decisions/stats.md#rewatches-in-stats-2026-11-24).
- [x] **38. Surprise me** (requested 2026-12-06: "I like the random thing, can be in the watchlist or within a list too. If I do
  it within a list should match the filter of if I'm clicking on all, seen, unseen."): a shuffle button on every list page
  (toolbar) and the Watchlist (title row) picks one title at random from the current tab (All / Not seen / Seen; the
  watchlist's status tab and Movies / TV), drawn on the server from the whole filtered set. A sheet shows the poster, title,
  year and runtime or seasons, with Pick again (never the same title twice in a row) and Open (one Back returns to the tab).
  Endpoints `GET /list/{id}/surprise`, `GET /watchlist/surprise` (web only, no API). No migration. Details in
  [decisions/lists.md](decisions/lists.md#surprise-me-2026-12-06).

- [x] **39. Official list categories** (approved by the user 2026-12-06: sort the official lists "so the page isn't crammed" and
  make the "… Movies in Order" lists official under their own category): `/lists/official` has tabs (All · Best of all time ·
  Genres · People · Series in order · TV, empty ones hidden; in place, the URL replaced). All is one row per category with your
  saved lists first in a "Saved" row; a tab is a grid. The category is stored on the official mark (`official_lists.category`,
  migration `V1146`) when an admin picks one ("Make official" asks, "Category…" in the list's "⋯" menu), else it comes from
  the name (one rule, `OfficialCategoryRule`). Discover's Official row leaves series out and a "Movie series in order" row
  follows it; the Lists tab's row leaves them out with a "Movie series in order · N lists" line to the Series tab. API:
  `officialCategory` on `PATCH` / `POST /api/v1/lists`, `category` on official lists ([docs/api.md](api.md#official-lists)).
  Details in [decisions/official-and-saved-lists.md](decisions/official-and-saved-lists.md#official-list-categories-2026-12-06).
  Since 2026-12-07 the All tab also has a **Sections | Grid** switch (`?view=grid`): every official list in one grid, saved first (user: "I do want a see all where it's not just in those categories so I can easily scroll through").
- [x] **40. Share links for official lists** (asked by the user 2026-12-06: "they can see the movies in list but if clicked on
  it would have to be logged in", without using API quota): `/lists/official` and every official, public list's page open
  without login, read-only (the list's name, size and posters with rank, title and year; the site's name and "Log in" instead
  of the nav). Every title goes to the login page, which comes back to the list. Visitors cost no API quota: stored data only,
  posters from the image CDN as you scroll. A **Share** button (share sheet on phones, "Link copied" elsewhere) on both pages,
  signed in or out, and link previews (Open Graph tags, a 1200x630 poster image `GET /list/{id}/preview.png`). One rule,
  `ListSharePolicy` (official and public), ready for personal lists later (a per-list switch, not built). No migration.
  Details in
  [decisions/official-and-saved-lists.md](decisions/official-and-saved-lists.md#share-links-official-lists-open-without-logging-in-2026-12-06)
  and [decisions/security-and-limits.md](decisions/security-and-limits.md#public-share-pages-2026-12-06).
- [x] **41. Share links for your own lists** (asked by the user 2026-12-07: "share a link of my private list to someone (who
  doesn't have an account)", "the turn off and new link too", "'A list by andre' ... Not rating or seen marks"): the owner's
  Share button (same spot as official lists) makes a secret `/s/{token}` link and shares or copies it; the list's "⋯" menu
  shows "Link sharing: On" with New link / Turn off (in place). Visitors get the read-only list page with "A list by ..."
  (stored data only, titles go to the login page and back), a link preview, and a "turned off or doesn't exist" 404 for a
  dead link; the list stays private everywhere else. API: `shareLink`, `POST` / `DELETE /api/v1/lists/{id}/share-link`.
  Migration `V1153` (`list_share_links`). Details in
  [decisions/official-and-saved-lists.md](decisions/official-and-saved-lists.md#share-links-for-your-own-lists-secret-links-2026-12-07)
  and [decisions/security-and-limits.md](decisions/security-and-limits.md#private-share-links-2026-12-07).
- [x] **42. What fits tonight** (user, 2026-12-06: filter and sort the Watchlist so it answers "what can I watch tonight?"): a
  compact Length · Genre · Year · Sort bar under the Watchlist tabs (Discover's menus, in place, the URL replaced, kept by
  reload, Back and the other tabs; Reset and "12 titles" once anything is set). Length is runtime for movies (Under 90 min /
  Under 2 hours / 2 hours+) and episode length for shows (Under 30 min / Under 1 hour / 1 hour+); sorts: Date added, Shortest
  first, Highest rated (TMDB), Newest / Oldest release, Title A-Z. Stored data only: missing lengths are looked up in the
  background (Stats' runtime filler) and the page says how many are missing. Surprise me picks only from the filtered titles.
  Web only (the API's statuses list is unchanged). No migration. Details in
  [decisions/watchlist-and-seen.md](decisions/watchlist-and-seen.md#what-fits-tonight-filter-and-sort-the-watchlist-2026-12-06).

- [x] **43. Poster ladder** (asked by the user 2026-12-07: "I go to add it to watchlist or to a list and then it's already
  added to one of those. How can I know that before clicking?"): every poster has one badge spot showing the highest of
  ★ score › eye (seen) › ☰ (on your watchlist or in any of your own lists) › nothing; the ☰'s label says where ("On your
  watchlist and in 1 list"). On every signed-in tile (Home, Discover, search, person pages, title rows, suggestions,
  Recommended, other people's lists), not on the Watchlist page, your own list's page or Home's Up next row. Updates in place
  from the poster, the "⋯" chooser and the list sheet. One lazy list-count query per page, no migration. Official lists you saved count as
  your own lists (user 2026-12-07); ☰ is hidden on a saved list's page too. Details in
  [decisions/posters-and-tiles.md](decisions/posters-and-tiles.md#the-poster-ladder-one-badge-spot-for-score-seen-saved-2026-12-07).
- [x] **44. Search boxes for lists** (asked by the user 2026-12-13: "add a searchbar for lists 2 dfifereent ways. If im
  looking through all offical lists, I want serach bar to narrow down the offical lists. I also want one within a list
  too, apply to offical and non offical"): a box on `/lists/official` that narrows which official lists are shown by
  name, and one on `/list/{id}` - official lists and your own alike, and on public share views since 2026-12-13 ("filtering
  wahts on that list") - that narrows the titles in the list. Narrows as you
  type in the browser, says "No list matches." / "Nothing in this list matches." when nothing does, and the ✕ or Escape
  puts everything back. Same box as the browse bar's "Find a service"; no migration, no new endpoint. Details in
  [decisions/lists.md](decisions/lists.md#two-search-boxes-one-for-the-lists-one-inside-a-list-2026-12-13).
- [x] **45. Profile pictures** (asked by the user 2026-12-19: "I want to be able to upload profile pictures, limit photo size
  or we auto size it down is better"): tap your picture (or initial) on your profile to choose a photo or remove it. Any
  photo works: the browser shrinks it to 512 px before upload (iPhone HEIC included) and the server stores its own 256 px
  square JPEG (EXIF and GPS stripped), in Postgres (`user_avatars`, migration `V1157`). Shown on profiles, Community
  (People and Activity), the people search, Admin > Users and the header (laptop link, phone menu); initials otherwise. API:
  `avatarUrl` on `GET /api/v1/me`, `PUT` / `GET` / `DELETE /api/v1/me/avatar`. Details in
  [decisions/community-and-accounts.md](decisions/community-and-accounts.md#profile-pictures-2026-12-19).
  - [x] **On share links** (user, 2026-12-20: "I want to be able to see prof picture of person on shared list even if im
    not logged in"): a secret link `/s/{token}` shows the owner's picture (or initial) before "A list by andre", signed out
    too, through the link's own `/s/{token}/avatar` (only while the link is on; `/avatar/{id}` stays signed-in only).
    Official lists' shared pages still name no owner. No migration. Details in
    [decisions/community-and-accounts.md](decisions/community-and-accounts.md#the-owners-picture-on-a-share-link-2026-12-20).
- [x] **46. Private ratings** (asked by the user 2026-12-19: "Allow checkbox for rating to be private"): a **Private** box
  where you rate (the movie modal, quick and detailed; the season and whole-show modals; the poster ★ picker), unticked by
  default. A private rating still counts everywhere for you (your ★ on posters, Stats, For you, list progress, Seen) with a
  small lock on it, and no one else sees it: not in followers' Activity, not on your profile as others see it, not in People
  counts, not through the API. The feed is read live, so flipping it hides or shows it at once; on a rated title the
  picker's box flips it right away. One flag per title (a show's covers every season). API: `isPrivate` on rating reads
  and PUTs, `PATCH /api/v1/ratings/{movie|tv}/{tmdbId}`. Migration `V1156`. Details and the audit of every place a rating
  reaches another account in [decisions/ratings.md](decisions/ratings.md#private-ratings-2026-12-19).
- [x] **47. Live search while typing** (asked by the user 2026-12-27: "I'd imagine we can't have a thing that shows search
  results as I type letters right?", "wouldn't we hit our limits?"): the header search shows up to 8 movies, shows and
  people as you type (poster, title, type, year); a row opens its page, Enter still opens the full results. Asks after a
  300 ms pause from 2 letters, cancels stale requests, remembers answers in the browser (no server-side
  cache: the user would rather spend requests than Railway memory), and a busy TMDB budget
  answers at once without the busy page. Details in
  [decisions/home-and-discover.md](decisions/home-and-discover.md#live-search-while-typing-2026-12-27).
- [x] **48. Admin > Users** (asked by the user 2026-12-28: "have user settings be under its own button users, with search
  bar and pagination for users"; "user settings under admin should also allow changing users photo"): accounts moved from
  Configuration to their own Users tab with a search by name or email, 20 a page (database paging), the search and page
  kept in the URL and after every action, and an admin can change or remove an account's picture. No migration. Details in
  [decisions/community-and-accounts.md](decisions/community-and-accounts.md#admin--users-its-own-tab-a-search-and-pages-2026-12-28).

## Fixes and housekeeping done

- [x] **Speed pass** (approved 2026-12-07, after a private speed review): Watchlist batch queries (a fixed handful instead of
  about nine per title), gzip and year-long caching of static files through content-hashed URLs, lazy posters on lists and
  rankings, and separate per-account TMDB slots for lazy rows. Decisions in [platform-and-deploy](decisions/platform-and-deploy.md)
  and [security-and-limits](decisions/security-and-limits.md).
- [x] **Usage meter** (user, 2026-12-07): Admin > Usage shows TMDB and MDBList calls per UTC day (`usage/`, migration `V1155`). Decision in
  [api-and-external-data](decisions/api-and-external-data.md).
- [x] **API token safety pass** (approved 2026-12-07, after a private review): a new password (own change or admin reset)
  revokes the account's API tokens, and admins can revoke all of an account's tokens from Admin > Users; the AI guide
  opens with safety rules (API text is data, the token goes only to `/api/v1`, ask before deletes or bulk changes), also
  in `GET /api/v1/me` `rules`; API request bodies are capped at 1 MB (`413 body_too_large`); an official list's owner can't
  rename it (admins can, "Rename" in the "⋯" menu; un-marking lifts the lock); creating a token asks for the account
  password (under the sign-in throttle).
  Details in [decisions/security-and-limits.md](decisions/security-and-limits.md#api-token-safety-2026-12-07).
- [x] **Limits pass** (approved 2026-12-06): one TMDB budget for the app (40/s, a 5 s wait then a "busy" page / `503 tmdb_busy`,
  at most 3 TMDB-using requests per account), no TMDB call inside a database transaction, search pages cached 10 minutes,
  a 5 s database connection wait; sign-in lock per account and address with a username-wide ceiling that known devices
  skip, one sign-in at a time per username, a configurable client address strategy (`GET /api/v1/me/connection` to check
  Railway once); API rate limits per account; admins mark only lists they can read; fixed API error messages; `watchedAt`
  from 1870; `tools/export-account.py` https only; case-insensitive unique usernames (`V1148`); at most 1,000 titles per list.
  Details in [decisions/security-and-limits.md](decisions/security-and-limits.md#limits-pass-2026-12-06).
  Proposed next (not built): API token scopes / expiry, revoking remember-me cookies, removing `'unsafe-inline'` from scripts.
- [x] **API guide for AI assistants** (asked 2026-11-24, "make a documentation page under the key thing so someone could copy and paste it into Claude or chat or whatnot"):
  `/settings/api` has a copy-paste guide box (Copy, Download .md) and `GET /settings/api/guide.md`; text in `src/main/resources/api-guide.md`.
- [x] **Person pages: "Show appearances as himself / herself"** (user's choice 2026-11-24: hidden by default, with a switch):
  talk-show, award-show and "Self" credits come back with a switch under the tabs (count, pronoun by TMDB gender, in place,
  `appearances=1`); `GET /api/v1/people/{id}?appearances=true`. [people-and-credits.md](decisions/people-and-credits.md#show-appearances-as-himself--herself-2026-11-24).
- [x] **Search Year menu** (asked 2026-11-24, "can the year under search allow you to type but also still [have the] same
  style of like 2020s"): Discover's Year menu on search results (Any year, This year, Last year, decades, a decade's years)
  with a "Type a year" box; a decade is filtered on our side (up to 5 TMDB pages per results page, TMDB's first 400 titles
  per type). The type select and the menu apply in place. [people-and-credits.md](decisions/people-and-credits.md#search-year-menu-2026-11-24).
- [x] **Account backup** (asked 2026-11-24, "make a copy of all my data so far and keep it git ignored in repo"):
  `tools/export-account.py` saves an account's ratings, statuses, lists, saved lists, tags and stats through the API into
  git-ignored `backups/`. No server change. How to run it: [deploy-railway.md](deploy-railway.md#back-up-an-account).
- [x] **iPhone poster corners, one mark per poster, cast photos link, list delete lands on Lists, saved lists out of My lists**
  (asked 2026-11-24): the "⋯" sat 12px in from the corner in Safari only (overlay `width: 100%` now); a rated poster shows only
  "★ 7.0", the eye only when seen and unrated; the whole cast entry opens the person page; deleting a list goes to `/lists`
  ("List deleted.") instead of your profile; saved official lists stay in the Official rows only. No migration, no API change.
  Details in [decisions/posters-and-tiles.md](decisions/posters-and-tiles.md#a-rated-poster-shows-only-its-score-safari-corner-fix-2026-11-24)
  and [decisions/navigation-and-reloads.md](decisions/navigation-and-reloads.md#where-actions-land-audit-2026-11-24).
- [x] **Movie ratings save in place** (asked 2026-11-24, "also does editing the rating when clicked on movie cause a refresh?"): the movie page's Rate modal
  (quick / detailed, create / edit) and the delete confirmation no longer reload the page; toast, "Your rating" and the action
  panel update in place, like the TV seasons. No migration, no API change.
- [x] **Watchlist opens on Movies; Discover's Official lists follow Movies / TV** (requested 2026-11-23, "watchlist tab should
  default to movies like everything else"; TV mode shows "only lists with TV"): `/watchlist` lands on Movies with a Movies | TV
  switch (no All; a bare Watching link opens on TV), and Discover's Official lists row only shows lists with a movie (Movies) or
  a show (TV), no row when none. No migration, no API change.

- [x] **MDBList key on Admin → Configuration** (requested 2026-11-23): paste the scores key like the TMDB key (masked, works at
  once, wins over `MDBLIST_API_KEY`). See [decisions/api-and-external-data.md](decisions/api-and-external-data.md).
- [x] **24. "All seen" in list tick-off mode** (requested 2026-11-23): one tap (after a confirmation) marks every unseen,
  released title in the list as seen, with the same rules as the poster eye. No migration.
  Cancel beside Done (requested and built 2026-12-28) puts the session's changes back.
- [x] **25. Poster actions that don't cover the poster** (requested 2026-11-23, "these buttons cover a lot of the tiles"): at
  rest a poster only shows the Seen eye (when seen) and "★ 8.5" (when rated), small, bottom right. Phones and tablets get one
  "⋯" button per poster that opens a chooser (Watchlist, Seen, Rate, Add to list; a bottom sheet on phones); with a mouse the
  four quick buttons appear on hover / keyboard focus. The Seen green is a quiet sage everywhere. No server change.
- [x] **27. Compact list header** (requested 2026-11-23, "there's a lot here and it takes up a lot of space and looks
  messy/unorganized w all the buttons"): the list page's title gets one "⋯" List actions menu (Add N unseen to watchlist, Edit
  order, Edit list, Make / Remove official, Delete list), a small meta line (Official, Public, "You've seen 3 of 14" + slim bar),
  and one toolbar row (All / Not seen / Seen, Sort, Mark what you've seen). Header 301 → 169px at 1440, 483 → 227px on phones.
  The bulk watchlist add now saves in place with a toast. No migration, no server change.
- [x] **28. TV: rate a show as a whole; season ratings save in place** (requested 2026-11-23: "on a tv show rating when im
  rating mult seasons it reloads the page after each rating", "I should be able to rate show as a whole and then if u rate any
  season at all then the overall rating becomes the average"). Rating, editing and deleting a season no longer reloads the TV
  page (modal closes, toast, seasons and panel update). A show can get one whole-show score (TV page "Rate" / "Whole show"
  card, or a poster's ★ / "⋯"); once any season is rated the show's score is their average and the whole-show score is kept
  unused (it comes back if every season rating is deleted). Rated means seen (a whole-show score marks it Watched). Everywhere
  a show's score shows follows the rule. API: `PUT` / `DELETE /api/v1/ratings/tv/{tmdbId}`, `scoreSource` and `showScore` on
  `TvRating`. Migration `V1140`. Details in [decisions/ratings.md](decisions/ratings.md#tv-rate-a-show-as-a-whole-or-by-season-seasons-save-in-place-2026-11-23).
- Railway deploy (`railway.toml`, `docs/deploy-railway.md`), `ADMIN_PASSWORD` bootstrap, `TMDB_API_KEY` env var always wins, readable TMDB error page, https redirects behind the proxy.
- Removed upstream's Buy Me a Coffee button/script; AGPL source link points to this fork; brighter home posters.
- Sharper images everywhere (size-matched TMDB images + 2x `srcset`); Home is the leftmost tab on the phone's bottom bar.
- 2026-11-23 batch: one Ratings tab (Movies | TV Shows switch), Browse renamed Discover, title page redesign (desktop three columns,
  phone action bar), small actions save in place (no reload), Classics home row, tags hidden behind a feature flag, compact
  Discover bar on phones, no white overscroll. Details in [design-decisions.md](design-decisions.md) (index of `docs/decisions/`).
- 2026-11-23 small fixes: Ratings filters apply on change with an ✕ per filter (in place, URL + Back), no full-screen loader
  (a thin top bar after 400 ms), a Rotten Tomatoes search link next to IMDb's on title pages, hidden (private) official lists.
  No migration.
- 2026-11-23 smoother phone navigation: filters replace, navigation pushes (one Back leaves Ratings, a list, Discover or the
  watchlist); Discover's filters, the list Sort menu and the watchlist tabs apply in place; coming back to Discover's grid or
  search results brings back the pages you had loaded and the scroll position. No migration, no server change.

Gap research against Letterboxd, the TV trackers and the discovery apps (ranked): [competitor-gaps.md](competitor-gaps.md).

## Later (todo)

- [ ] Release calendar (upcoming episodes and releases for followed titles, plus an iCal feed)
- [ ] **Spring Boot 4 migration** (Spring Framework 7, Spring Security 7, Jackson 3): Boot 3.5's free support ended 2026-06-30,
  and newer Spring fixes ship only in Boot 4. Target 4.1.x or 4.2.x (4.0's free support ends 2026-12-31). Then drop the
  version overrides in `pom.xml` ([decisions/security-and-limits.md](decisions/security-and-limits.md), "Pinned dependency versions").
- [ ] **Strict CSP:** move the inline `<script>` blocks and `on*=` handlers into the static `.js` files, then drop
  `'unsafe-inline'` from `script-src` (`security/SecurityHeaders.kt`).
- [ ] Dependabot or Renovate for Maven and the Docker images, so patch releases arrive as pull requests.
- [ ] Send the TMDB key as a header (v4 "API Read Access Token" as `Authorization: Bearer`) instead of in the URL.
- [ ] Per-episode progress for TV
- [ ] **"Make all new ratings private"** (idea, 2026-12-19, from private ratings #46): an account setting that ticks the
  Private box by default for new ratings (and the Letterboxd import). Not asked for yet.

## Out of scope

- Claude connector (MCP server)
- Where-to-watch badges (upstream already shows watch providers) and Netflix history import
- Other media types (games, books, music, anime), Plex/Jellyfin syncing
