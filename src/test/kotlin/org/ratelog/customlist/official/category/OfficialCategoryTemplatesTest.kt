package org.ratelog.customlist.official.category

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.ListSummary
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.browse.OfficialListProgress
import org.ratelog.customlist.official.browse.OfficialListsPageView
import org.ratelog.customlist.official.web.OfficialListsRowView
import org.ratelog.customlist.official.web.OfficialSeriesLink
import org.ratelog.user.User
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.context.support.StaticApplicationContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.thymeleaf.context.Context
import org.thymeleaf.context.LazyContextVariable
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.util.Locale

/** The /lists/official tabs and rows, the Lists tab's series line and Discover's series row, with the real messages. */
class OfficialCategoryTemplatesTest {

    private val messages = ResourceBundleMessageSource().apply {
        setBasenames("messages")
        setDefaultEncoding("UTF-8")
        setFallbackToSystemLocale(false)
    }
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

    private var nextId = 1L
    private fun progress(name: String, saved: Boolean = false) = OfficialListProgress(
        ListSummary(CustomList.Id(nextId++), User.Id(1), "admin", name, true, 10, emptyList(), 1, isOfficial = true),
        seen = 2, saved = saved, baseOrder = nextId.toInt(),
    )

    private val lists = listOf(
        progress("AFI 100", saved = true), progress("Top 30 Horror Movies"), progress("Star Wars Movies in Order"),
        progress("Best TV Shows of All Time"),
    )

    @Test
    fun `All has the tabs with counts, the Saved row and one row per category`() {
        val html = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, null, null)))

        assertTrue(html.contains("""data-view-links="category""""))
        assertTrue(html.contains("""id="officialView""""))
        assertEquals(listOf("all", "saved", "best", "genres", "series", "tv"), Regex("""data-tab="([a-z]+)"""").findAll(html).map { it.groupValues[1] }.toList(), "People has no lists; a list is saved, so there is a Saved tab")
        assertTrue(html.contains(">Best of all time<") && html.contains(">Series in order<") && html.contains(">Genres<"))
        assertTrue(html.contains("""aria-current="page""""))
        assertTrue(html.contains("""id="official-saved""""))
        assertTrue(html.contains(">Saved<"))
        assertTrue(html.contains("""id="official-series""""))
        assertTrue(html.contains(">Genres &amp; themes<"), "rows use the long name")
        assertTrue(
            Regex("""<a[^>]*href="/lists/official\?category=series"[^>]*data-view-links="category"|<a[^>]*data-view-links="category"[^>]*href="/lists/official\?category=series"""").containsMatchIn(html),
            "See all switches tabs in place",
        )
        assertTrue(html.contains("""data-saved-refresh="#official-saved""""))
        assertFalse(html.contains("data-saved-first"), "category rows keep their order; the Saved row holds saved lists")
    }

    private fun names(html: String) = Regex("""class="lists-grid official-grid"(.*)""", RegexOption.DOT_MATCHES_ALL).find(html)!!.groupValues[1]

    @Test
    fun `All as a grid has every list, saved first, and the switch`() {
        val view = OfficialListsPageView.of(lists, null, null, gridRequested = true)
        val html = render("lists-official", "officialView", mapOf("officialPage" to view))

        assertTrue(view.isAll && view.allGrid && !view.showRows)
        assertEquals(4, view.cards.size)
        assertTrue(html.contains("""class="lists-grid official-grid" data-saved-first"""))
        assertFalse(html.contains("official-rows"))
        val grid = names(html)
        val order = listOf("AFI 100", "Top 30 Horror Movies", "Star Wars Movies in Order", "Best TV Shows of All Time").map { grid.indexOf(">$it<") }
        assertTrue(order.all { it >= 0 } && order == order.sorted(), "all four, saved one first: $order")
        assertTrue(html.contains("""data-view-links="view""""))
        assertTrue(html.contains("""href="/lists/official?view=grid""""))
        assertTrue(Regex("""official-view-opt active"[^>]*data-view-opt="grid"|data-view-opt="grid"[^>]*class="official-view-opt active"""").containsMatchIn(html))
        assertTrue(html.contains("""data-tab="all""""))
    }

    @Test
    fun `the switch is on All only, Sections by default, and keeps the type filter`() {
        val all = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, null, null)))
        assertTrue(all.contains("official-view-switch") && all.contains("official-rows"))
        assertTrue(Regex("""class="official-view-opt active"[^>]*data-view-opt="sections"|data-view-opt="sections"[^>]*class="official-view-opt active"""").containsMatchIn(all))
        val tab = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, OfficialCategory.SERIES, null, gridRequested = true)))
        assertFalse(tab.contains("official-view-switch"), "a category tab ignores view=grid")
        val saved = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, null, null, savedRequested = true, gridRequested = true)))
        assertFalse(saved.contains("official-view-switch"))
        val tv = OfficialListsPageView.of(lists, null, org.ratelog.MediaType.tvshow, gridRequested = true)
        assertEquals("/lists/official?view=grid&type=tv", tv.gridHref)
        assertEquals("/lists/official?type=tv", tv.sectionsHref)
    }

    @Test
    fun `logged out the grid is read-only`() {
        val view = OfficialListsPageView.of(lists, null, null, readOnly = true, gridRequested = true)
        val html = render("lists-official", "officialView", mapOf("officialPage" to view))
        assertEquals(4, view.cards.size)
        assertTrue(view.cards.all { it.seenCount == null && it.saved == null })
        assertTrue(html.contains("official-view-switch"))
        assertFalse(html.contains("data-saved-card"))
    }

    @Test
    fun `a tab is a grid with saved lists first`() {
        val html = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, OfficialCategory.SERIES, null)))

        assertTrue(html.contains("""class="lists-grid official-grid" data-saved-first"""))
        assertTrue(html.contains(">Star Wars Movies in Order<"))
        assertFalse(html.contains(">AFI 100<"))
        assertFalse(html.contains("official-rows"))
        assertTrue(Regex("""class="official-tab active"[^>]*data-tab="series"|data-tab="series"[^>]*class="official-tab active"""").containsMatchIn(html))
    }

    @Test
    fun `cards say they were opened from this tab, signed in or out, and the Save toggle is unchanged`() {
        // Fork (2026-12-07): the list's "← Official lists" back link reads the origin from its own URL, so it survives reloads.
        val tab = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, OfficialCategory.SERIES, null)))
        assertTrue(Regex("""class="list-tile" href="/list/\d+\?from=official&amp;cat=series"""").containsMatchIn(tab), tab)
        assertFalse(Regex("""/saved\?from""").containsMatchIn(tab), "the Save toggle still posts to /list/{id}/saved")
        val all = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, null, org.ratelog.MediaType.tvshow)))
        assertTrue(Regex("""class="list-tile" href="/list/\d+\?from=official&amp;ctype=tv"""").containsMatchIn(all))
        // Logged out too (2026-12-22): the read-only list page's "← Official lists" goes back to the same tab.
        val loggedOut = render("lists-official", "officialView", mapOf("officialPage" to OfficialListsPageView.of(lists, OfficialCategory.SERIES, null, readOnly = true)))
        assertTrue(Regex("""class="list-tile" href="/list/\d+\?from=official&amp;cat=series"""").containsMatchIn(loggedOut), loggedOut)
    }

    @Test
    fun `the Lists tab row has a line to the series lists`() {
        val row = OfficialListsRowView.of(lists.take(2), id = "official-lists")!!.copy(total = 4, seriesLink = OfficialSeriesLink("/lists/official?category=series", 19))
        val html = render("fragments/official-lists", "listsSection", mapOf("row" to row))

        assertTrue(html.contains("""href="/lists/official?category=series""""))
        assertTrue(html.contains(">Movie series in order<"))
        assertTrue(html.contains(">19 lists<"))
        assertTrue(html.contains(">See all 4<"))
        assertTrue(html.contains("data-saved-first"))
    }

    @Test
    fun `Discover renders the Official row, then the series row`() {
        fun lazy(row: OfficialListsRowView?) = object : LazyContextVariable<OfficialListsRowView?>() {
            override fun loadValue() = row
        }
        val official = OfficialListsRowView.of(lists.take(2), id = "discover-official-lists", seeAllHref = "/lists/official?type=movie")
        val series = OfficialListsRowView.of(
            lists.drop(2).take(1), id = "discover-series-lists", seeAllHref = "/lists/official?category=series&type=movie",
            titleKey = "discover.series.lists.movie",
        )
        val html = render("fragments/official-lists", "discoverRow", mapOf("officialListsRow" to lazy(official), "seriesListsRow" to lazy(series)))

        assertTrue(html.indexOf("""id="discover-official-lists"""") < html.indexOf("""id="discover-series-lists""""))
        assertTrue(html.contains(">Movie series in order<"))
        assertTrue(html.contains("""href="/lists/official?category=series&amp;type=movie""""))
        assertEquals(1, Regex("""official-lists\.css""").findAll(html).count(), "one stylesheet for both rows")

        val onlySeries = render("fragments/official-lists", "discoverRow", mapOf("officialListsRow" to lazy(null), "seriesListsRow" to lazy(series)))
        assertTrue(onlySeries.contains("discover-series-lists"))
        assertFalse(onlySeries.contains("discover-official-lists"))
    }
}
