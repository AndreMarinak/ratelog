# Watchlist and Seen

## Standing decisions

- **Statuses are separate from upstream's "follow"** (follow = release dates in Premieres). Rating a title auto-sets Watched (from none / Want to watch / Watching) via a repository wrapper, so upstream rating handlers stay untouched. *(Shows: see the TV rule below.)*
- **Quick watchlist toggle by TMDB id** (`POST /watchlist/toggle`): poster tiles only know TMDB ids, so the endpoint saves the title locally if needed. The bookmark only toggles *Want to watch*; Watching/Watched/Dropped are left alone (changed on the title page).
- **Seen / Watchlist instead of four statuses** (user, 2026-11-23: "what's the point of want to watch / watching / watched / dropped when I have lists and ratings?"). The UI is Letterboxd-simple; the data model and `/api/v1/statuses` are unchanged (one status per title, plus the rating). **Seen** = status Watched, or rated; **Watchlist** = Want to watch. *(Superseded 2026-11-24 for the watchlist: it is its own table, independent of Seen, see "Rewatch: the watchlist is independent of Seen".)* Watching / Dropped only show for TV (a small control), plus a "Marked Dropped · Clear" chip on a movie that still has one from before.
- **A rated movie stays Seen; tapping Seen explains instead of un-seeing.** Un-seeing it would mean deleting the rating (destructive), and keeping the rating while clearing Watched would change nothing visible (rated still counts as seen everywhere). So the toggle is locked on with a "Rated" note, and a tap says "You rated it, so it counts as seen. Delete the rating to un-see it." Letterboxd behaves the same way. Seen from Want to watch / Watching / Dropped sets Watched; un-seeing clears the status to none (it never restores the old one). Fork (2026-12-06): so does a seen show rated as a whole (one score, no rated seasons): it is "like a movie" ([ratings](ratings.md)).
- **Shows: the status decides, not "has a rated season".** With the new TV rule (below) a show with one rated season is Watching, so showing it as Seen would contradict that. For shows, Seen = Watched, or rated with no status at all (ratings from before statuses existed); Watching / Want to watch / Dropped win over rated seasons. Shows are never locked: un-seeing a show with rated seasons moves it back to Watching. List progress (`/list/{id}`, the `/lists` card counts and the API's `seen`) uses the same rule, so the tick-off counts and the tiles agree. Movies keep "rated or Watched".
- **TV auto-status:** rating a season makes the show **Watching**; it becomes **Watched** once every aired season is rated. Watched is never downgraded, Dropped never touched, deleting a season rating changes nothing; movies are unchanged (Watched unless Dropped). "Aired" comes from the stored show, the same season list the title page shows (1 to the last season, never season 0 / Specials): the stored show only has the last season's air date and the next future season date, so the last season counts as unaired when its date is unknown or after today, and one more when a different future date exists (`AiredSeasons`). TMDB only appends unaired seasons at the end; three or more unaired seasons would be under-counted by one. No TMDB call happens inside the rating save.
- **Watchlist on an unrated Seen asks first.** One status can't be both Watched and Want to watch, so adding a seen-but-unrated title to the watchlist (a rewatch) would stop it counting as seen: the button confirms. A rated title stays seen through its rating, so it doesn't ask. *(Superseded 2026-11-24: the watchlist no longer replaces Seen, so nothing asks; see "Rewatch: the watchlist is independent of Seen".)*
- **Upcoming:** a title is upcoming when its release date (a show's first air date) is after today; released today is out. Tiles only know the date, so no date = not upcoming there; title pages also treat a dateless movie that TMDB lists as Rumored / Planned / In Production / Post Production (a show: Planned / In Production) as upcoming, shown as just "Upcoming". "Today" comes from an injected `Clock` (system zone). The badge date is short ("Dec 18") while it's under ten months away, so the year is never ambiguous, else "Sep 2027"; title pages show the full date. Upcoming titles get no Seen toggle anywhere (`POST /seen/toggle` refuses them too); the Watchlist toggle stays. Dates come from the TMDB payloads (home, Discover, search) or the stored title (lists, watchlist, personal rows, title pages; unreleased movies are refreshed by the daily sync).
- **The follow bell only where it does something** (user, 2026-11-23: it "wouldn't do anything for most" titles). Following only adds release dates to the Premieres box on the Ratings page (no notifications), so the bell shows for movies whose release date is after today or unknown, and for shows that are Returning Series / In Production / Planned. A title already followed always keeps it (on) so a follow can't be stranded. Labelled "Notify me · Adds release dates to Premieres"; small and secondary, not a heart (a heart may later mean "like").
- **"Rate it?" after Seen, never forced** (user decision 2026-11-23). After tapping Seen on a movie page with no rating, a small inline prompt offers 1-10 (one tap saves a quick rating through the Rate modal's own `POST /movie/rate`) or Skip. Not on tiles, the watchlist page or tick-off (bulk marking stays fast), not for shows (rated per season), and not without JS (Seen just saves). Saving reloads the page, because the rating card, the Rate button and Seen all change. *(The Rate modal itself saves in place since 2026-11-24, see "Movie ratings save in place"; this prompt still reloads.)* *(Tiles and tick-off got their own optional prompt on 2026-11-23, see "Rate it? after Seen on tiles" below.)*
- **Watchlist page:** tabs read **To watch · Watching · Seen · Dropped** (named after the toggles), with a one-line hint under them. Every tile has visible buttons: To watch: Seen, Watching (shows), Remove; Watching: Seen, Drop (shows), Remove; Dropped: Watching (shows), Seen, Remove; Seen: Remove, except a rated title (it would still count as seen through its rating). *(Layout and the Dropped order changed 2026-11-23, see "Watchlist buttons line up on every tile" below.)* Upcoming titles get no Seen. **Remove is one tap with Undo**, not a confirm: the toast (or, without JS, the notice after the redirect) says "Removed "Dune" from your watchlist." with an Undo that restores the previous status. Plain POST forms to `/watchlist/item` with an explicit `back` (same tab and type filter). *(Since 2026-11-23 the page opens on Movies and the filter is Movies | TV, no All: see "Watchlist opens on Movies".)* Fork (2026-12-06): the Seen tab (and `GET /api/v1/statuses?status=watched`) also lists rated titles with no status (rated before statuses existed), as Watched dated by the rating, so it matches the seen counts elsewhere; read-side only, no data rewritten. Rating from a poster's ★ keeps a tile on To watch while it is on the watchlist and on Seen while it is seen.

## Watchlist opens on Movies; Discover's Official lists follow Movies / TV (2026-11-23)

- **The watchlist opens on Movies** (user, 2026-11-23: *"watchlist tab should default to movies like everything else"*).
  `/watchlist` without a `type` shows Movies, like Ratings (`/ratings` opens `/movies`) and Discover (`type` defaults to movie);
  the header and bottom-bar links land there. The type switch is now **Movies | TV**, a two-way switch like the other pages'
  (the "All" option is gone; an unknown `type`, e.g. `all`, also shows Movies). Every status tab link carries the type, so To
  watch · Watching · Seen · Dropped keep it, and both switches still apply in place (`view-swap.js`).
- **Watching stays a TV thing.** A bare `/watchlist?status=watching` (Home's "Continue watching → See all") opens on **TV**,
  since only shows can be Watching; landing on an empty Movies tab would look broken. The Watching tab stays on Movies too (the
  tabs don't jump when switching type): empty, it says "Only TV shows can be Watching. Switch to TV for the shows you're in the
  middle of."; a movie that still has Watching from before (or set through the API) is listed with Seen and Remove, under a hint
  that says so. `WatchlistController.defaultType`.
- **Discover's Official lists row follows Movies / TV** (user chose "Only lists with TV" for TV mode, 2026-11-23). Movies mode
  shows official lists with at least one movie, TV mode those with at least one show; a mixed list shows in both, an empty one
  in neither, and with none to show there is no row (TV mode on the live site: just "Best TV Shows of All Time"). The filter is
  an `EXISTS (... media_type = :mediaType)` in the same lists query (`ListSummaryDAO.findOfficialContaining`), so the row is
  still three queries, and still lazy (the grid and `/discover/row` fetches run none). Its "See all N" opens
  `/lists/official?type=movie|tv`, the same subset, so the count matches; `/lists/official` alone, the Lists tab's row and
  `GET /api/v1/lists/official` still list every official list. `type` is parsed like Discover's (`OfficialListsType`, aliases
  such as `shows`).

## Rewatch: the watchlist is independent of Seen (2026-11-24)

User, 2026-11-24: *"on movies I've already seen I should still be able to add it to the general watchlist"*. Until now
"on the watchlist" was the status Want to watch, the same one status that says Watched, so a seen title couldn't be on the
watchlist without stopping counting as seen (the title page asked first; tiles hid the bookmark). Now the two are
independent. Code: `watchlist/WatchlistEntry.kt` (+ DAO, repository methods on `MediaStatusRepository`),
`watchlist/entry/SetWatchlistHandler` + `SetWatchlistController` (`POST /watchlist/set`), `api/watchlist/ApiWatchlistController`.

- **Data: a separate table, one source of truth each.** `watchlist_entries` (V1141: `user_id, media_type, media_id,
  added_at_epoch_ms, rewatch`, unique per user + title) is the only place that says "on the watchlist";
  `media_statuses` keeps progress only (Watching / Watched / Dropped) and its CHECK constraint no longer allows
  `WANT_TO_WATCH`. **Seen** stays computed from the status and the ratings (`SeenState`), never from the watchlist. The
  migration moves every Want to watch row (keeping its date) and deletes it from `media_statuses`. Why a table and not a
  column on `media_statuses`: the status would have to become nullable (a title only on the watchlist has none), every
  "clear the status" would have to keep the row alive for the flag, and the watchlist is its own list in Letterboxd too.
  Both tables sit behind the one `MediaStatusRepository`, so every handler that changes one keeps the other consistent.
- **`WatchStatus.WANT_TO_WATCH` stays** as the To watch tab and as the *effective* status of a title that is only on the
  watchlist (`WatchStatus.effective`), so the API and older readers keep working: an unseen title on the watchlist still
  reads `want_to_watch`; a Watched one reads `watched` with `onWatchlist: true`.
- **The bookmark is on every title but a Watching / Dropped one**: posters (hover on desktop, the "⋯" chooser on phones), the
  title page's Watchlist toggle (no confirm any more), seen and rated titles included. Adding never changes the status or the
  rating, so the eye and the ★ score stay. Watching / Dropped shows keep their badge on posters; on the title page the
  Watchlist toggle still moves such a show to To watch (replacing the status), as before. The list's "Add N unseen to
  watchlist" stays unseen-only (no status, not rated, not already on the watchlist).
- **What takes a title off the watchlist** (rule 4): marking it Seen (the eye, tick-off, "Mark all seen", the watchlist's
  Seen) when it wasn't seen, as before. Rating it, or setting Watched through the status / API, takes it off **only if it was
  unseen when it was added**: `rewatch` (set when added: was it seen then?) keeps a rewatch on the watchlist when you rate it
  again or mark it Watched. Setting Watching or Dropped takes it off (it moves to that tab, as before). Removing it from the
  watchlist never un-sees it. Un-seeing a rewatch (the eye) leaves it on the watchlist as an unseen title (`rewatch` false),
  so seeing it later takes it off. Clearing the status entirely (`DELETE /api/v1/statuses/...`, an empty status) clears both.
- **Watchlist page:** To watch lists every title on the watchlist, newest added first; a seen one is a **rewatch**: its card
  gets a green "Rewatch" tag (eye icon) where Seen / Watching would be and only Remove, and its poster keeps the eye and ★.
  *(Superseded the same day: the tag is now a "Watched again" button, see "Rewatch log: Watched again".)*
  It still counts on the Seen tab. To watch's Remove is a new move, `unlist` (off the watchlist, the status stays), with Undo
  `relist`; Undo after Seen / Watching from To watch is `want_to_watch` (exactly "on the watchlist, no status"). Other tabs
  are unchanged (Remove on the Seen tab un-sees, and a rewatch stays on To watch). Tab counts move by the tab a title left
  and the one it joined, so removing a rewatch from To watch leaves the Seen count alone.
- **Everywhere else** a seen title on the watchlist stays seen: list progress and "seen N of M", Stats, To rate,
  Recommended for you (which already left out anything on the watchlist), Discover's "hide titles I've seen" and "hide my
  watchlist", the poster marks. Home "Up next" is the watchlist (rewatches included, newest added first); the poster's eye
  and score show which ones are seen.
- **Known edge:** a show with rated seasons that is Watching, moved to To watch from its title page, has no status any more
  and so counts as seen by the old "rated with no status" rule (shows rated before statuses existed). Rare; left as is.
- Supersedes "Watchlist on an unrated Seen asks first" and the "Watchlist = Want to watch" part of "Seen / Watchlist instead
  of four statuses".

## Rewatch log: "Watched again" (2026-11-24)

User, 2026-11-24, about the To watch tab's green "Rewatch" tag: *"this button isn't clickable, maybe if I've seen it already
it should be a watched again button?"*, then *"how should it work with stats? maybe some ability to mark a movie as
rewatched?"*, and, offered "just a button" or "a rewatch log": *"normally there's a seen button so it'd have to be two clicks
to add to watchlist then click watched again"*. So logging a rewatch is one click from the title, without the watchlist, and
Stats counts it. Then, on the first build (a separate "Watched again" chip under the toggles): *"maybe be able to click the
same button instead of another one?"*, so it lives in the Seen button. Code: `org.ratelog.rewatch` (`Rewatch`,
`RewatchRepository`, `log/LogRewatchHandler`, `log/LogRewatchController`, `delete/DeleteRewatchHandler`), the `rewatched` /
`unrewatch` watchlist moves, `fragments/title-actions.html` (`seen`, `rewatch`, `rewatchNotice`), `static/title-actions.js`.

- **Data: a log, one row per rewatch** (`rewatches`, V1144: `user_id, media_type, media_id, watched_at_epoch_ms`). The first
  watch is the existing seen state (status Watched, or rated: `SeenState`), so the **watch count is 1 + rewatches**. Movies and
  shows (a whole show, not a season or an episode). Why a log and not a counter: Stats has to place each rewatch in the
  period it happened, and Undo has to remove exactly the one just logged.
- **Only a seen, released title can be rewatched**: `LogRewatchHandler` refuses an unseen title ("Mark it seen first") and an
  upcoming one; the UI only offers it on seen titles. Logging never touches the status, the rating or the watchlist (except
  the watchlist's own button, below).
- **Un-seeing keeps the rows, they just don't count** (decided 2026-11-24). Un-seeing (the eye's "Mark as not seen", the Seen
  tab's Remove, a status change through the API, or deleting the rating that made a movie seen) leaves the rows alone; every
  reader counts them only while the title is seen (the title page hides the count, Stats and the API skip them), and seeing it
  again brings the count back. Why: un-seeing is one tap with no Undo, and a rewatch log is history worth keeping; deleting it
  on an accidental tap would lose it for good, while a deliberate "I never saw it" on a title with logged rewatches is a
  contradiction that hardly happens. Deleting the rating of a movie usually keeps it seen anyway (rating set Watched).
- **Title page: the Seen button is the entry point** (user: "click the same button instead of another one"). Not seen: Seen
  marks it seen, as before. Seen: Seen opens a small menu anchored to the button (a bottom sheet at 600px and below, the poster
  chooser's styles): **Watched again** first (logs it in place: `data-inplace=".title-panel"`, so the panel and its count are
  swapped in), then **Mark as not seen** (the old toggle), or, on a rated movie, the muted "You rated it, so it stays seen"
  (the existing locked message; a rated movie can't be un-seen here). Shows keep "Mark as not seen" when rated, with "Moves it
  back to Watching" (the existing TV rule). Escape, a tap outside or the backdrop close it; `aria-haspopup="menu"`,
  `aria-expanded`, the first item gets focus, arrows move, focus returns to Seen (also after the save). Without JS Seen still
  toggles (the menu needs JS; the watchlist button works without it).
- **The quiet line** "Seen 2× · last Nov 24, 2026" sits right under the toggles once there is a rewatch (also in the menu's
  head), hidden while the title isn't seen.
- **The toast confirms and offers two actions**: "Logged a rewatch of Dune." with **Undo** (deletes that row, in place) and
  **"Update your rating?"** ("Rate it?" when unrated), which opens the page's own rate modal (a show: Rate show, or jumps to its
  seasons). Built on `inplace.js`: a flash can now carry `[data-toast-text]` and `[data-toast-action]` controls, copied into the
  toast (which then stays 7 s and takes clicks); a link with `data-toast-click` clicks that control on the page instead of
  loading its `href` (`?rate=1`, the no-JS fallback).
- **Watchlist To watch: the dead tag is a real "Watched again" button** (where Seen would be, spanning Seen's and Watching's
  slots, then Remove). It logs a rewatch **and** takes the title off the watchlist (it stays seen, on the Seen tab), with the
  usual toast: "Logged a rewatch of "Dune" and took it off your watchlist." Undo (`unrewatch` with the row's id) deletes that
  row and puts it back on To watch (as a rewatch). Not on an upcoming rewatch (only Remove beside the date). Tab counts: To
  watch −1, Seen unchanged.

## What fits tonight: filter and sort the Watchlist (2026-12-06)

Asked by the user on 2026-12-06: filter and sort the Watchlist so it answers "what can I watch tonight?" (until then it had
only its tabs). Code: `watchlist/tonight/` (`TonightFilters`, `TonightView`, `TonightBarViews`, `TitleRuntimes`), wired into
`GetWatchlistHandler` / `WatchlistController`; markup in `watchlist.html` (fragment `tonight`), layout `tonight-bar.css`.

- **A compact bar under the tabs: Length · Genre · Year · Sort.** The menus are Discover's (`fragments/browse-bar :: browseMenu`,
  `browse-bar.css` / `.js`): plain links that apply in place and replace the URL (`view-swap.js`, group `tonight`; one Back
  leaves the page), so reload, sharing and Back from a title show the same view. Genre is a single choice like Discover's
  (TMDB's genres for the type, A-Z); Year is the Discover / search Year menu (This year, Last year, decades, then the decade's
  years; it stays open on a decade), without Upcoming. On laptops it is one row with "12 titles · Reset" on the right; on
  phones (375-430) four pills in one row, sized by content (equal quarters cut "Under 90m" at 390), a set one showing its value ("Under 90m", "Comedy", "1990s", "Shortest") instead of its
  name, with the count and Reset on a second line. Panels span the bar on phones.
- **Length:** movies Any / Under 90 min / Under 2 hours / 2 hours+; shows by **episode length** (TMDB's episode runtime, cached
  with the title) Any / Under 30 min / Under 1 hour / 1 hour+. "Under" includes its bound (runtimes are rounded, a 90-minute
  film counts as under 90) so the options never overlap: 2 hours+ is over 120, 1 hour+ is over 60. Season count was the other
  option for TV, but episode length is what decides "tonight". TMDB's episode length is the show's listed episode runtime,
  else its last aired episode's, so a show can carry its finale's length (The Office: 45 min); it is the same value the title
  page shows.
- **Sort:** Date added (the tab's own order, newest first, the default; "Most recent" on the other tabs, which are ordered by
  when the status changed) / Shortest first / Highest rated (TMDB's stored average; 0 = no votes yet) / Newest release /
  Oldest release / Title A-Z (accent-insensitive). Titles missing the sort's value go last, in the tab's order. While a length
  filter or Shortest first is on, tiles show the length after the year ("1h 38m", "30m/ep"); Highest rated shows "TMDB 7.9".
- **Stored data only.** Genres, year and score come from the title rows; lengths from the `title_extras` cache, read in one query
  per type. A filter change never waits on TMDB. A title with no stored length only shows under Any length and sorts last for
  Shortest first; a note says how many ("2 titles have no length stored yet, so they're left out."). Missing lengths are
  looked up in the background by Stats' runtime filler (now `TitleRuntimeFiller` too, movies and shows): on a watchlist view,
  at most 40 titles whose length was never looked up (or whose failed lookup is due again), each one once, on the extras pool
  that title pages use; the note then adds "Looking them up now: reload in a minute." The API's statuses list is unchanged
  (no filters, no length lookups).
- **Filters stay when switching tabs** (To watch · Watching · Seen · Dropped): "comedies under 2 hours" is a question you ask
  of any tab. **Movies / TV keeps the year, the sort and a genre both have** (Comedy, Drama; Action becomes Action & Adventure,
  as on Discover) and **drops the length** (runtime and episode length are different scales). Tab counts stay the tab
  totals; the bar's count is the filtered tab and follows tiles that leave or come back (`watchlist.js`).
- **Reset** (and the count) show once anything is set, sort included. A filter that leaves nothing says "Nothing on this tab
  matches these filters." instead of the tab's empty text.
- **Surprise me picks from the filtered set.** The button follows `len`, `genre`, `decade`, `year` from the page URL (not the
  sort, which doesn't change what can be picked); with a filter on, `/watchlist/surprise` draws from exactly the page's
  filtered list (`PickFromWatchlistHandler` asks `GetWatchlistHandler` with the same filters), and Pick again / the no-JS
  fallback keep them.
