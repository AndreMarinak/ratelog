package org.ratelog.watchlist.tonight

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.ratelog.Genre
import org.ratelog.MediaType
import org.ratelog.browse.web.BrowseBarViews
import org.ratelog.browse.web.BrowseBarViewsTest
import org.ratelog.surprise.SurpriseTitleLoader
import org.ratelog.surprise.fromwatchlist.PickFromWatchlist
import org.ratelog.surprise.fromwatchlist.PickFromWatchlistController
import org.ratelog.surprise.fromwatchlist.PickFromWatchlistHandler
import org.ratelog.surprise.web.SurpriseCard
import org.ratelog.test.InMemoryMediaStatusRepository
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryMovieRepository
import org.ratelog.test.InMemoryRatingRepository
import org.ratelog.test.InMemoryTitleExtrasRepository
import org.ratelog.test.InMemoryTitleRuntimeRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.test.InMemoryTvRatingRepository
import org.ratelog.test.InMemoryTvShowRepository
import org.ratelog.test.MovieFactory
import org.ratelog.test.MutableClock
import org.ratelog.test.RecordingRuntimeFiller
import org.ratelog.test.TvShowFactory
import org.ratelog.test.UserFactory
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.WatchlistEntry
import org.ratelog.watchlist.getwatchlist.GetWatchlist
import org.ratelog.watchlist.getwatchlist.GetWatchlistHandler
import org.ratelog.watchlist.getwatchlist.WatchlistController
import org.ratelog.watchlist.getwatchlist.WatchlistItemResponse
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.StaticApplicationContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.ui.ExtendedModelMap
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.time.LocalDate
import java.util.Locale
import kotlin.random.Random

/**
 * "What fits tonight" end to end without a database (user, 2026-12-06): the handler reads stored lengths and queues the
 * missing ones, the page's bar and links keep every filter (URL round trip), and Surprise me draws only from the
 * filtered titles.
 */
class WatchlistTonightTest {

    private val messages = BrowseBarViewsTest.testMessageSource()
    private val appContext = StaticApplicationContext().apply { refresh() }
    private val engine = SpringTemplateEngine().apply {
        setTemplateResolver(ClassLoaderTemplateResolver().apply {
            prefix = "templates/"
            suffix = ".html"
            templateMode = TemplateMode.HTML
            characterEncoding = "UTF-8"
            isCacheable = false
        })
        setTemplateEngineMessageSource(messages)
    }

    private val statuses = InMemoryMediaStatusRepository()
    private val movies = InMemoryMovieRepository()
    private val shows = InMemoryTvShowRepository()
    private val runtimes = InMemoryTitleRuntimeRepository()
    private val filler = RecordingRuntimeFiller()
    private val clock = MutableClock()
    private val handler = GetWatchlistHandler(
        statuses, movies, InMemoryMovieDescriptionRepository(), InMemoryRatingRepository(), shows,
        InMemoryTvDescriptionRepository(), InMemoryTvRatingRepository(),
        runtimeRepository = runtimes, runtimeFiller = filler,
    )
    private val bar = TonightBarViews(messages, BrowseBarViews(messages, mock(), clock))
    private val page = WatchlistController(handler, clock, bar, messages)
    private val loader = SurpriseTitleLoader(movies, InMemoryMovieDescriptionRepository(), shows, InMemoryTvDescriptionRepository(), InMemoryTitleExtrasRepository())
    private val user = UserFactory.aUser(id = 1)
    private var added = 0L
    private val byTitle = mutableMapOf<String, org.ratelog.movie.Movie>()

    init {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun movie(title: String, minutes: Int?, genres: List<Genre>, year: Int, score: Double? = null, pending: Boolean = false, stored: Boolean = true) =
        movies.save(MovieFactory.aMovie(originalTitle = title, releaseYear = year, releaseDate = LocalDate.of(year, 6, 1), genres = genres, tmdbVoteAverage = score)).also {
            byTitle[title] = it
            if (stored) runtimes.put(MediaType.movie, it.tmdbId.value, minutes, pending)
            statuses.addToWatchlist(WatchlistEntry(user.id!!, MediaType.movie, it.id!!.value, ++added))
        }

    private fun seed() {
        movie("Paddington", 95, listOf(Genre.COMEDY, Genre.FAMILY), 2014, 7.2)
        movie("Run Lola Run", 81, listOf(Genre.THRILLER), 1998, 7.6)
        movie("Groundhog Day", 101, listOf(Genre.COMEDY, Genre.ROMANCE), 1993, 7.6)
        movie("Heat", 170, listOf(Genre.CRIME, Genre.THRILLER), 1995, 7.9)
        movie("Never Looked Up", null, listOf(Genre.COMEDY), 1994, stored = false) // no cache row: a lookup is due
        movie("No Runtime On TMDB", null, listOf(Genre.DRAMA), 1990) // fetched, TMDB had none: never re-queued
        val bear = shows.save(TvShowFactory.aTvShow(originalName = "The Bear", firstAirYear = 2022, genres = listOf(Genre.COMEDY, Genre.DRAMA)))
        runtimes.put(MediaType.tvshow, bear.tmdbId.value, 30)
        statuses.addToWatchlist(WatchlistEntry(user.id!!, MediaType.tvshow, bear.id!!.value, ++added))
        val shogun = shows.save(TvShowFactory.aTvShow(originalName = "Shogun", firstAirYear = 2024, genres = listOf(Genre.DRAMA, Genre.WAR_POLITICS)))
        runtimes.put(MediaType.tvshow, shogun.tmdbId.value, 59)
        statuses.addToWatchlist(WatchlistEntry(user.id!!, MediaType.tvshow, shogun.id!!.value, ++added))
    }

    private fun titles(filters: TonightFilters?, type: MediaType = MediaType.movie) =
        handler.handle(GetWatchlist(user.id!!, WatchStatus.WANT_TO_WATCH, type, user.metadataLang, filters)).items.map { it.title }

    @Test
    fun `the handler filters and sorts with stored lengths and queues only the lookups that are due`() {
        seed()
        assertEquals(listOf("Run Lola Run", "Paddington", "Groundhog Day"), titles(TonightFilters(length = TonightLength.UNDER_120, sort = TonightSort.SHORTEST)))
        assertEquals(MediaType.movie to listOf(byTitle.getValue("Never Looked Up").tmdbId.value), filler.calls.single())

        val result = handler.handle(GetWatchlist(user.id!!, WatchStatus.WANT_TO_WATCH, MediaType.movie, user.metadataLang, TonightFilters(length = TonightLength.UNDER_120)))
        assertEquals(6, result.total)
        assertEquals(2, result.missingLength, "both titles without a length are left out and counted")
        assertEquals(1, result.lookingUp)

        assertEquals(listOf("The Bear"), titles(TonightFilters(length = TonightLength.EPISODE_UNDER_30), MediaType.tvshow), "shows by episode length")
        assertEquals(listOf("Shogun"), titles(TonightFilters(genre = Genre.WAR_POLITICS), MediaType.tvshow))
    }

    @Test
    fun `the API's view (no filters) reads no lengths and keeps the tab's order`() {
        seed()
        assertEquals(6, titles(null).size)
        assertEquals(0, runtimes.queries)
        assertTrue(filler.calls.isEmpty())
    }

    private fun render(model: ExtendedModelMap): String {
        val context = Context(Locale.ENGLISH).apply {
            setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME, ThymeleafEvaluationContext(appContext, null))
            setVariable("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "tok123"))
            model.forEach { (k, v) -> setVariable(k, v) }
        }
        return engine.process("watchlist", setOf("toolbar", "tonight", "empty", "grid"), context)
            .also { assertFalse(it.contains("??"), "every message key resolves: $it") }
    }

    private fun open(status: String?, type: String?, params: TonightParams): Pair<ExtendedModelMap, String> {
        val model = ExtendedModelMap()
        page.watchlistPage(user, status, type, model, params)
        return model to render(model)
    }

    private fun hrefs(html: String) = Regex("""href="([^"]+)"""").findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.toList()

    @Test
    fun `the bar renders Discover's menus, the count and Reset, and every link keeps the tab, type and filters`() {
        seed()
        val (model, html) = open(null, null, TonightParams(len = "under2h", genre = "comedy", sort = "shortest"))

        assertTrue(html.contains("""class="tonight-bar""""))
        assertTrue(html.contains("""data-view-links="tonight""""), "the bar applies in place")
        listOf("length", "genre", "year", "sort").forEach { assertTrue(html.contains("""data-menu="$it""""), it) }
        assertTrue(html.contains(">Under 2h<") && html.contains(">Comedy<") && html.contains(">Shortest<"), "set menus show their value")
        assertTrue(html.contains(">2 titles<"), "Paddington and Groundhog Day")
        assertTrue(html.contains("1 title has no length stored yet, so it&#39;s left out. Looking them up now: reload in a minute."), html)
        assertTrue(html.contains("""data-one="1 title"""") && html.contains("""data-other="{0} titles""""))
        assertTrue(html.indexOf("Paddington") < html.indexOf("Groundhog Day"), "shortest first: 95 before 101")
        assertFalse(html.contains("Heat"))

        val links = hrefs(html)
        assertTrue("/watchlist?status=want_to_watch&type=movie" in links, "Reset: $links")
        assertTrue("/watchlist?status=watched&type=movie&len=under2h&genre=comedy&sort=shortest" in links, "tabs keep the filters")
        assertTrue("/watchlist?status=want_to_watch&type=tv&genre=comedy&sort=shortest" in links, "TV keeps genre and sort, drops the length")
        assertTrue("/watchlist?status=want_to_watch&type=movie&len=under90&genre=comedy&sort=shortest" in links, "a length option")
        assertTrue("/watchlist?status=want_to_watch&type=movie&len=under2h&genre=comedy&decade=1990s&sort=shortest" in links, "a decade")
        assertTrue("/watchlist?status=want_to_watch&type=movie&len=under2h&genre=comedy&sort=rating" in links, "a sort")
        assertTrue(links.all { !it.startsWith("/watchlist?") || it.contains("status=") }, "every watchlist link names its tab")
        assertEquals("/watchlist/surprise?status=want_to_watch&type=movie&len=under2h&genre=comedy", model["surpriseHref"], "Surprise gets the filters, not the sort")
        assertEquals("/watchlist?status=want_to_watch&type=movie&len=under2h&genre=comedy&sort=shortest", model["watchlistSelf"], "quick actions come back here")

        @Suppress("UNCHECKED_CAST")
        val items = model["items"] as List<WatchlistItemResponse>
        assertEquals(listOf("1h 35m", "1h 41m"), items.map { it.meta }, "tiles show the length the view is about")
    }

    @Test
    fun `a link from the bar opens the same view again (URL round trip), and the default view has no count or Reset`() {
        seed()
        val (_, first) = open("want_to_watch", "movie", TonightParams(decade = "1990s", sort = "oldest"))
        val target = hrefs(first).first { it.contains("year=1995") }
        val query = target.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        val (model, again) = open(query["status"], query["type"], TonightParams(query["len"], query["genre"], query["decade"], query["year"], query["sort"]))
        assertEquals(target, model["watchlistSelf"])
        assertTrue(again.contains(">1 title<") && again.contains("Heat"))

        val (plain, html) = open(null, null, TonightParams())
        assertFalse(html.contains("tonight-status"), "nothing set: no count line")
        assertFalse(html.contains("tonight-note"))
        assertEquals("/watchlist/surprise?status=want_to_watch&type=movie", plain["surpriseHref"])
        assertNull((plain["tonightBar"] as TonightBarView).resetHref)
    }

    @Test
    fun `a filter that matches nothing says so (not the tab's own empty text), and TMDB scores show when sorted by rating`() {
        seed()
        val (model, html) = open(null, "movie", TonightParams(genre = "horror"))
        assertEquals("tonight.empty", model["emptyKey"])
        assertTrue(html.contains("Nothing on this tab matches these filters."))
        assertTrue(html.contains(">0 titles<"))

        val (rated, _) = open(null, "movie", TonightParams(sort = "rating"))
        @Suppress("UNCHECKED_CAST")
        val items = rated["items"] as List<WatchlistItemResponse>
        assertEquals("Heat", items.first().title)
        assertEquals("TMDB 7.9", items.first().meta)
    }

    @Test
    fun `TV gets the episode-length menu and its tiles say per episode`() {
        seed()
        val (model, html) = open(null, "tv", TonightParams(len = "under1h"))
        assertTrue(html.contains("Episode length") && html.contains("Under 30 min"))
        @Suppress("UNCHECKED_CAST")
        val items = model["items"] as List<WatchlistItemResponse>
        assertEquals(listOf("59m/ep", "30m/ep"), items.map { it.meta }, "newest added first")
    }

    @Test
    fun `Surprise me picks only from the filtered titles, and Pick again and the fallback keep the filters`() {
        seed()
        val surprise = PickFromWatchlistHandler(statuses, loader, Random(7), handler)
        val comedyUnder2h = TonightFilters(length = TonightLength.UNDER_120, genre = Genre.COMEDY)
        val picks = (1..40).map { surprise.handle(PickFromWatchlist(user.id!!, WatchStatus.WANT_TO_WATCH, MediaType.movie, filters = comedyUnder2h)) }
        assertEquals(setOf("Paddington", "Groundhog Day"), picks.map { it.title?.title }.toSet())
        assertEquals(2, picks.first().count)

        val unfiltered = (1..80).map { surprise.handle(PickFromWatchlist(user.id!!, WatchStatus.WANT_TO_WATCH, MediaType.movie)).title?.title }.toSet()
        assertEquals(6, unfiltered.size, "no filter: the whole tab")

        val controller = PickFromWatchlistController(surprise, clock)
        val model = ExtendedModelMap()
        controller.card("want_to_watch", "movie", null, user, model, TonightParams(len = "under2h", genre = "comedy", sort = "title"))
        val card = model["surprise"] as SurpriseCard
        assertTrue(card.againHref.startsWith("/watchlist/surprise?status=want_to_watch&type=movie&len=under2h&genre=comedy&exclude=movie:"), card.againHref)

        val redirect = controller.go("want_to_watch", "movie", null, user, RedirectAttributesModelMap(), TonightParams(genre = "horror"))
        assertEquals("redirect:/watchlist?status=want_to_watch&type=movie&genre=horror", redirect, "nothing matches: back to the same filtered tab")
    }

    @Test
    fun `Surprise on another tab draws from that tab's filtered titles`() {
        seed()
        val heat = byTitle.getValue("Heat")
        val paddington = byTitle.getValue("Paddington")
        statuses.save(MediaStatus(user.id!!, MediaType.movie, heat.id!!.value, WatchStatus.WATCHED, 5L))
        statuses.save(MediaStatus(user.id!!, MediaType.movie, paddington.id!!.value, WatchStatus.WATCHED, 6L))
        val surprise = PickFromWatchlistHandler(statuses, loader, Random(1), handler)
        val picks = (1..20).map { surprise.handle(PickFromWatchlist(user.id!!, WatchStatus.WATCHED, MediaType.movie, filters = TonightFilters(length = TonightLength.OVER_120))).title?.title }
        assertEquals(setOf("Heat"), picks.toSet())
    }
}
