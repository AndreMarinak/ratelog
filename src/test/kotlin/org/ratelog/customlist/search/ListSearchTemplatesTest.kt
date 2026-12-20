package org.ratelog.customlist.search

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.browse.web.BrowseBarViewsTest
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.StaticApplicationContext
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.util.Locale

/**
 * The two search boxes (fork, user 2026-12-13: "add a searchbar for lists 2 dfifereent ways ... narrow down the offical
 * lists ... one within a list too, apply to offical and non offical"). Both filter in the browser
 * (static/list-search.js), so these keep the markup, the messages and the hooks the script looks for in step; the
 * browser suite covers the filtering itself.
 */
class ListSearchTemplatesTest {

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

    init {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    /** The fragment's parameters come in as context variables, as in the other fragment tests. */
    private fun render(fragment: String, vars: Map<String, Any?>): String {
        val context = Context(Locale.ENGLISH).apply {
            setVariable(
                ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME,
                ThymeleafEvaluationContext(appContext, null),
            )
            vars.forEach { (k, v) -> setVariable(k, v) }
        }
        return engine.process("fragments/list-search", setOf(fragment), context)
    }

    private fun box(scope: String, placeholderKey: String) =
        render("box", mapOf("scope" to scope, "placeholderKey" to placeholderKey))

    private fun none(scope: String, noneKey: String) =
        render("none", mapOf("scope" to scope, "noneKey" to noneKey))

    private fun resource(path: String) = javaClass.getResource(path)!!.readText()

    @Test
    fun `the official lists box carries its scope, placeholder and clear button`() {
        val html = box("lists", "list.search.lists")
        assertTrue(html.contains("data-list-search=\"lists\""), html)
        assertTrue(html.contains("class=\"list-search-input\""), html)
        assertTrue(html.contains("type=\"search\""), html)
        assertTrue(html.contains("placeholder=\"Find a list\""), html)
        assertTrue(html.contains("aria-label=\"Find a list\""), html)
        assertTrue(html.contains("class=\"list-search-clear\""), html)
        assertTrue(html.contains("aria-label=\"Clear search\""), html)
        // Hidden until list-search.js shows it: without JS there is nothing to filter with.
        assertTrue(Regex("<div class=\"list-search\"[^>]*hidden").containsMatchIn(html), html)
        assertTrue(html.contains("/list-search.js"), html)
        assertTrue(html.contains("/list-search.css"), html)
    }

    @Test
    fun `the in-list box says what it filters`() {
        val html = box("titles", "list.search.titles")
        assertTrue(html.contains("data-list-search=\"titles\""), html)
        assertTrue(html.contains("placeholder=\"Find in this list\""), html)
    }

    @Test
    fun `nothing found says so plainly, hidden until it happens`() {
        val lists = none("lists", "list.search.lists.none")
        assertTrue(lists.contains("data-list-search-none=\"lists\""), lists)
        assertTrue(lists.contains("No list matches."), lists)
        assertTrue(lists.contains("hidden"), lists)
        val titles = none("titles", "list.search.titles.none")
        assertTrue(titles.contains("data-list-search-none=\"titles\""), titles)
        assertTrue(titles.contains("Nothing in this list matches."), titles)
    }

    @Test
    fun `both pages include their box and their message`() {
        val official = resource("/templates/lists-official.html")
        assertTrue(official.contains("list-search :: box('lists', 'list.search.lists')"), "official lists page has no box")
        assertTrue(official.contains("list-search :: none('lists', 'list.search.lists.none')"), "official lists page has no message")
        // The owner's own lists and official lists share this page, so one include covers both (user: "apply to offical and non offical").
        val detail = resource("/templates/list-detail.html")
        assertTrue(detail.contains("list-search :: box('titles', 'list.search.titles')"), "list page has no box")
        assertTrue(detail.contains("list-search :: none('titles', 'list.search.titles.none')"), "list page has no message")
        // The public share view gets the same box (user, 2026-12-13: "Yes should appear on public share bc its jsut
        // filtering wahts on that list so if they can view it ye"): it only hides part of what the page already shows.
        val shared = resource("/templates/list-shared.html")
        assertTrue(shared.contains("list-search :: box('titles', 'list.search.titles')"), "share view has no box")
        assertTrue(shared.contains("list-search :: none('titles', 'list.search.titles.none')"), "share view has no message")
    }

    @Test
    fun `the share view stays read-only around the box`() {
        val shared = resource("/templates/list-shared.html")
        // Nothing was added to the page but the box and its message: the grid is still the same read-only markup.
        assertFalse(shared.contains("data-inplace"), "the share view gained an in-place form")
        assertFalse(shared.contains("list-search :: box('lists'"), "the share view gained the list-of-lists box")
        // The script filters the markup the share view renders (.list-grid > .list-item, the title span).
        assertTrue(shared.contains("class=\"list-grid shared-grid\""), shared.substringAfter("list-grid").take(80))
        assertTrue(shared.contains("class=\"list-item\""), "share items are no longer .list-item")
    }

    @Test
    fun `the script filters what the pages render, and asks the server for nothing`() {
        val js = resource("/static/list-search.js")
        // The hooks the script looks for, as the templates write them.
        listOf(
            "[data-list-search]", ".list-search-input", ".list-search-clear", "[data-list-search-none=\"",
            ".list-tile-name", ".list-tile-wrap", ".official-row", ".list-grid > .list-item", ".list-card h3 > span:not(.year)",
        ).forEach { assertTrue(js.contains(it), "list-search.js lost $it") }
        // Narrowing happens in the browser: no request, no page load.
        assertFalse(js.contains("fetch("), "list-search.js should filter what is already on the page")
        assertFalse(js.contains("location.href"), "list-search.js should not load a page")
        // Clearing the box puts everything back, and a swapped region (tabs, Sort, in-place saves) keeps the text.
        assertTrue(js.contains("view:swapped"), "list-search.js does not re-apply after an in-place swap")
        val cardName = resource("/templates/fragments/list-card.html")
        assertTrue(cardName.contains("class=\"list-tile-name\""), "list cards no longer carry list-tile-name")

        val css = resource("/static/list-search.css")
        listOf(".list-tile-wrap[hidden]", ".list-item[hidden]", ".official-row[hidden]").forEach {
            assertTrue(css.contains(it), "list-search.css does not hide $it")
        }
    }
}
