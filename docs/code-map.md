# Code map

Read this first to find files; then read only line ranges. Paths are relative to `src/main/kotlin/org/ratelog/` (**K**),
`src/main/resources/templates/` (**T**), `src/main/resources/static/` (**S**), `src/test/kotlin/org/ratelog/` (**Test**),
`tools/uitest/suites/` (**UI**). Decisions: `docs/decisions/<topic>.md` (index in [design-decisions.md](design-decisions.md)).
Keep this file current (CLAUDE.md, Documentation table). Map of master as of 2026-12-07.

## How a feature is laid out

Vertical slice, one package per use case: `Controller` (HTTP, builds the model) -> `Handler` (the logic, returns a result or a
`...Error`) -> `Repository` (interface) -> `RepositoryImpl` + `DAO` (Spring Data JDBC). Example: `watchlist/seen/ToggleSeenController`
-> `ToggleSeenHandler` -> `MediaStatusRepository`. View records sit next to the handler (`...View.kt`). Packages nest by area
(`customlist/order/move/`), and `web/` subpackages hold controllers and view helpers.
- **Templates:** pages in T root, shared pieces in `T/fragments/` (one fragment per file, same name as its JS/CSS in S).
- **Static:** one JS and one CSS per widget in S (`title-page.js` + `title-page.css`); plain scripts, no bundler.
- **Texts:** `src/main/resources/messages*.properties` (English is `messages.properties`; 8 other languages).
- **Migrations:** `src/main/resources/db/migration/V*.sql`. **Tests:** Test mirrors K package for package; fakes in `Test/test/`.
- **Run one test class:** `C:/Users/amari/tools/apache-maven-3.9.11/bin/mvn -B -ntp test -Dtest=ToggleSeenHandlerTest` (no DB needed;
  after merging use `clean package`). Browser suites: `node tools/uitest/run.js --base http://localhost:PORT --suite seen`.
- **Browser test tooling:** `tools/uitest/run.js` (runner, `--engine chrome|webkit`), `tools/uitest/lib/` (`browser.js` steps
  and helpers, `api.js` seeding / snapshot, `pwcompat.js` the Puppeteer-shaped Playwright wrapper for WebKit, `gate.js` the
  gates' plumbing), `suites/`, `webkit-taps.js`, `gates/` (release gates: `official-back`, `official-grid`, `list-search`, `asset-sweep`); `tools/boxmatrix/` (`matrix.sh` laptop side,
  `box-side.sh`, `summary.py`) runs all of it on the Linux box. See [testing.md](testing.md).
- API controllers are separate from the HTML ones and live under `K/api/<area>/Api*Controller.kt`, reusing the same handlers.

## Feature areas

| Area | K packages / main classes | Templates (T) | Static (S) | Test | Decision doc | UI suite |
|---|---|---|---|---|---|---|
| Movie ratings | `movie/rating/{add,update,delete,tile}` (`AddRatingController/Handler`, `UpdateRatingController`, `DeleteRatingController`), `RatingScores.kt`, `movie/top` (`TopMovieController`, `/movies`) | `movies.html`, `fragments/rate-movie-modal`, `delete-movie-rating-modal`, `rate-slider`, `quick-rating`, `ratings-switch` | `slider.js/css`, `rating-mode.js`, `ratings.css`, `ratings-filters.js` | `movie/`, `RatingScoresTest` | ratings | tilerate |
| Ratings tab, unrated-seen | `ratings/RatingsTabController` (`/ratings`), `ratings/unrated/GetUnratedSeenHandler`, `ratings/scroll` | `ratings-unrated.html`, `fragments/ranking-scroll` | `ranking-scroll.js`, `ratings-unrated.js/css` | `ratings/` | ratings | - |
| TV + seasons | `tvshow/detail` (`DetailTvShowController`), `tvshow/rating/{addseason,updateseason,deleteseason,show}` (`RateShowController`, `RateShowHandler`, `TvTileRateHandler`), `tvshow/top`, `tvshow/premieres` | `tvshows.html`, `tvshow-detail.html`, `fragments/rate-tvshow-modal`, `rate-show-modal`, `delete-tvshow-rating-modal` | `tv-seasons.js`, `tv-rating.css` | `tvshow/` | ratings | title |
| Seen / status / watchlist | `watchlist/seen` (`ToggleSeenController/Handler`, `SeenState`, `ReleaseRules`, `StatusJsonController`, `QuickWatchlistJsonController`, `TitleActionsView`, `TileActionsView`), `watchlist/{setstatus,entry,getwatchlist,getstatus,move,quickadd,autowatched}` (`WatchlistController`, `SetWatchStatusHandler`, `MarkWatchedOnRatingHandler`, `getwatchlist/LegacySeen` rated titles with no status for the Seen tab) | `watchlist.html`, `fragments/title-actions` | `title-actions.js`, `tile-actions.js/css` | `watchlist/` | watchlist-and-seen | seen |
| Watchlist filters (What fits tonight) | `watchlist/tonight` (`TonightFilters` params `len` / `genre` / `decade` / `year` / `sort`, `TonightView` filter + sort, `TonightBarViews` menus, `TitleRuntimes` bulk lengths from `title_extras` + `TitleRuntimeFiller` = `stats/StatsRuntimeFiller`); used by `GetWatchlistHandler`, `WatchlistController`, `PickFromWatchlistHandler` | `watchlist.html` (fragment `tonight`, menus from `fragments/browse-bar :: browseMenu`) | `tonight-bar.css`, `browse-bar.js/css`, `watchlist.js` (count) | `watchlist/tonight` (fake `InMemoryTitleRuntimeRepository`) | watchlist-and-seen | tonight |
| Rewatch log | `rewatch/{log,delete}` (`LogRewatchController`, `LogRewatchHandler`), `rewatch/RewatchRepository` | in `fragments/title-actions` | `title-actions.js` | `rewatch/` | watchlist-and-seen | seen |
| Custom lists | `customlist/{create,createwithitem,update,delete,additem,removeitem,getlistdetail,browse,membership}` (`GetListDetailController` `/list/{id}`, `ListsPageController` `/lists`, `SetListMembershipController`), `CustomList*.kt`, `ListSummary*.kt` | `lists.html`, `list-detail.html`, `fragments/list-card`, `list-header`, `create-list-modal`, `edit-list-modal`, `delete-list-modal`, `add-to-list-modal` | `list-header.js/css`, `list-membership.js/css`, `list-filter.js` | `customlist/` | lists | seen |
| Search boxes for lists | no Kotlin: `fragments/list-search` is included by `lists-official.html` (`box('lists', ...)`), `list-detail.html` and `list-shared.html` (`box('titles', ...)`) | `fragments/list-search` | `list-search.js/css` | `customlist/search/ListSearchTemplatesTest` | lists | gate `list-search` |
| Numbered / ordered lists | `customlist/order/{move,numbered,setorder,sort,web}` | `fragments/list-order` | `list-order.js/css` | `customlist/order` | lists | - |
| List progress / tick-off | `customlist/progress/{addunseen,markall,web}`, `GetListProgressHandler` | `fragments/list-progress` | `list-tick.js`, `list-progress.css` | `customlist/progress` | lists | seen |
| Surprise me (random pick) | `surprise/` (`SurprisePicker`, `SurpriseTitleLoader`, `fromlist/PickFromListController/Handler` `/list/{id}/surprise`, `fromwatchlist/PickFromWatchlistController/Handler` `/watchlist/surprise`, `web/SurpriseCard`) | `fragments/surprise` (button, sheet, card); included in `fragments/list-progress`, `watchlist.html`, `list-detail.html` | `surprise.js/css` | `surprise/` | lists | surprise |
| List suggestions | `customlist/suggest/{add,web}` (`ListSuggestionsController` row + `view=grid`, `GetListSuggestionsHandler`, uses `TtlCache`) | `fragments/list-suggest` (`row`, `grid`) | `list-suggest.js/css` (the grid reuses Discover's `browse.css`) | `customlist/suggest` | lists | listsuggest |
| Official lists | `customlist/official/{browse,category,mark,web}` (`OfficialListsPageController` (All tab: `?view=grid` Sections | Grid switch), `SetListOfficialController`, `SetOfficialCategoryController`; `web/OfficialListVisibilityInterceptor`; `web/OfficialListOrigin` + `OfficialListBackLinkInterceptor` + `OfficialOriginRedirectInterceptor`: "← Official lists" kept in the list URL, `?from=official&cat=`, `cat=grid` for the All grid) | `lists-official.html`, `fragments/official-lists` | `official-lists.css`, `list-origin.js` (keeps the origin on the list page's links) | `customlist/official` | official-and-saved-lists | - |
| Share links (public views) | `customlist/share` (`ListSharePolicy` decides what's shareable, `SharedListAccess` in `SecurityConfig`, `ListShareInterceptor` (+ the owner's `OwnerShareView`), `SharePreviewController` + `PreviewImageRenderer` for `/list/{id}/preview.png`), `customlist/share/link` (private lists' secret links: `ShareLinkHandler`, `ShareLinkController` `/list/{id}/share-link[/new,/off]`, `ShareLinkPageController` `/s/{token}` + preview, `ListShareLinkRepository`, `ShareLinkToken`; API in `ApiListController`), `user/login/LoginNext` (return after login) | `list-shared.html`, `share-link-gone.html`, `fragments/share`, `fragments/share-link` | `share.js/css` | `customlist/share`, `customlist/share/link`, `user/login` | official-and-saved-lists, security-and-limits | sharelinks |
| List title names (localized) | `customlist/titles/` (`ListTitleNames`: viewer's language, else English, else original, used by `GetListDetailHandler`, `SharedListRepository`, `MoveListItemController`; `ListTitleTranslationsBackfill` + `MissingTranslationsRepository`), `findTitles` on `movie/MovieDescriptionRepository`, `tvshow/TvDescriptionRepository` | - | - | `customlist/titles`, `customlist/share/SharedListRepositoryImplTest` (fake `InMemoryMissingTranslationsRepository`) | official-and-saved-lists | sharelinks |
| Saved lists | `customlist/saved/{browse,intitle,set,web}` (`SetListSavedController`, `GetSavedListsHandler`) | `fragments/saved-lists` | `saved-lists.js/css` | `customlist/saved` | official-and-saved-lists | savedlists |
| Search (+ year menu) | `search/` (`SearchController` also serves `/`, `SearchHandler`, `SearchYearMenu`, `SearchYearFilter`), `search/trending`, `person/search` | `search.html`, `fragments/search-people` | `search.js`, `search-type.js`, `search-results.css`, `search-people.css` | `search/` | home-and-discover | - |
| Discover / browse | `browse/` (`TmdbBrowseClient`, `BrowseQueryBuilder`, `BrowseParamParser`, `BrowseFilters`, `TtlCache`), `browse/discover` (`DiscoverController` `/discover`, `GetDiscoverRowsHandler`, `BrowseRedirectController`), `browse/web` | `discover.html`, `fragments/discover-rows`, `browse-bar` | `discover.js/css`, `browse.js/css`, `browse-bar.js/css` | `browse/` | home-and-discover | - |
| Home + recommendations | `home/` (`TmdbDiscoverClient`, `HomeRepository`), `home/dashboard/GetHomeDashboardHandler`, `recommendations/{foryou,related,web}` (`ForYouRowController`, `RelatedTitlesController`, `TmdbRecommendationsClient`) | `fragments/home-dashboard`, `for-you`, `title-related` | `home.js/css`, `for-you.js/css`, `title-related.js/css` | `home/`, `recommendations/` | home-and-discover | home, recs |
| Title pages (credits, scores, trailers) | `movie/detail/DetailMovieController`, `tvshow/detail`, `extras/` (`GetTitleInfoHandler`, `TitleExtrasRefresher`, `TmdbExtrasClient`, `TrailerSelector`, `mdblist/`, `TitleCredits`) | `movie-detail.html`, `tvshow-detail.html`, `fragments/title-info`, `title-credits`, `title-providers`, `title-actions` | `title-page.js/css`, `title-info.js/css`, `title-credits.js/css` | `extras/`, `movie/` | title-pages | title |
| Person pages | `person/` (`TmdbPersonClient`, `Filmography`), `person/detail` (`GetPersonHandler`), `person/detail/web/PersonController` | `person.html` | `person-page.js/css` | `person/` | people-and-credits | - |
| Stats | `stats/` (`GetStatsHandler`, `StatsCalculator`, `StatsDAO`), `stats/web/StatsController` | `stats.html` | `stats.css`, `breakdown.js/css` | `stats/` | stats | - |
| Tags | `tag/{create,update,delete,assign,unassign,replace,list,detail,title}` (`TagsPageController`, `TagDetailController`) | `tags.html`, `tag-detail.html`, `fragments/tags` | none (plain forms; CSS in `components.css`) | `tag/` | ratings | - |
| Community / follow / profile | `feed/` + `feed/community/{people}` (`CommunityController`), `user/profile` (`ProfileController`), `user/{follow,togglefollow,search}`, `movie/togglefollow`, `tvshow/togglefollow` | `community.html`, `profile.html`, `fragments/community-people`, `follow-button` | `community-people.css`, `follow-button.js`, `follow.css`, `usersearch.js` | `feed/`, `user/` | community-and-accounts | - |
| API + tokens + AI guide | `api/` (`ApiController`, `ApiModels`, `ApiErrors`, `ApiSecurityConfig`, `Api*Controller` per area), `apitoken/{create,revoke,admin}` (`admin`: Admin > Users' "Revoke API tokens"), `ApiSettingsController`, `ApiGuide.kt`; `ApiBodyLimitFilter` (413 `body_too_large`), `ApiConnectionController` (`/api/v1/me/connection`) | `api-settings.html`, `fragments/api-guide` | `api-guide.js/css` | `api/`, `apitoken/` | api-and-external-data | - |
| Import | `import/letterboxd/` (`LetterboxdImportController`, `LetterboxdCsvParser`, `LetterboxdImportRunner`, `LetterboxdImportLimits`); batch import is in `api/` | `fragments/letterboxd-import-modal` | `modal.js` | `import/` | api-and-external-data | - |
| Admin / config | `usage/` (Admin > Usage), `config/` (`ConfigurationController`, `GeneralConfig*`, handlers), `system/` (`AdminPasswordBootstrap`, `FeatureFlagsAdvice`, `TmdbApiKeyEnvOverride`), `tmdb/DailyJobToSyncMetadata` | `admin/configuration.html`, `admin/usage.html`, `fragments/admin-create-user-modal` | `confirm.js`, `usage.css` | `config/`, `system/` | platform-and-deploy | - |
| Users / login / security | `user/{login,create,edit,delete,addaccount,listusers,changelang,changemetadataLang}`, `SecurityConfig.kt`, `security/`, `i18n/UserLocaleInterceptor`, `annotations/CurrentUser` | `login.html`, `account-add.html`, `fragments/edit-user-modal`, `nav`, `head` | `nav.js/css` | `user/`, `security/` | community-and-accounts, security-and-limits | - |
| Tile / poster actions | `tile/` (`TileListSheetController` `/tile/lists`, `TileMarks*` (list counts, detailed ratings), `TileLadder` (★ › eye › ☰, `TileSavedMark`), `TileSavedMarkInterceptor` (no ☰ on the watchlist / your own or a saved list; list counts include saved official lists), `RankingTileActionsInterceptor`), `movie/rating/tile/TileRateController`, `watchlist/seen/TileActionsView` | `fragments/tile-actions`, `tile-rate` | `tile-actions.js/css`, `tile-rate.js/css` | `tile/` | posters-and-tiles | tilerate, seen |

## Cross-cutting pieces

- **BackNav / BackPath (back arrow):** `backnav/BackNav.kt`, `BackNavNamesImpl.kt`, `backnav/web/BackNavInterceptor.kt`; safe return
  path `watchlist/seen/BackPath.kt`; markup `T/fragments/back-nav.html`, `S/back-nav.js/css`. Tests `backnav/`, `BackPathTest`; UI `backnav`; decisions `navigation-and-reloads`.
- **In-place saves:** `S/inplace.js` (+ `inplace.css`): forms/buttons with `data-inplace` post by fetch and patch the page instead
  of reloading. Used in `title-actions`, `list-header`, `list-progress`, `official-lists`, the rate modals, `follow-button`, `add-to-list-modal`, `list-detail.html`, `tvshow-detail.html`.
- **Taps (iPhone) and quiet focus:** `S/modal.js` (on every page) also holds `window.Taps`: `Taps.tappable(el)` gives a
  backdrop its own click listener (iPhone Safari only sends a tap's click to an element that listens itself; every `.modal`
  gets one), a `ratelog:tap` event on `document` for every tap or click (the `<details>` menus close on it: `browse-bar.js`,
  `list-order.js`, `list-header.js`), and `Taps.focus(el)` (focus without a ring after a tap, `data-tap-focus` in
  `generic.css`; used by `view-swap.js`, `list-filter.js`, `tile-actions.js`). Decisions `navigation-and-reloads`; WebKit
  check `tools/uitest/webkit-taps.js` (docs/testing.md).
- **`view-swap.js`:** tabs/filters swap a page region in place (Ratings switch, browse bar, `search.html`, `stats.html`, `watchlist.html`, `person.html`, `discover.html`, `ratings-unrated.html`). `S/loader.js` + `fragments/loader` show the spinner.
- **TtlCache:** `browse/TtlCache.kt` (test `browse/TtlCacheTest`): in-memory expiring cache used by `TmdbBrowseClient`, `TmdbPersonClient`, `TmdbRecommendationsClient`, `GetForYouHandler`, `GetListSuggestionsHandler`.
- **TMDB clients:** `tmdb/TmdbClient.kt` (core, movie/TV/search), `TmdbRateLimiter.kt` (one app-wide bean from `TmdbLimitsConfig`: a shared 40 req/s budget, 5 s wait; per-account slots: pages and `@LazyTmdbRow` rows apart, a per-account share; tests get their own),
  `TmdbError`/`system/TmdbErrorAdvice` (error page `tmdb-error.html`), `TmdbApiKeySeeder`. Feature clients: `browse/TmdbBrowseClient`, `extras/TmdbExtrasClient`, `home/TmdbDiscoverClient`, `person/TmdbPersonClient`, `recommendations/TmdbRecommendationsClient`. Mock `TmdbClient` in tests.
- **Usage meter:** `usage/` (`ApiUsageMeter` in-memory counters, `ApiUsageInterceptor` on every outside `RestClient`, `TmdbRateLimiter` counts busy refusals, `MdbListClient` counts skipped-while-paused; `ApiUsageService` flushes to `api_usage_daily` each minute / on shutdown, 90-day cleanup; `UsageController` serves `/admin/usage`, `admin/usage.html`, `usage.css`, test `usage/ApiUsageTest`). A new outside `RestClient` must add the interceptor (a test checks).
- **Security:** `security/SecurityHeaders.kt` (CSP, headers), `RateLimitFilter` + `RequestRateLimiter`, `LoginThrottle(Filter)`,
  `LoginUsername` (one reading of a typed username for the lock, the login form and `KnownDevices`),
  `SessionRevalidationFilter`, `ProxyHeadersConfig`, `LogSafe`; chains in `SecurityConfig.kt` (web) and `api/ApiSecurityConfig.kt` (`/api/v1`, bearer tokens). Decisions `security-and-limits`.
- **Static file URLs and caching:** `assets/AssetUrlDialect` (Thymeleaf post-processor: `<link href="/x.css">` / `<script src="/x.js">`
  leave as content-hashed `/x-<md5>.css`), `assets/AssetCacheFilter` (year-long cache for hashed URLs); the mapping `assets/StaticResources`
  (used by `RatelogApplication`) + `server.compression` in `application.yml`. Test `assets/AssetCachingIntegrationTest`. Decision `platform-and-deploy`.
- **Error pages/advice:** `system/GlobalExceptionHandler`, `NotFoundAdvice` (`not-found.html`), `PageLimits`, `system/HealthCheckController` (`/api/health`, used by `railway.toml`).
- **`messages.properties` sections:** one `# Heading (fork)` comment block per feature (Auth, Nav, Movies, Lists, Admin, API access, Statuses and watchlist, Tags, Quick rating, Browse, Discover, Official lists, Seen toggle, List order, Tile rate...). Add new keys in a new/own block at the end; keys with `{0}` use MessageFormat (apostrophe written `''`); add to every `messages_*.properties` language file that has the block.
- **Test fakes:** `Test/test/InMemory*Repository.kt` (one per repository, e.g. `InMemoryMediaStatusRepository`, `InMemoryCustomListRepository`); mock `TmdbClient` with mockito-kotlin. Add a fake when you add a repository.
- **Flyway:** upstream owns `V1-V21`; the fork uses `V1000+`. Reserved ranges are listed at the top of `docs/roadmap.md` (and `decisions/platform-and-deploy.md`): claim your number there in the same commit. Next free number and ranges: top of `docs/roadmap.md`.
- **Shared view types:** `VOs.kt`, `Date.kt`, `RatingScores.kt` at the package root; `RatelogApplication.kt`.

## Where to look when...

- **A poster button misbehaves:** `S/tile-actions.js` / `tile-rate.js`, markup `T/fragments/tile-actions.html`, `tile-rate.html`, view `watchlist/seen/TileActionsView.kt`, `tile/TileMarks*`, UI suites `seen`, `tilerate`.
- **A poster shows the wrong badge (★ / eye / ☰):** `tile/TileLadder.kt` (order, labels), `TileMarks.saved()`, `TileSavedMarkInterceptor` (where ☰ is left out), `S/tile-actions.js` `syncSaved()` (in place), `S/tile-actions.css` "poster ladder"; UI suite `tilerate` (ladder steps).
- **A page reloads instead of saving in place:** the form/button lacks `data-inplace` (see `S/inplace.js`), or the endpoint returns a redirect instead of JSON; check the controller for the `X-Requested-With`/JSON branch (e.g. `StatusJsonController`).
- **A tab or filter reloads the whole page:** `S/view-swap.js` and the page's template; `decisions/navigation-and-reloads.md`.
- **The back arrow goes to the wrong page:** `backnav/` + `watchlist/seen/BackPath.kt`, `S/back-nav.js`, UI suite `backnav`.
- **An API field changes:** `docs/api.md` + `src/main/resources/api-guide.md` (+ `apitoken/ApiGuide.kt`, `fragments/api-guide.html` if the page text changes) + `api/ApiModels.kt` + the `Api*Controller` + `Test/api/`.
- **A new text or language string:** `messages.properties` block of that feature + the other `messages_*.properties`.
- **A title page section is wrong or slow:** `T/movie-detail.html` / `tvshow-detail.html` + the `fragments/title-*`, data from `extras/` (cached in `title_extras`, refresh rules `extras/RefreshPolicy`).
- **A list page problem:** `customlist/getlistdetail/GetListDetailHandler`, `T/list-detail.html`, fragments `list-header`, `list-order`, `list-progress`; decisions `lists.md`.
- **Home row or "For you" wrong:** `home/dashboard/GetHomeDashboardHandler`, `recommendations/foryou/GetForYouHandler`, `S/home.js`, UI `home`, `recs`.
- **A new table or column:** next free number in the reserved range (roadmap), new `V*.sql`, DAO + `*RepositoryImpl`, and the `InMemory*` fake.
- **A request gets 429/403 or a CSP error:** `security/RateLimitFilter`, `SecurityHeaders` (inline script and image sources), `SecurityConfig`.
- **A TMDB call fails or is throttled:** `tmdb/TmdbClient`, `TmdbRateLimiter`, `system/TmdbErrorAdvice`, then the feature client.

## Known awkward spots

- All six TMDB clients share one `TmdbRateLimiter` bean (`TmdbLimitsConfig`); its per-account slots only apply to a web request on the calling thread (worker threads and background jobs take none). The Letterboxd import adds its own 10/s pacing on top.
- `search/SearchController` serves `/` (home) as well as search; the Home dashboard lives in `home/dashboard` with its template as a fragment.
- Tags have no JS or CSS file of their own (plain forms in `fragments/tags.html`).
- Rate-modal logic is split across `slider.js`, `rating-mode.js`, `tile-rate.js` and the `rate-*-modal` fragments.
