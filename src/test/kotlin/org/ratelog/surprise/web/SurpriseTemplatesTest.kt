package org.ratelog.surprise.web

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.ratelog.MediaType
import org.ratelog.browse.web.BrowseBarViewsTest
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListItem
import org.ratelog.customlist.order.sort.ListSort
import org.ratelog.customlist.order.web.ListOrderView
import org.ratelog.customlist.progress.ListFilter
import org.ratelog.customlist.progress.ListProgress
import org.ratelog.customlist.progress.ListProgressEntry
import org.ratelog.customlist.progress.ListProgressFixture
import org.ratelog.customlist.progress.web.toView
import org.ratelog.extras.TmdbExtras
import org.ratelog.surprise.SurpriseTitleLoader
import org.ratelog.surprise.fromlist.PickFromListController
import org.ratelog.surprise.fromlist.PickFromListHandler
import org.ratelog.surprise.fromwatchlist.PickFromWatchlistController
import org.ratelog.surprise.fromwatchlist.PickFromWatchlistHandler
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryTitleExtrasRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.test.MovieFactory
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.WatchStatus
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.StaticApplicationContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.ui.ExtendedModelMap
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.time.Instant
import java.util.Locale
import kotlin.random.Random

/** Surprise me's endpoints and templates, rendered from the controllers' real models with the real messages. */
class SurpriseTemplatesTest {

    private val engine = SpringTemplateEngine().apply {
        setTemplateResolver(ClassLoaderTemplateResolver().apply {
            prefix = "templates/"
            suffix = ".html"
            templateMode = TemplateMode.HTML
            characterEncoding = "UTF-8"
            isCacheable = false
        })
        setTemplateEngineMessageSource(BrowseBarViewsTest.testMessageSource())
    }
    private val appContext = StaticApplicationContext().apply { refresh() }

    private val f = ListProgressFixture()
    private val extras = InMemoryTitleExtrasRepository()
    private val loader = SurpriseTitleLoader(f.movies, InMemoryMovieDescriptionRepository(), f.shows, InMemoryTvDescriptionRepository(), extras)
    private val lists = PickFromListController(PickFromListHandler(f.handler, loader, Random(1)))
    private val watchlist = PickFromWatchlistController(PickFromWatchlistHandler(f.statuses, loader, Random(1)))
    private val owner = UserFactory.aUser(id = 1)
    private val viewer = UserFactory.aUser(id = 2)

    init {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun render(template: String, fragment: String, vars: Map<String, Any?>): String {
        val context = Context(Locale.ENGLISH).apply {
            setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME, ThymeleafEvaluationContext(appContext, null))
            setVariable("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "tok123"))
            vars.forEach { (k, v) -> setVariable(k, v) }
        }
        return engine.process(template, setOf(fragment), context).also { assertFalse(it.contains("??"), "every message key resolves: $it") }
    }

    private fun card(model: ExtendedModelMap) = render("fragments/surprise", "card", model)

    private fun listWith(vararg titles: String, isPublic: Boolean = true): Pair<CustomList, List<org.ratelog.movie.Movie>> {
        val list = f.list(owner.id!!, isPublic)
        val movies = titles.mapIndexed { i, t -> f.movies.save(MovieFactory.aMovie(tmdbId = 500 + i, originalTitle = t, releaseYear = 2001, posterPath = "/p$i.jpg")) }
        f.add(list, *movies.toTypedArray())
        return list to movies
    }

    @Test
    fun `the card shows the pick with its length, Pick again excluding it, and Open to the title page`() {
        val (list, movies) = listWith("Amelie", "Heat")
        extras.saveTmdb(MediaType.movie, movies[0].tmdbId, TmdbExtras(null, null, null, null, 122, null, null, null), Instant.EPOCH, Instant.EPOCH)
        extras.saveTmdb(MediaType.movie, movies[1].tmdbId, TmdbExtras(null, null, null, null, 170, null, null, null), Instant.EPOCH, Instant.EPOCH)
        f.status(viewer.id!!, movies[0], WatchStatus.WATCHED)
        f.status(viewer.id!!, movies[1], WatchStatus.WATCHED)

        val model = ExtendedModelMap()
        val view = lists.card(list.id!!.value, "seen", null, viewer, model)
        assertEquals("fragments/surprise :: card", view)
        val html = card(model)

        val surprise = model["surprise"] as SurpriseCard
        val t = surprise.title!!
        assertTrue(html.contains(">${t.title}<"), html)
        assertTrue(html.contains("""class="surprise-pick" href="/movie/${t.tmdbId}""""), html)
        assertTrue(html.contains(">2001<"))
        assertTrue(html.contains(if (t.title == "Amelie") ">122 min<" else ">170 min<"), html)
        assertTrue(html.contains(">Movie<"))
        assertTrue(html.contains(">Picked from 2 titles<"), html)
        assertTrue(html.contains("""href="/list/${list.id!!.value}/surprise?show=seen&amp;exclude=movie:${t.key.mediaId}""""), html)
        assertTrue(html.contains("data-surprise-again"))
        assertTrue(html.contains(""">Open<"""))
        assertTrue(html.contains("https://image.tmdb.org/t/p/w342/p"))
    }

    @Test
    fun `one title has no Pick again, and an empty tab says there is nothing to pick from`() {
        val (list, _) = listWith("Coco")

        val single = ExtendedModelMap().also { lists.card(list.id!!.value, null, null, viewer, it) }
        val one = card(single)
        assertTrue(one.contains(">The only title here<"), one)
        assertFalse(one.contains("data-surprise-again"))

        val empty = ExtendedModelMap().also { lists.card(list.id!!.value, "seen", null, viewer, it) }
        val html = card(empty)
        assertTrue(html.contains(">Nothing to pick from<"), html)
        assertTrue(html.contains(">You haven&#39;t seen anything on this list yet.<") || html.contains(">You haven't seen anything on this list yet.<"), html)
        assertFalse(html.contains("surprise-pick"))
    }

    @Test
    fun `without JS the endpoint opens the picked title, or goes back to the tab when it is empty`() {
        val (list, movies) = listWith("Coco")
        val id = list.id!!.value

        assertEquals("redirect:/movie/${movies[0].tmdbId.value}", lists.go(id, "unseen", null, viewer, RedirectAttributesModelMap()))
        val flash = RedirectAttributesModelMap()
        assertEquals("redirect:/list/$id?show=seen", lists.go(id, "seen", null, viewer, flash))
        assertEquals("surprise.empty.list.seen", flash.flashAttributes["error"])
    }

    @Test
    fun `someone else's private list answers 404 and shows nothing`() {
        val (list, _) = listWith("Secret", isPublic = false)
        val error = assertThrows<ResponseStatusException> { lists.card(list.id!!.value, null, null, viewer, ExtendedModelMap()) }
        assertEquals(404, error.statusCode.value())
        assertThrows<ResponseStatusException> { lists.go(list.id!!.value, null, null, viewer, RedirectAttributesModelMap()) }
        assertThrows<ResponseStatusException> { lists.card(9999, null, null, viewer, ExtendedModelMap()) }
    }

    @Test
    fun `the watchlist endpoint reads the tab like the page, and its empty answer keeps the tab`() {
        val bear = f.show("The Bear")
        f.statuses.save(MediaStatus(viewer.id!!, MediaType.tvshow, bear.id!!.value, WatchStatus.WATCHING, 1L))

        val model = ExtendedModelMap()
        watchlist.card("watching", null, null, viewer, model) // Watching opens on TV
        val html = card(model)
        assertTrue(html.contains(">The Bear<"), html)
        assertTrue(html.contains(">TV show<") || html.contains(">TV<"), html)
        assertTrue(html.contains(">3 seasons<"), html)

        val flash = RedirectAttributesModelMap()
        assertEquals("redirect:/watchlist?status=watched&type=movie", watchlist.go("watched", null, null, viewer, flash))
        assertEquals("surprise.empty.watchlist", flash.flashAttributes["error"])
        assertEquals("redirect:/tv/${bear.tmdbId.value}", watchlist.go("watching", "tv", null, viewer, RedirectAttributesModelMap()))
        assertEquals("/watchlist/surprise?status=want_to_watch&type=tv", PickFromWatchlistController.href(WatchStatus.WANT_TO_WATCH, MediaType.tvshow))
    }

    // The list toolbar: #1 seen, #2-#3 not.
    private fun progress(filter: ListFilter, tick: Boolean = false) = ListProgress(
        listId = CustomList.Id(7),
        ownerId = User.Id(1),
        entries = (1..3).map { rank -> ListProgressEntry(CustomListItem.Id(100L + rank), MediaType.movie, rank.toLong(), rank, null, null, seen = rank == 1) },
    ).toView(filter, tick)

    private fun summary(filter: ListFilter, tick: Boolean = false) = render(
        "fragments/list-progress", "summary",
        mapOf(
            "progress" to progress(filter, tick),
            "listName" to "Best Disney Movies",
            "order" to ListOrderView.of(7, numbered = true, isOwner = true, reorderRequested = false, sort = ListSort.LIST, total = 3),
        ),
    )

    @Test
    fun `the list toolbar has Surprise me for the current tab, after Sort and before Mark what you've seen`() {
        val html = summary(ListFilter.UNSEEN)
        val sort = html.indexOf("data-list-sort")
        val surprise = html.indexOf("surprise-button")
        val mark = html.indexOf("list-tick-start")
        assertTrue(sort in 0 until surprise && surprise < mark, "sort=$sort surprise=$surprise mark=$mark")
        assertTrue(html.contains("""href="/list/7/surprise?show=unseen""""), html)
        assertTrue(html.contains("data-surprise "), "the hook surprise.js listens to")
        assertTrue(html.contains("""aria-label="Surprise me""""), "named when the label is hidden on phones")
        assertFalse(html.contains("data-surprise-follow"), "re-rendered with each tab, so it follows nothing")
        assertFalse(html.contains("data-close-modal"), "only the trigger: a fragment named like an element would pull in the sheet's <button>")

        assertTrue(summary(ListFilter.ALL).contains("""href="/list/7/surprise""""))
        assertTrue(summary(ListFilter.SEEN).contains("""href="/list/7/surprise?show=seen""""))
        assertFalse(summary(ListFilter.ALL, tick = true).contains("surprise-button"), "not in tick-off mode")
    }

    @Test
    fun `the watchlist has Surprise me on its title row following the tabs, and both pages load the sheet once`() {
        val button = render("fragments/surprise", "trigger", mapOf("href" to "/watchlist/surprise?status=watching&type=tv", "follow" to "status type"))
        assertTrue(button.contains("""href="/watchlist/surprise?status=watching&amp;type=tv""""), button)
        assertTrue(button.contains("""data-surprise-follow="status type""""), button)
        assertTrue(button.contains("""data-lucide="dices""""))
        assertEquals(1, Regex("<a |<button").findAll(button).count(), button)

        val page = javaClass.getResource("/templates/watchlist.html")!!.readText()
        // Fork ("What fits tonight"): the button also follows the filters (surpriseHref carries them on first render).
        assertTrue(page.contains("""fragments/surprise :: trigger(${'$'}{surpriseHref}, 'status type len genre decade year')"""))
        assertTrue(page.indexOf("surprise-title-row") < page.indexOf("id=\"watchlistView\""), "above the swapped view")
        assertEquals(1, Regex("""fragments/surprise :: assets""").findAll(page).count())

        val detail = javaClass.getResource("/templates/list-detail.html")!!.readText()
        assertEquals(1, Regex("""fragments/surprise :: assets""").findAll(detail).count())
        assertTrue(detail.indexOf("fragments/surprise :: assets") > detail.indexOf("id=\"listRegion\""), "outside the swapped region")

        val assets = render("fragments/surprise", "assets", emptyMap())
        assertTrue(assets.contains("""id="surpriseModal" class="modal medium surprise-modal""""), assets)
        assertTrue(assets.contains("data-close-modal"))
        assertTrue(assets.contains("""<script src="/surprise.js" defer></script>"""))
        assertFalse(Regex("""<script>|\son\w+=""").containsMatchIn(assets), "no inline script (CSP)")
    }
}
