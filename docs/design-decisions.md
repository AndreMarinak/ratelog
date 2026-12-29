# Design decisions

Why this fork is built the way it is. Newest decisions go at the bottom of each section. Related: [roadmap.md](roadmap.md), [bugs-and-issues.md](bugs-and-issues.md), [api.md](api.md).

The decisions live in topic files under `docs/decisions/`. Find files in [code-map.md](code-map.md). Read this index, then open only the topic files your change touches.

## Topics

- [Product, conventions and deploy](decisions/platform-and-deploy.md): why this is a Ratelog fork, migration numbering (`V1000+`), worktrees and tests, the full test matrix on a Linux box (2026-12-07), and the Railway deployment settings, including gzip and content-hashed, year-long cached static files (2026-12-07).
- [API and external data](decisions/api-and-external-data.md): the `/api/v1` security chain, tokens, batch import and title matching, plus the MDBList scores and the Rotten Tomatoes link.
- [Security and limits](decisions/security-and-limits.md): the 2026-12-07 per-account TMDB slots (lazy rows apart from pages, a per-account share of the budget), the 2026-12-07 API token safety pass (a new password revokes tokens, admin revoke-all, assistant rules in the guide, request body cap, official names locked, password to create a token, one reading of a username for the sign-in lock), the 2026-12-06 limits pass (one TMDB budget, no TMDB calls in transactions, sign-in lock per account and address with known devices, client address strategy, per-account API limits, list item cap) and the 2026-11-23 hardening pass (sessions, sign-in throttling, rate limits, import limits, headers, cookies, pinned dependencies).
- [Ratings](decisions/ratings.md): quick ratings, tags, the Ratings tab and its filters, TV ratings by season, movie ratings saving in place, ratings loading as you scroll, and private ratings with the audit of every place a rating can reach another account (2026-12-19).
- [Watchlist and Seen](decisions/watchlist-and-seen.md): Seen versus Watchlist, TV auto-status, upcoming titles, the follow bell, the Watchlist page, rewatching, the rewatch log (Watched again), and What fits tonight (the Watchlist's Length / Genre / Year / Sort bar).
- [Posters and tiles](decisions/posters-and-tiles.md): quick actions on every poster, rate and add to list from a tile, "Rate it?" after Seen, poster sizes and badges, the poster ladder (★ › eye › ☰ in one badge spot).
- [Lists](decisions/lists.md): the add-to-list sheet, list progress and filters, tick-off mode, the Lists tab, the compact list header, "Suggested for this list" (its More opens a grid like Discover's), Surprise me (also on the Watchlist), and the two search boxes - the official lists by name and the titles inside a list (2026-12-13). List order, numbered lists, reorder mode and the viewer's Sort (2026-11-23) are in the middle of [Title pages](decisions/title-pages.md#series-and-more-like-this-on-title-pages-2026-11-23).
- [Official and saved lists](decisions/official-and-saved-lists.md): official lists (table, visibility, admin switch, ordering, Discover row), saving an official list, categories (tabs on /lists/official, the series row), share links (official lists open without login, Share button, link previews; secret links to your own lists, 2026-12-07), list titles in your language (2026-12-07), and the search box that narrows the official lists (2026-12-13). Hidden (private) official lists (2026-11-23) are in the last bullets of the [Title pages](decisions/title-pages.md#series-and-more-like-this-on-title-pages-2026-11-23) series section.
- [Home, Discover and search](decisions/home-and-discover.md): the Home dashboard and "Recommended for you", Discover rows, filters and streaming services, search results and infinite scroll, and live results under the header search while typing (2026-12-27).
- [Title pages](decisions/title-pages.md): desktop and phone layouts, trailers, where to watch, series and "More like this", and back links. The series section also holds the list order / Numbered / Sort and hidden official list decisions.
- [People and credits](decisions/people-and-credits.md): director, writers, cast, age rating and tagline on title pages, person pages and People in search.
- [Community and accounts](decisions/community-and-accounts.md): the People page, Follow buttons, the Manager role, profile pictures and Admin > Users.
- [Stats](decisions/stats.md): the "your year in movies" page and its API.
- [Navigation, UI shell and page reloads](decisions/navigation-and-reloads.md): "one Back leaves the page", the audit table of what saves in place versus reloads, header and navigation, modals and sheets, an official list remembering it was opened from Official lists (2026-12-07).

## How to add a decision

1. Append it to the matching topic file above, under its own `##` heading with the date, for example `## Rewatch: the watchlist is independent of Seen (2026-11-24)`. Newest goes at the bottom.
2. Quote the user's request (with the date), then give the data and the trade-off: **why**, not only what.
3. If no topic file fits, create `docs/decisions/<topic>.md` (one `#` title, aim for 50 to 200 lines) and add a one-line entry to the list above.
4. If you add an action that saves in place or reloads, also add a row to the audit table in [navigation-and-reloads.md](decisions/navigation-and-reloads.md#when-the-page-reloads-audit-2026-11-23).
5. Link to a decision with the file and the heading anchor, for example `decisions/stats.md#stats-your-year-in-movies-2026-11-23`. Run `python tools/check-doc-links.py` before you commit; it must report 0 broken links.
