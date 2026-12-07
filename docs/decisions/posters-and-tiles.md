# Posters and tiles

## Standing decisions

- **Poster quick actions:** a stack in the poster's top-right corner: the watchlist bookmark (or a Watching / Dropped badge where the bookmark can't toggle), then the Seen eye. The Watched badge became the eye. The bookmark is rendered hidden rather than left out when it can't toggle, so un-seeing can bring it back in place. With a mouse, controls that are off appear on hover / focus; on touch screens and at 900px and below they're always visible; anything on is always visible. Status icons changed so the eye means Seen everywhere: Watched = `eye`, Watching = `circle-play`. *(Since 2026-11-23 there is a second group bottom right: Add to list and ★, see "Rate and add to list from any poster" below.)*
- **Poster sizes match display size:** tiles `w342` (+ `w500` for 2x screens), title poster `w500` (+ `w780`), ranked-list thumbnails `w185` (+ `w342`), provider logos `w92`. Upstream used `w185` tiles stretched to ~230px, which looked blurry.
- **Home posters at near-full brightness** with a bottom gradient behind titles (upstream dimmed them to 60%).
- **Ranking posters keep their 2:3 shape** on phones (object-fit: cover, fixed width) instead of stretching to the card height.
- **One-click bookmark on posters** only toggles Want to watch; titles already Watching/Watched/Dropped show no bookmark so a click can't silently downgrade them.
- **One badge spot per poster, the "ladder" (2026-12-07):** ★ score › eye (seen) › ☰ (on your watchlist or in your lists) ›
  nothing; ☰ is left out on the Watchlist page and your own list's page. See
  ["The poster ladder"](#the-poster-ladder-one-badge-spot-for-score-seen-saved-2026-12-07) below.
- **List posters carry three badges** in the home tiles' style (`home.css` `.home-status` / `.home-score`): rank bottom-left, your status top-right (Want to watch included, since list pages have no bookmark button; Dropped is muted), your score bottom-right. Status badges line up with the type tag.

## Rate and add to list from any poster (2026-11-23)

Requested by the user on 2026-11-23: "Also I can click the save button to watchlist but I lowkey want a rating button that's
over it too so I don't have to click it and click back" / "If alr rated should take u to edit and display ur rating always" /
"also maybe with that rating button to anywhere add one to be able to add to list?" / "ALso under ratings should have these
buttons as well, aka anywhere I see a movie tile".

- **Four actions on every poster, in two corners.** Top right stays the status stack (bookmark or Watching / Dropped badge,
  then the Seen eye); **bottom right is a new row: Add to list, then ★**. Three or four 30px buttons stacked in one corner would
  cover 108px of a 144px-tall poster at 360px (home rows are 96px wide there, the Discover and search grids about 97px), and
  bottom right is where your score badge always sat on home, Discover and list posters, so the score stays where you look for
  it. The bottom row needs at most 81px of the 84px a 96px tile has inside its padding (a perfect score reads "10", not "10.0",
  to fit). The `.tile-actions` stack became an overlay the size of the poster (`aspect-ratio: 2/3`; 221px on list and watchlist
  cards, whose poster row is a fixed 220px) so one fragment places both corners. Off controls keep the old rule: hover / focus
  with a mouse, always visible on touch and at 900px and below. *(Superseded on 2026-11-23 by "Poster quick actions: one button on
  touch, hover with a mouse": the eye moved to the bottom row, and on touch one "⋯" button replaces the four.)*
- **Rated = "★ 8.5", always visible** (one decimal, like the score badges it replaces; the old `.home-score`,
  `.browse-user-score` and list score badges are hidden with `:has()` wherever the ★ is shown, and stay where it isn't, e.g. a
  rated upcoming title or list tick-off mode). Unrated = an outline ★ button. Colours: the light clay score text with a warm
  star, so it reads as "yours" next to the eye and the clay bookmark (the eye is a quiet sage since 2026-11-23, see below).
- **Movies: ★ opens a quick-rating picker**, a popover by the ★ on desktop (flips above when there's no room below, closes when
  its row scrolls sideways) and a bottom sheet on phones (600px and below, like the app's modals). One tap on **1-10** saves a
  quick rating: the same scale as the title page's "Rate it?" nudge, and as fine as Letterboxd's half stars (ten steps). Finer
  scores stay on the title page's slider ("Detailed rating…" opens the rate modal with `?rate=detailed`). Saving is in place:
  a toast ("Rated "Heat" 8/10 and marked it seen."), every copy of the title on the page (same `data-key`) gets the chip, the
  eye turns on and locks (rating marks a movie Watched, the existing rule), list pages update "You've seen 9 of 25".
- **Already rated opens your rating for editing.** A quick rating is shown in the picker ("Your rating ★ 8.5 · Quick rating",
  the matching score highlighted) and can be changed with one tap, or deleted: "Delete rating" asks inline ("Delete your rating?
  Delete / Cancel"), no native dialog. Deleting leaves the title seen (Watched stays, like every other delete) but unlocked.
- **A detailed (five-category) rating is never flattened from a tile.** The picker shows your score with "Detailed rating" and
  an **Edit rating** link to `/movie/{id}?rate=edit`, which opens the title page's rate modal in edit mode with the categories
  filled in; no score buttons and no Delete (a detailed rating can carry a review: delete it where you can see it). The server
  refuses too (`409`), so a stale page can't do it. Tiles learn which ratings are detailed from `TileMarks` (below).
- **Its own endpoint, upstream's handlers:** `POST /movie/rate/tile` (`tmdbId`, `score`) and `/movie/rate/tile/delete`. The
  modal's `/movie/rate` can't be reused as is: it needs the local movie id (tiles only know the TMDB id, and the movie may not be
  saved yet, so the title is saved first like `/watchlist/toggle` does), only creates, and redirects; `/movie/rate/update`
  replaces the review with what is posted. `TileRateHandler` calls upstream's `AddRatingHandler` / `UpdateRatingHandler`
  (passing the stored review back, so changing the score keeps it) and `DeleteRatingHandler`, so validation, the DB rules and the
  auto-Watched repository decorator apply unchanged. Upcoming movies are refused, like Seen. `fetch` gets JSON, a plain post
  (the picker's fallback) redirects back with a flash message.
- *(Superseded 2026-11-23 by "TV: rate a show as a whole, or by season" below: ★ on a show now opens the picker for a
  whole-show score, and only a show rated by season links to its seasons.)*
  **Shows: ★ goes to the show's seasons** (`/tv/{id}#seasons`, the same as the title page's "Rate seasons") and the chip shows
  the show's score, the average of your rated seasons. Shows are rated per season, so the tile can't rate "the show"; a season
  picker on the tile was left out because TMDB rows don't carry the season list and the title page already shows it with each
  season's rating.
- **Upcoming titles get no ★** (you can't rate what isn't out, like the missing eye); their list button moves up into the eye's
  empty slot so the bottom corner stays clear for the "Upcoming · Dec 18" badge.
- **Without JS** ★ is a plain link: a movie's page with `?rate=1` (opens Rate / Edit rating there when JS runs, e.g. after a
  middle-click), a show's seasons. The list button goes to `?lists=1` (opens the add-to-list sheet). The title page removes
  the parameter after opening (`history.replaceState`), so a reload or a shared link doesn't open it again.
- **Add to list from any poster** opens the title page's own add-to-list sheet (ticks, "#3", remove with confirm, New list on
  top) on the current page: `GET /tile/lists?tmdbId=&type=` renders it (saving the title locally if needed) and `tile-rate.js`
  shows it; its toggles are `list-membership.js`'s own, which now also tells the tile (a `list:membership` event) and leaves the
  title page's button alone when the sheet belongs to a tile. "New list" from a tile's sheet creates and adds in place and stays
  on the page. On a title page (recommendation rows) the page's own sheet is set aside while a tile's sheet is open. The list
  button shows `list-checks` once the title is in any of your lists, with a quiet style (accent icon on the dark chip, not a
  filled circle): on your own list pages every poster is in a list, and a row of orange circles was noise.
- **`TileMarks`: two per-page lookups instead of changing every tile query.** "Is it in one of my lists" and "is my rating
  detailed" come from a lazy model attribute (`tileMarks`, added to every page by `TileMarksAdvice`): each is one query for the
  whole account, run the first time a tile asks and kept for the request, so a page with 200 tiles costs at most two queries and
  a page without tiles none. The alternative was a new column in the marks queries of home, Discover, lists and search plus
  every view model in between; this keeps those slices (and other branches working on them) untouched.
- **Everywhere a poster appears:** home rows, Discover rows and grid, search, list pages, the Ratings tab, the new To rate view,
  the watchlist page and title pages (for recommendation rows). On the Ratings tab the actions sit in a row at the bottom right
  of each ranking card (the big number stays the ranked score, which can be one category's; the chip is your overall score). On
  the watchlist page the poster only gets Add to list and ★: the buttons under each card are the status moves. Tag pages (tags
  are hidden) and profiles (no posters) are left as they are.

## "Rate it?" after Seen on tiles (2026-11-23)

Requested by the user on 2026-11-23: "there's a mass mark what you've seen but it should go to rating them immediately after
(can be optional) for each. But should be on each individual tile".

- **After Seen from a tile's eye** (any poster, and list tick-off mode), an unrated released movie gets the same picker as a
  prompt on that tile: "Marked seen. Rate it?" with the ten scores, Skip and "Detailed rating…". Tick-off taps the poster, so the
  prompt points at the tile's check when the ★ is hidden there.
- **It never blocks:** no backdrop and no focus grab, so the next poster can be ticked straight away; tapping anywhere else
  closes the prompt (the title stays seen and unrated) and ticking the next poster opens it there. One tile at a time, no chain
  of modals. On phones it is a floating card above the tab bar, and above the tick-off bar in tick-off mode.
- **Optional, remembered per browser:** an "Ask to rate after Seen" switch in the prompt (on by default, `localStorage`, read
  in a try/catch so blocked storage just means "on"). While it's off the switch also shows in the ★ picker, so it can be turned
  back on.
- **Movies only:** shows are rated per season, and a "Rate seasons" link after every ticked show would only slow tick-off down.
  *(Since 2026-11-23 a show can be rated as a whole from the same picker, so the prompt covers unrated shows too.)*
  Not after the watchlist page's Seen button either: that tile leaves the tab at once.

## Watchlist buttons line up on every tile (2026-11-23)

Requested by the user on 2026-11-23 (screenshot: movie tiles "Seen · Remove", TV tiles "Seen · Watc… · Remove"): "also some
have buttons and others don't for moving it?", then, about the extra button: "oh and the watching thing is bc its a series
which makes sense".

- **Watching / Drop stay for shows only** (a series is something you're in the middle of; the user confirmed it makes sense).
  What changed is the layout, so movie and show tiles look intentional side by side.
- **Fixed slots, same order, equal widths:** every tile of a tab has the same number of slots (3, or 1 on the Seen tab), always
  Seen first, Watching / Drop in the middle (shows), Remove last. A movie's Seen widens into the middle slot, so Remove sits in
  the same place on every tile and all buttons share one height. Dropped now reads Seen · Watching · Remove, the same order as
  To watch (it was Watching · Seen · Remove).
- **A note fills a slot no button can**, instead of a gap: "Out Dec 18" where Seen / Watching would be on an upcoming title,
  "Rated" where Remove would be on a rated Seen title (its tooltip explains: delete the rating to un-see it).
- **Labels never cut:** on cards 210px and wider each button is the icon over a short label; on narrower cards (phones, two
  cards per row) icons only, named by `aria-label` / `title`. The lone Remove on the Seen tab keeps its label. Moves, Undo and
  the in-place behaviour are unchanged. Add to list and ★ sit on the poster of every watchlist tile (see above).

## Poster quick actions: one button on touch, hover with a mouse (2026-11-23)

Requested by the user on 2026-11-23, with a phone screenshot of a poster covered by a bookmark, an eye, an add-to-list icon and
a ★: "also the mobile, these buttons cover a lot of the tiles. The watchlist, add to list, and star rating button could be
combined into one button so I can click it and then choose, make it user friendly. Maybe on the laptop app make it so I only
see those buttons when hover over movie, except for the eye, that should stay if seen movie, and maybe the rating if they seen
the movie already" / "also the green eye is a bit bright/stands out little too much?"

- **At rest a poster only shows status, never a button you have to read:** the eye when you've seen it and "★ 8.5" when you've
  rated it, both small and together in the bottom-right corner (where your score badge always sat). Unseen, unrated titles show
  nothing (plus "⋯" on touch). Watchlist, Watching / Dropped and "In your lists" are no longer shown on the poster at rest: they
  appear on hover (mouse) or in the chooser (touch). The marks have no drop shadow and sit on the same dark chip, so they read as
  labels; tapping one on touch opens the chooser rather than toggling (an accidental un-see was one tap away before).
- **The eye moved from top right to bottom right**, next to the score: seen + score are one "your status" cluster, and the
  top-right corner is free for the one button (touch) or the bookmark (hover). Top right: bookmark (or badge); bottom right: Add
  to list, eye, ★. Upcoming titles keep their list button under the bookmark (no eye or ★ there), clear of the Upcoming badge.
- **Touch screens (`hover: none`): one "⋯" button per poster**, top right, a 30px dark chip with a 44px tap area. It opens a
  chooser for that title with four rows: **Watchlist** (Add to watchlist / On your watchlist ✓), **Seen** (Mark as seen / Seen ✓,
  "You rated it, so it stays seen" when locked; not on upcoming titles), **Rate** (movies: Rate / Your rating "★ 8.5" / detailed,
  which opens the existing 1-10 picker; shows: "Rate seasons →" to the seasons) and **Add to list** (the existing tile list
  sheet; "In your lists" once listed). On phones (600px and below, like the rating picker and the app's modals) it is a bottom
  sheet over a dimmed page with 52px rows, easy to reach with a thumb on a 360px screen; on wider touch screens (tablets) a
  popover by the button. A bottom sheet over an anchored popover on phones: a popover next to a 96-120px poster would cover the
  neighbouring posters anyway, and its rows would be too small. Close with ✕, Escape, a tap on the dimmed page or anywhere else;
  focus goes back to "⋯" (also after the rating picker or the list sheet it opened). The rows hand over to the poster's own
  (hidden) controls, so every action saves exactly as before: in place, a toast, every copy of the title on the page updates,
  "Rate it?" after Seen, list progress counts. Picking a toggle closes the chooser (the toast confirms); reopening shows the new
  state. In list tick-off mode there is no "⋯": the check stays, and tapping the poster ticks it as before.
- **Mouse (`hover: hover`): the four separate quick buttons stay, shown only while the tile is hovered or has keyboard focus**
  (`:hover` / `:focus-within`). One click per action is quicker with a mouse than open-menu-then-choose, and the buttons cost
  nothing at rest now that they're hidden. The marks turn into buttons on hover (same place, a shadow and a darker chip).
  The old "always show everything at 900px and below" rule is gone: it depends on the pointer, not the window width.
- **The Seen eye is a quiet sage, not a filled bright green:** a `hsl(140 20% 74%)` eye on the dark chip (`rgba(18,16,14,0.8)`)
  instead of a white eye on a `hsl(138 42% 44%)` disc. Contrast of the eye against the chip is 5.9:1 even over a white poster
  (the chip lets 20% through) and 11:1 over a dark one, well above the 3:1 WCAG asks of icons; the tick-off check is white on
  `hsl(140 18% 33%)` (6.6:1). The same sage replaces the bright
  green (`hsl(138 40% 60%)` / `hsl(138 42% 44%)`) everywhere "seen" was green: the `--seen` / `--seen-strong` tokens, the
  "You're here" mark in title-page rows, the list tick-off check, ring and bar, the title page's Seen button and "Rate it?"
  nudge, the watchlist page's Seen button and a suggestion's "Added" state, so the colour means the same thing everywhere.
- **Watchlist page:** its posters only carry Add to list and ★ (the text buttons under each card are the status moves), so the
  same rule gives "★ 8.5" at rest, both buttons on hover, and on touch "⋯" with only Rate and Add to list in the chooser.
- **Ratings tab cards** keep their row of actions at the bottom right of the card: on touch "⋯" plus the eye and score; with a
  mouse the rest on hover.
- **Without JS** "⋯" does nothing (it is a plain button); the app's poster actions all need JS on touch now. Accepted: the rest of
  the app needs JS too, and showing the four buttons until the script runs would flash them on every page load.
- This replaces the visibility rule of "Rate and add to list from any poster" above ("off controls ... always visible on touch
  and at 900px and below", the bright green eye).
- **Smaller chips on narrow posters, phones only** (user, 2026-11-23: "on the lists it looks perfect but homepage and discover
  not so much", then "the 3 dots and even the eye and rating look off"): Home / Discover rows (~98px posters) and the Discover /
  search grid (~105px) get a 24px "⋯" and 22px marks tucked 4px into the corners (tap areas stay 44px), and a rated title shows
  only "★ 7.0": rated already means seen, so the eye said the same thing twice and, with the score, covered three quarters of
  the poster's bottom. Lists, the watchlist and the rankings keep the larger chips; mouse devices are unchanged.

### A rated poster shows only its score; Safari corner fix (2026-11-24)

The user: "maybe on a tile we should show the rating and not the eye (if there's a rating) and the eye if it's watched but no
rating, because we know we watched it if there's a rating", and "ALSO CHECK MOBILE - Discover and homepage the 3 dots ... are
NOT at the top right".

- **One mark per poster:** "★ 7.0" when you rated it, the eye when you've seen it without a rating, nothing otherwise. On every
  poster (Home, Discover, search, lists, person pages, title-page rows), phone and mouse, at rest and on hover: a rating already
  says you've seen it, and a rated title can't be un-seen anyway (the eye was locked). The "⋯" chooser still has its Seen row,
  and list tick-off mode still shows its check on every poster. One rule in `tile-actions.css`
  (`.tile-actions:has(.tile-rate.is-on) .tile-seen`); rating or un-rating in place flips it with no script, since it follows
  the ★ chip's `is-on` class. *(Replaces "the eye when you've seen it and ★ 8.5 when you've rated it, both" above, and the
  phones-only Home / Discover version of this rule.)* *(Extended 2026-12-07: "nothing otherwise" became ☰ when the title is
  on your watchlist or in your lists, see "The poster ladder" below.)*
- **The overlay is sized with `width: 100%`, not `left: 0; right: 0`.** On iPhone (Safari / WebKit) the Home and Discover
  overlays came out 8px narrower than the poster, so "⋯" sat 12px in from the right edge and the eye / ★ 16px up from the
  bottom. Chrome's phone emulation drew them in the corners, which is why the earlier fix and the suite missed it (see
  [bugs-and-issues.md](../bugs-and-issues.md#fixed)).

## Watched again in the poster chooser (2026-11-24)

From the rewatch log ([watchlist-and-seen.md](watchlist-and-seen.md#rewatch-log-watched-again-2026-11-24)); the user: *"maybe
be able to click the same button instead of another one?"*, so the chooser's Seen does what the title page's Seen menu does.

- **On a seen title the "⋯" chooser (touch) shows: Watchlist, Watched again, then Mark as not seen** (an unrated title) **or
  "Seen · You rated it, so it stays seen"** (a rated movie: tapping it shows the existing locked message), then Rate and Add to
  list. Not seen: Seen reads "Mark as seen" as before and there is no Watched again row. Flattened into the chooser rather than
  a second menu: the chooser already is a menu, and a nested one would be one more tap.
  *(2026-12-07: a show rated as a whole gets the locked row too, like its title page, and the eye reads "Seen (you rated it)"
  with a mouse. The poster's view didn't know a show's score was a whole-show one, so it offered "Mark as not seen", which
  the server refused; `TileMarks.seenLocked()` tells from the page's one season-ratings query.)*
- **Watched again saves in place** (`POST /rewatch` with `X-Requested-With: fetch`, JSON): the chooser closes and the toast
  says "Logged a rewatch of Dune." with **Undo** (`POST /rewatch/delete`, deletes that row) and **"Update your rating?"**
  ("Rate it?" when unrated), which opens the poster's own ★: the rating picker, or a show's seasons / a detailed rating's
  page, like the chooser's Rate row. The poster itself doesn't change (it shows Seen and your score, not the count). The
  tile toast takes buttons for this (`.tile-toast.has-actions`, 7 s, clickable); plain messages keep the short one.
- **Not on mouse screens' hover buttons:** with a mouse the poster shows its four buttons on hover; rewatches are logged from
  the title page there (one click away). The watchlist page's posters keep their own buttons (To watch's Watched again).

## The poster ladder: one badge spot for score, seen, saved (2026-12-07)

The user: *"I'm looking through movies or lists and I go to add it to watchlist or to a list and then it's already added to
one of those. How can I know that before clicking?"* They chose a **single badge spot per poster** showing the highest of
**★ score** (rated) › **eye** (seen, not rated) › **☰** (on your watchlist or in any of your own lists) › nothing, and combined
the watchlist and lists ideas into one ☰ icon.

- **The ☰ rung:** Lucide `list` (three lines with bullets, reads as ☰ at 13-15px) in the accent colour of "In your lists" on
  the same dark chip as the eye and the score, no shadow (a status mark, not a button). Bottom right, overlaying the ★'s slot
  (absolute inside `.tile-acts-bottom`, so nothing shifts when it comes or goes). **Upcoming titles** (no ★ or eye) get it
  **top right** instead: the "Upcoming · Dec 18" badge nearly fills the bottom of a 98px phone poster and covered a
  bottom-right ☰ (found by the release gate), so it sits under "⋯" on touch and on the bookmark's spot with a mouse. Title / aria-label say where it is: "On your watchlist",
  "In 2 of your lists", "On your watchlist and in 1 list" (`tile.saved.*`). Lists means **your own** lists **plus the official lists you
  saved** (see "Saved official lists count as your lists", below); other people's lists don't count, like the list button's tick.
- **Order** (`tile/TileLadder.kt`): only what the tile actually shows counts, so ★ (rated, released) beats the eye (seen,
  released) beats ☰ (watchlist or ≥1 list). The server renders the ☰ `hidden` unless it is the top rung; a CSS backstop
  (`.tile-actions:has(a.tile-rate.is-on, .tile-seen.is-on) .tile-saved`) keeps the order if a script is late.
- **Everywhere signed-in tiles show:** Home rows, Discover rows and grid, search, person pages, More like this / series rows,
  list suggestions, Recommended for you, official lists and other people's lists, the Ratings tab and To rate (always ★ / eye
  there in practice). One fragment (`fragments/tile-actions :: savedMark`) does it for all of them.
- **Where ☰ is left out:** the **Watchlist page** (every tile is on it) and **your own list's page** (every tile is in that
  list), and the page of an **official list you saved** (same reason): `TileSavedMarkInterceptor` sets `tileSavedHidden` for the
  `watchlist` view and for `list-detail` when `isOwner` or `listSaved.saved`, and
  the fragment doesn't render the mark. Showing "also on your watchlist" there was considered and dropped: the same icon would
  then mean "saved somewhere else" on one page and "saved" on the others. Home's **Up next** row is your watchlist too, so CSS
  hides it there (`#row-up-next .tile-saved`). List tick-off mode shows only its checks. **Never for signed-out viewers:**
  `TileMarks.saved()` is null without a user, and the share views (`list-shared.html`) render no tile actions at all. The "⋯"
  chooser still says where a title is (Watchlist ✓, "In your lists").
- **With a mouse,** hovering the poster swaps the ☰ for the four buttons (the bookmark and the list button show the same
  thing, on the ★'s spot). **On touch,** tapping the ☰ opens the "⋯" chooser, like the eye and the score.
- **The ☰ is a real `<button>` (2026-12-07, iPhone):** it was a `<span role="img">`, and iPhone Safari only turns a tap into a
  click on something clickable (a link, a form control, an element with its own click listener; the chooser's listener on
  `document` doesn't count), so the tap went to the poster link under it and opened the title page. Chrome's phone
  emulation sent the click to the ☰, so only WebKit showed it. Now it is `<button type="button" aria-haspopup="dialog">` with
  the chip look (no base button padding, border or hover colour) and `tabindex="-1"`: keyboards already have "⋯" and the
  four buttons, which say the same thing, and with a mouse the ☰ is hidden while the tile is hovered or focused. The eye
  (a `<button>`) and the ★ (an `<a>`) were already clickable. WebKit check: `tools/uitest/webkit-taps.js`.
- **In place:** adding or removing from the watchlist (poster bookmark or "⋯"), Seen, a rating and the list sheet all update the
  ☰ with no reload, on every copy of the title on the page. `tile-actions.js` `syncSaved()` re-ranks from the stack's own
  state (bookmark `is-on` = watchlist, `data-lists` = list count, ★ / eye `is-on`); the list sheet's `list:membership` event
  carries the new count (`tile-rate.js`), and "New list" adds one.
- **Performance:** no per-tile queries. "On your watchlist" already comes with each page's batched marks query (one per media
  type, `IN (tmdbIds)`, e.g. `HomeRepository.findMarks`); the list counts are `TileMarks`' single lazy whole-account query per
  request (`findListCounts`: `COUNT(DISTINCT list_id)` grouped by title, using the `custom_lists(user_id)` and
  `custom_list_items(list_id)` indexes), so a page with 200 tiles costs one extra query at most. No migration was needed.

### Saved official lists count as your lists (2026-12-07)

The user: *"if I save an official list, it doesn't show that I have a movie with the ☰ because technically it's not my list...
I'm treating saved official lists as I've added it to a list, so I'd want option 2."* So a title in an official list **you've
saved** gets the ☰ exactly like a title in one of your own lists.

- **Query:** the same single lazy `findListCounts` (still one per request, never per tile): `list_id IN (your own lists UNION
  the lists in saved_lists for you that are public and official)`, then `COUNT(DISTINCT list_id)`. The `UNION` and the distinct
  count make a list that is both yours and saved count once. A saved list that stopped being official or public counts for
  nothing (it is shown nowhere either, see saved lists). Unsaved lists never count; unsaving shows on the next page load
  (no in-place refresh of other pages' badges; the poster "⋯" list sheet still updates in place as before).
- **Labels:** unchanged: a saved list is one of "your lists" ("In 2 of your lists", "On your watchlist and in 1 list"). The
  "⋯" sheet's own count (`data-lists`) stays the lists you can tick, so it can read lower than the ☰ until the next load.
- **Hidden** on the page of an official list you saved, like on your own list's page.
