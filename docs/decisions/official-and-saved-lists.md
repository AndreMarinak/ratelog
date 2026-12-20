# Official and saved lists

## Standing decisions

- **An official list keeps its name unless an admin renames it** (user approved 2026-12-07, after a private review): every
  account sees an official list's name (and its assistant reads it), so once a list is marked, its owner can't rename it
  (web: the name field is read-only with "This list is official, so only an admin can rename it"; API:
  `403 official_name_locked`). Visibility, numbering and items stay the owner's. Admins can rename it: their own lists as
  usual, and someone else's public official list through "Rename" in the list's "⋯" menu (or `PATCH {"name"}`), which
  changes the name only. Un-marking lifts the lock. One rule in `UpdateListHandler`, so the web form and the API agree.
- **Official lists live in their own table** (`official_lists(list_id PK -> custom_lists ON DELETE CASCADE, created_at_epoch_ms)`, `V1120`)
  instead of a column on upstream's `custom_lists`, so upstream's entity, DAO and migrations stay untouched. Deleting a list deletes its mark.
- **Official implies public.** Marking sets `is_public`, so every existing visibility check (list page, progress, profile) just works.
  While a list is official, every save keeps it public: a `@Primary` decorator on `CustomListRepository`
  (`OfficialListsStayPublicRepository`, same pattern as the auto-Watched rating repositories) covers upstream's edit form, the API
  and any future path. The API answers `isPublic: false` on an official list with `400 official_list_public` instead of ignoring it.
  Un-marking leaves the list public; the owner can make it private again. *(Superseded 2026-11-23 by "Official lists can be
  hidden" below: the decorator and `official_list_public` are gone.)*
- **Only ADMIN / SUPERADMIN mark lists official, on any list.** The handler reads the role from the database, not the session, so a
  demoted admin's open session can't keep doing it. The web switch shows on lists the admin can open; the API reaches any list id
  (including someone else's private list, which stays private: see "Official lists can be hidden"). Changing an official list's name,
  visibility or titles stays the owner's: an admin can un-mark it but not edit it.
- **API visibility:** official lists are readable by any token (`GET /api/v1/lists/{id}`), with the token user's own progress; other
  users' ordinary lists stay `404`. *(Since 2026-11-23 only public official lists; a hidden one is `404` like any private list.)* Changes to someone else's official list are `403 forbidden` rather than `404`, since the id is no
  secret. Changing `isOfficial` needs an admin token, but sending the value it already has is a no-op for anyone, so a script can
  send a `GET` response back without tripping over the field.
- **The Lists tab shows official lists as a row, not a grid** (home "Your lists" collage cards, up to 20, "See all N" to
  `/lists/official`). The admin has 26 official lists: as a grid they would push "My lists" about two screens down on desktop and
  five on a phone. Official lists are excluded from "From people you follow" and "More public lists" in the SQL itself, so the
  "Load more" page size and flag aren't thrown off. They are **kept under the owner's "My lists"** (the owner's view of everything
  they own), with the badge in place of the Public pill.
- **Official cards show no owner**: the badge takes the owner / visibility slot, so the list reads as the site's (Letterboxd shows
  its official lists the same way), with the viewer's "9/25 seen". For the same reason the list page's back link reads "← Lists"
  on an official list instead of "← admin's profile" (`OfficialListBackLinkInterceptor`, set after the list advices ran).
  Opened from `/lists/official` it reads "← Official lists" and goes back to the same tab, kept in the list's URL across
  reloads and modes since 2026-12-07 ([navigation-and-reloads.md](navigation-and-reloads.md#an-official-list-remembers-it-was-opened-from-official-lists-2026-12-07)).
- **Order: most recently active first** (created, or a title added), the rule every other list section uses. Empty official lists
  are shown, unlike empty public lists, because an admin picked them. *(Except on Discover since 2026-11-23: an empty list has
  neither a movie nor a show, so it is in neither mode's row; see "Discover's Official lists follow Movies / TV".)*
- **Discover: the Official lists row comes right after "Popular now"**, not at the end. At 1440x900 it is fully above the fold;
  after the 13 genre rows (most of them loaded on scroll) hardly anyone would reach it. "Popular now" stays first as the "what's new"
  row. The same row shows on the Movies and TV landings (lists mix both) and never on the filtered grid. *(Superseded 2026-11-23:
  each mode only shows the lists with that type of title, see "Discover's Official lists follow Movies / TV".)* It needs no TMDB, so it
  still shows when every TMDB row failed. The model value is a Thymeleaf `LazyContextVariable`, loaded only when the landing renders
  the row, so the grid, "Load more" fragments and the many `/discover/row` fetches run no extra queries.
- **One include per template**: `lists.html` (the row), `list-detail.html` (badge + admin switch under the title; since the
  compact header of 2026-11-23 the badge sits on the meta line and the switch is a "⋯" menu item, both from `fragments/list-header.html`) and
  `fragments/discover-rows.html` (after the first row). The switch posts a CSRF form, asks first (`data-confirm`: since 2026-11-23
  it says whether every account will see the list or it stays hidden) and redirects back with a flash message.

## Saved lists: save an official list and it comes first (2026-11-24)

The user, 2026-11-24: *"For users, when I go to add a movie to a list it doesn't show any official lists, bc it shouldn't,
maybe something like being able to favorite an official list and that pins it to front of official lists and then when I go
to add that movie to list that one shows up but I can't check or uncheck bc its official?"* They agreed to the design below
and said *"I'll tell you if I like it"*, so every rule sits in one small, easy-to-change place (named per point). Code:
`org.ratelog.customlist.saved` (`SavedList.kt` with `SavedListPolicy` and `SavedFirst`, `set/`, `browse/`, `intitle/`, `web/`),
`api/lists/ApiSavedListController`, `templates/fragments/saved-lists.html`, `static/saved-lists.{css,js}`. Migration `V1142`.

- **Save, like a playlist.** A "Save" / "Saved" toggle (`circle-plus` / `circle-check`, accent when saved) on official list
  pages (beside the title, before the "⋯" menu; owners and admins see it too) and on official list cards (the Lists tab's
  Official row, `/lists/official`, Discover's Official row, and the saved cards under My lists), over the cover's top-right
  corner, a sibling of the card link (never inside it). Not on the home "Your lists" row: that shelf stays plain. "Save"
  rather than "favorite" or "pin" because the list is kept like a playlist and the word reads the same on a card and a page.
- **Stored per user** in `saved_lists(user_id, list_id, saved_at_epoch_ms)` (V1142), primary key user + list, both foreign
  keys cascade. The table allows any list; **only official, public lists can be saved for now** (`SavedListPolicy.canSave`),
  so ordinary public lists could be allowed later by changing that one function. Saving twice keeps the first time.
  Un-saving always works on a list you saved, even after it stopped being official or became private.
- **Hidden or un-marked lists keep their row but are shown nowhere** (`SavedListPolicy.visible`): if an official list is made
  private or un-marked, your save stays, but the list leaves your Official sections, My lists, Home, the title page and the
  sheet; it comes back (first again) once it is public and official again. Someone else's private list stays a 404.
- **Saved lists come first** in every Official lists section (Lists tab row, `/lists/official`, Discover's row and
  `GET /api/v1/lists/official`): newest save first, then the rest in the section's usual order (most recently active).
  `SavedFirst.order`, applied after Discover's Movies / TV filter, so that filter still decides which lists are in the row.
  Saving from a card moves it to the front in place (a short accent glow; a row scrolled sideways scrolls back to the start);
  un-saving puts it back at its place in the usual order (`data-base-order`).
- ~~**"Your lists" includes them.**~~ *(Superseded 2026-11-24, below: saved lists stay out of My lists and the home row.)*
  The Lists tab's My lists showed your own lists, then your saved official lists, and the home "Your lists" row added them
  after your own (`SavedListsHomeInterceptor`, removed).
- **Title page: "Official lists" chips** under the scores (both layouts): every public official list that has the title,
  not just saved ones, as "#12 in IMDb Top 250" on a numbered list and just the name on a plain one, each a link to the list.
  Order (`OfficialTitleListsOrder`): saved first (accent chips with a check, newest save first), then numbered lists by the
  title's rank (a #3 says more than a #180), then plain lists by name. Three chips, the rest behind "+N more" (a `<details>`,
  so it works without JS; "Show less" closes it). On phones the chips are one line that scrolls sideways, so they don't stack
  four lines above the action buttons. One query (`OfficialTitleListsDAO`: the title by type + local id across public
  official lists, the rank computed like `ListMembershipDAO`, `NULL` when the list isn't numbered, plus the viewer's save
  time). Hidden official lists are left out, for their owner too (it is in their own lists in the sheet).
- **The add-to-list sheet stays your own lists.** Admins still see the official lists they own as normal checkable rows. Under
  the rows, one quiet read-only line for saved official lists with the title that you don't own: "Also in your saved lists:
  IMDb Top 250 (#12), AFI 100", each a link, no checkboxes. On the title page and in a poster's sheet (`GET /tile/lists`), from
  the same interceptor and query (`OfficialTitleListsInterceptor`).
- **In place:** the toggle posts to `POST /list/{id}/saved` (`saved=true|false`, the state asked for, never "toggle"); with
  `X-Requested-With: fetch` it answers JSON and `saved-lists.js` flips every toggle of that list on the page, reorders the
  Official section, refreshes the Lists tab's My lists from a fresh copy of the page, and shows a toast ("Saved "IMDb Top 250".
  It's first in Official lists now."). A 429 shows the server's message. Without JS it is a plain POST that comes back to the
  page (the Referer) with a flash message. The script loads from the nav (like `inplace.js`), so a row swapped in by Discover's
  Movies / TV switch works too.
- **API:** `PUT` / `DELETE /api/v1/lists/{id}/saved`, `GET /api/v1/lists/saved`, `saved` on official lists and `officialLists`
  on title details ([api.md](../api.md#saved-lists)). The JSON home (`GET /api/v1/home`) is unchanged: its `your_lists` row is
  still only your own lists.

### Saved lists stay in Official lists only (2026-11-24)

The user: "if I pin an official list I don't think it needs to show up under my lists, it being pinned under official lists is
fine". My lists (Lists tab) and the home "Your lists" row show only lists you made. A saved list leads the Official lists row
on the Lists tab, on Discover and on `/lists/official` (unchanged), with your progress and the Saved toggle; the title page
chips and the add-to-list sheet's "Also in your saved lists" line are unchanged too. An admin's own official list is in My
lists because they made it. `saved-lists.js` no longer refreshes My lists after a save (nothing there changes).

## Official list categories (2026-12-06)

The user approved on 2026-12-06: sort the official lists so `/lists/official` "isn't crammed", and make the 19 "… Movies in
Order" series lists official under their own category. 21 official lists plus 19 series lists would be 40 cards in one grid.
Code: `customlist/official/OfficialCategory.kt` (`OfficialCategory`, `OfficialCategoryRule`), `official/category/`
(handler + `POST /list/{id}/official/category`), `official/browse/OfficialListsPageView.kt`, `templates/lists-official.html`,
`fragments/official-lists.html`, `static/official-lists.{css,js}`. Migration `V1146`.

- **Five categories, one per list:** `best` (Best of all time), `genres` (Genres & themes), `people`, `series` (Series in
  order), `tv`. **Stored on the official mark** (`official_lists.category`, nullable, `CHECK`ed), because a category only means
  something while the list is official: un-marking deletes the row and forgets the pick; re-marking starts from the name again.
- **Unset = derived from the name, nothing hard-coded per list** (`OfficialCategoryRule.derive`, first match wins): "in Order",
  "in Release Order", "Chronological", "Timeline Order", "Trilogy" → series; TV, television, shows, sitcoms, series → tv
  (after series, so "MCU Chronological Order - Films + Series" stays a series list); a genre or theme word (horror, comedies,
  laughs, Christmas, Hallmark, Disney, Pixar, animated, family, thriller...; whole words, so "Star Wars" isn't "war") → genres;
  a person's name, 2-3 capitalised words after "Best / Top N / Greatest / Essential" and before "Movies / Films" ("Best Tom
  Hanks Movies"), or before "'s Best" ("Tom Hanks' Best Movies"), with common non-name words ruled out ("Best New York
  Movies", "Best Classic Hollywood Movies") → people; everything else → best (AFI, IMDb, Rotten Tomatoes, the consensus lists,
  "Movies Every Guy Needs to See"). Genres come before people so "Best Hallmark Christmas Movies" isn't read as a person.
  The real list names are the unit test (`OfficialCategoryRuleTest`). A list the rule gets wrong is fixed by an admin, once.
- **The page:** tabs at the top, **All · Best of all time · Genres · People · Series in order · TV**, each with its count;
  a tab with no lists is hidden. Pills in one line that scrolls sideways on phones (six tabs don't fit at 360px, and wrapping
  them would take two lines). **All** is one row per category like Home's rows (heading = the long name, "Genres & themes";
  "See all N" opens the tab), with **your saved lists first in their own "Saved" row** (since 2026-12-07 it has "More" like the others, opening a
  **Saved** tab, `?category=saved`, right after All, shown only when something is saved; user: "the saved ones don't have an
  arrow to click more"); the category rows then keep their usual
  order (most recently active), since saved lists are already up top. A **tab** is that category as a grid, saved lists
  first, as the whole page was before. `?category=series` is the tab; `?type=movie|tv` (Discover's "See all") is kept on
  every tab. An unknown or empty category shows All.
- **All can be one grid: Sections | Grid (2026-12-07).** User: "I do want a see all where it's not just in those categories so I
  can easily scroll through. The categories make it a little hard sometimes, but I still like that." A small segmented
  switch at the top right of the All view (only there, also logged out): **Sections** (default, the rows) and **Grid**
  (`?view=grid`): every official list in one `official-grid` with the same cards as a tab, saved lists first, then the
  handler's usual order. The Movies / TV `type` filter is kept (`?view=grid&type=tv`). It applies in place and replaces the
  URL like the tabs (`view-swap.js`, links group `view`), so reload and Back from a list keep it, and one Back leaves the
  page. A category tab or the Saved tab ignores `view=grid`; the All tab's link goes back to Sections. In
  `OfficialListsPageView`: `allGrid`, `showRows` (rows only), `isAll` still means "the All tab is open" (the switch).
  Signed in, the grid's cards open `/list/{id}?from=official&cat=grid` (`OfficialListOrigin.grid`), so the list's
  "← Official lists" goes back to the grid, not to Sections.
- **Tabs and "See all" apply in place and replace the URL** (`view-swap.js`, region `#officialView`, links group
  `category`): they change how the same page is shown, so one Back leaves the page ("One Back leaves the page",
  [navigation-and-reloads.md](navigation-and-reloads.md#one-back-leaves-the-page-filters-replace-navigation-pushes-2026-11-23)).
  `official-lists.js` runs the rows' arrows after every swap, and after a Save / Saved toggle (`saved-lists.js` now fires
  `list:saved`) it re-reads the page and replaces, adds or removes the Saved row; the toggles themselves still flip at once.
- **Admins pick the category.** "Make official" in the list's "⋯" menu now opens a small dialog: the five categories as
  radio choices with the name's one picked and marked "Suggested", the old confirmation's text above them, and a "Make
  official" button (the dialog replaces the `confirm()`). An official list's menu gets **"Category…"** (same dialog, "Save"),
  above "Remove official". Both save in place (`data-inplace="#listRegion"`, the dialog sits inside the region so it comes
  back with the new state) with a flash: "Moved to Series in order." Picking always stores the choice, even the suggested
  one, so a later rename doesn't move the list by surprise; the API's `"auto"` clears it.
- **Discover:** the Official lists row keeps the headline lists and **leaves out series**; a **"Movie series in order"** row
  ("Series in order" in TV mode) follows it with the series lists, with the same Movies / TV filter and saved-first order.
  Both rows come from one lazy load (`DiscoverOfficialListsAdvice`), so the landing still runs one lists query, and none on
  the grid or row fetches. The Official row's "See all N" counts every official list of the mode (its page has them all);
  the series row's opens the Series tab.
- **The Lists tab's Official row leaves out series too**, and a quiet line under it, **"Movie series in order · 19 lists →"**,
  opens the Series tab. A line rather than a second row: the row exists to keep "My lists" near the top (see above), and a
  link at the end of the row would be off-screen on a phone. If every official list were a series list, the row shows them
  under the "Series in order" heading instead. "See all N" counts every official list.
- **API:** official lists carry `category` (`GET /api/v1/lists/official`, `/lists/{id}`, `/lists`; `null` on ordinary
  lists); admin tokens set it with `officialCategory` on `PATCH` (and on `POST` / `PATCH` with `isOfficial: true`), `"auto"`
  to clear it ([api.md](../api.md#official-lists)). So marking a series list official through the API files it under
  Series with no extra field.

## Share links: official lists open without logging in (2026-12-06)

The user asked on 2026-12-06 to share the official lists with people who have no account: "they can see the movies in
list but if clicked on it would have to be logged in", and, so visitors cost nothing, "if they click on movie and aren't
logged in it should prompt them to a login, that way [it] doesn't use api things. So say picture/title stuff can load like
I'm scrolling the list". Code: `customlist/share/` (`ListSharePolicy`, `SharedListRepository`, `SharedListPage`,
`SharedListAccess`, `ListShareInterceptor`, `ShareViews.kt`, `SharePreviewController`, `SharePreviews.kt`,
`PreviewImageRenderer`), `user/login/LoginNext.kt`, `templates/list-shared.html`, `fragments/share.html`,
`static/share.{css,js}`. No migration.

- **One rule, `ListSharePolicy.isShareable`: official and public.** A hidden official list stays private, an ordinary
  public list still needs a login. The facts come from one query (`SharedListRepository.facts`), and the security rule, the
  logged-out page, the preview image and the Share button all ask the policy, so they never disagree.
- **Same URLs, no new links to learn:** `/lists/official` and `/list/{id}`. Logged in, both pages are exactly as before plus
  a **Share** button. Logged out, they are read-only:
  - `/list/{id}` is a lean page (`list-shared.html`): the site's name and a "Log in" button instead of the nav, the list's
    name, the Official badge, "30 movies", a one-line "Log in to mark what you've seen..." note, and the poster grid with
    rank, title and year. No quick actions, progress, ratings, owner, suggestions or anything else about anyone.
  - `/lists/official` keeps its tabs and rows with plain cards (no "N/M seen", no Save toggles, no Saved row); a card opens
    the list's own public page.
  - **Every tap on a title goes to the login page**, which comes back to the list after signing in (`/login?next=/list/12`;
    `LoginNext` keeps only a same-app path, never the login or logout pages, and a wrong password keeps it).
- **No API quota for visitors.** The logged-out list page is two local queries (`SharedListRepository`: the list and its
  stored titles, years and poster paths). No TMDB or MDBList call, no progress, no suggestions; the posters load from
  TMDB's image CDN (`image.tmdb.org`, not the API, no key) with `loading="lazy"` as you scroll, like the signed-in grid. The
  signed-in list controller isn't even called (`GetListDetailController` hands a signed-out request to `SharedListPage`
  first). Title pages, suggestions and everything else stay login-only, so a visitor can't reach anything that calls an
  API. A test walks a visitor through the list, its preview, `/lists/official` and title taps with mocked API clients and
  checks they are never called (`AnonymousShareViewNoApiCallsTest`).
- **The Share button** sits in the title row (list page: after Save; `/lists/official`: beside the heading), a pill like Save,
  icon only on phones. It opens the phone's share sheet (`navigator.share` with the title, "30 movies · Ratelog" and the
  link); where there is none (most desktop browsers) it copies the link and says "Link copied"; if copying fails too, a
  toast shows the link to copy by hand. On `/lists/official` it shares the open tab (`?category=series`). Static `share.js`,
  one delegated listener, so the in-place list header keeps it working.
- **Link previews** (iMessage, WhatsApp, Slack, Discord...): Open Graph and Twitter card tags with absolute URLs (the app
  trusts Railway's forwarded host and scheme), title = the list's name, description = "30 movies · Ratelog", and a
  **1200x630 PNG** (`GET /list/{id}/preview.png`, `GET /lists/official/preview.png`): the first five posters side by side on
  the app's dark background, the name and the count under them, an accent line at the bottom; empty slots are the app's
  empty cover gradient, so a list without posters still gets a plain card. `/lists/official` shows the first cover of five
  official lists with "Official lists" / "21 curated lists · Ratelog". Drawn with Java2D from stored poster paths only
  (posters from the image CDN, `w342`), kept in memory (64 images, versioned by the name, size and first posters, so a
  changed list gets a new URL `?v=...`), at most two drawn at once; `Cache-Control: public, max-age=3600` with an ETag. A
  preview whose posters all failed isn't kept, so the next unfurl tries again. The text needs the JRE's fonts: the runtime
  image (`eclipse-temurin:21.0.13.1_2-jre-alpine`) has fontconfig and DejaVu (checked 2026-12-06); without fonts the image
  would be drawn without text rather than failing.
- **Signed in**, a shareable list's page gets the same tags and button from `ListShareInterceptor` (no extra query: it
  reads the list and `listOfficial` the page already loaded), so a link copied from the address bar unfurls too.
- *(Superseded by [Share links for your own lists](#share-links-for-your-own-lists-secret-links-2026-12-07): personal lists
  get a secret `/s/{token}` link instead, `ListSharePolicy` is unchanged and the reserved fact is gone.)*
  **Personal lists later:** the policy has a reserved `sharedByOwner` fact. Sharing a personal list would be a per-list
  "Share" switch for its owner (one column on the list, read in the same facts query) and one `||` in `isShareable`; the
  views, the security rule, the preview and the button already go through the policy. Not built: only official lists
  are shareable today.

## Share links for your own lists: secret links (2026-12-07)

The user, 2026-12-07: "I want to be able to share a link of my private list to someone (who doesn't have an account) and it
show up similar to someone who doesn't have an account like official lists", then "I'd want it to still have the normal
share button still. Yeah I like the turn off and new link too. I like 'A list by andre', and can include the list name and
order and details of the list. Not rating or seen marks." Code: `customlist/share/link/` (`ShareLinkHandler`,
`ShareLinkController`, `ShareLinkPageController`, `ListShareLinkRepository`, `ShareLinkToken`), `OwnerShareView` in
`ListShareInterceptor`, `SharedListPage.renderLink`, `templates/fragments/share-link.html`, `share-link-gone.html`,
`list-shared.html`, `static/share.{js,css}`. Migration `V1153` (`list_share_links`).

- **A secret link, not a public `/list/{id}`.** `ListSharePolicy` is unchanged: a private (or ordinary public) list's own page
  still sends a visitor to the login page, so sequential ids reveal nothing, and the list stays out of profiles, Community,
  search and everyone else's API. Only someone holding `/s/{token}` sees it.
- **The same Share button, in the same spot** (title row, after Save), on every list of the owner that isn't already
  shareable as an official public list (private lists and ordinary public ones: their `/list/{id}` needs a login, so they
  get a secret link too; an official public list keeps sharing `/list/{id}`). The first tap makes the link
  (`POST /list/{id}/share-link`, `fetch`), then opens the share sheet or copies it ("Link copied"), like official lists. A
  second tap sends the same link. If Safari refuses to share or copy after the round trip, a toast says "Link ready. Tap
  Share again to send it." (the link is on the button by then, so the next tap works).
- **Manage the link in the list's "⋯" menu** (works the same on laptop and iPhone, keeps the title row to two buttons):
  while a link exists the menu shows "Link sharing: On / Anyone with the link can see this list.", then **New link** and
  **Turn off**, above Delete. Both are in-place forms (`data-inplace="#listRegion"`, no reload). New link copies the fresh
  link once the header is swapped in (Safari gets it as a `ClipboardItem` promise during the tap) and says "New link copied.
  The old one no longer works." (or "... Tap Share to send it." when copying isn't allowed). Turn off's toast: "Link sharing
  is off. The old link no longer works." Hidden while sharing is off (nothing to manage); the Share button's first tap shows it.
- **The visitor's page** is the official lists' read-only page (`list-shared.html`) at `/s/{token}`: the list's name, "A list
  by {username}" (accounts have no display name; the username is what Community shows) after the owner's profile picture or
  initial (2026-12-20, served through `/s/{token}/avatar`:
  [community-and-accounts](community-and-accounts.md#the-owners-picture-on-a-share-link-2026-12-20)), the count, and the titles in list
  order with posters, years and ranks. Lists have no description field, so "details" are the count and the ranks. Never the
  owner's ratings, seen marks, progress, email or anything else: the page is built from the list's stored titles only. Every
  title goes to `/login?next=/s/{token}` and comes back after signing in. Stored data only: no TMDB or MDBList call.
- **Signed in, someone else** opening the link gets the same read-only page with the app's own header, and the titles open
  their pages. **The owner** is sent to the list's own page.
- **Turned off, replaced or unknown:** "This link was turned off or doesn't exist" with "Ask the person who sent it for a new
  link." (`404`), the same page and words for every case, so it never says whether a list exists.
- **Link previews** as for official lists (Open Graph tags, the 1200x630 poster image), at the link's own URLs
  (`/s/{token}`, `/s/{token}/preview.png`); the image only answers while the link is on and is revalidated on every fetch
  (`Cache-Control: no-cache, private` + ETag), so turning a link off stops its preview at once.
- **Token design:** 128 random bits (`SecureRandom`), base64url without padding (22 characters). One row per list in
  `list_share_links` (deleted with the list): the token itself, kept so the Share button and the API can hand out the same link
  again, and its SHA-256 (unique index) that visitors are looked up by, then a constant-time compare of the found token.
  Storing only a hash would mean the owner could never re-share the link without making a new one.
- **API:** `shareLink` on `GET /api/v1/lists/{id}` (owner only), `POST /api/v1/lists/{id}/share-link` (always a new link:
  create or rotate) and `DELETE` (turn off). See [api.md](../api.md#share-links).

## Lists name titles in your language, share views too (2026-12-07)

A review on 2026-12-07 found list pages showing original-language titles ("千と千尋の神隠し" for Spirited Away, "El laberinto
del fauno") while title pages, tiles, Ratings and the Watchlist show the English ones. The list page and the share views read
the original title; everything else reads the stored translation. Code: `customlist/titles/` (`ListTitleNames`,
`ListTitleTranslationsBackfill`, `MissingTranslationsRepository`), `GetListDetailHandler`, `SharedListRepository`,
`SharedListPage`, `MoveListItemController`; bulk lookups `findTitles` on `MovieDescriptionRepository` /
`TvDescriptionRepository`. No migration.

- **One rule for every list view: the title in the viewer's metadata language, else English, else the original title**
  (the Watchlist's and the API's rule). It covers the list page and its tiles (signed in, official or not), Sort by title,
  the Edit order toast, the logged-out official list page (`/list/{id}`), secret links (`/s/{token}`) and the image they
  are drawn from. The title page shows no original-title line, so lists don't either.
- **Signed-out views use the list owner's metadata language** (a visitor has none; the owner is the one who shared it). A
  signed-in visitor of a secret link gets their own. The preview image's text is the list's name and count, so it is
  unchanged; official list cards show covers only.
- **Stored data only, two queries per list** (one per type: the asked language's row, else English, `DISTINCT ON`), no
  TMDB call, so the logged-out pages still cost no API quota (`AnonymousShareViewNoApiCallsTest`). The API already named
  list items this way, so its fields are unchanged.
- **Translations are stored when a title is first stored** (title page, `MediaImporter.ensure` on every add from tiles,
  the API, suggestions and quick add). A title whose lookup failed then has none, and the daily sync only revisits active
  titles, so **a backfill** (`ListTitleTranslationsBackfill`, ten minutes after start, then daily) fetches the translations
  of list titles that have none: at most 100 per type per run, re-checked before saving, at the background TMDB pace, and
  it stops at once without a TMDB key. Once every list title has its translations a run is two queries and no TMDB call.

## A search box on the Official lists page (2026-12-13)

The box that narrows the official lists by name sits under the category tabs, sharing its line with the Sections | Grid
switch on the All tab. It filters the cards that are on the page, in the browser, as you type. The decision, what it
looks like and the one limit (a Sections row shows at most 20 cards per category) are written once, with the in-list
box, in [lists.md](lists.md#two-search-boxes-one-for-the-lists-one-inside-a-list-2026-12-13).

