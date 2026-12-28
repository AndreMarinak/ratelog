package org.ratelog.customlist.share

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListItem
import org.ratelog.customlist.ListSummary
import org.ratelog.customlist.getlistdetail.ListDetail
import org.ratelog.customlist.getlistdetail.ListDetailItem
import org.ratelog.customlist.official.browse.OfficialListProgress
import org.ratelog.customlist.official.browse.OfficialListsPageView
import org.ratelog.customlist.official.web.ListOfficialView
import org.ratelog.user.User
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.context.support.StaticApplicationContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.util.Locale

/** Share links' markup (fork, 2026-12-06): preview tags, the Share button, the logged-out bar and pages. */
class ShareTemplatesTest {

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

    private fun context(vars: Map<String, Any?>) = Context(Locale.ENGLISH).apply {
        setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME, ThymeleafEvaluationContext(appContext, null))
        setVariable("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "tok123"))
        vars.forEach { (k, v) -> setVariable(k, v) }
    }

    private fun render(template: String, fragment: String, vars: Map<String, Any?>): String =
        engine.process(template, setOf(fragment), context(vars)).also { assertFalse(it.contains("??"), "every message key resolves: $it") }

    private fun page(template: String, vars: Map<String, Any?>): String =
        engine.process(template, context(vars)).also { assertFalse(it.contains("??"), "every message key resolves") }

    private val share = ShareMeta(
        title = "Rock & Roll <Movies>",
        description = "30 movies · Ratelog",
        url = "https://ratelog.example/list/7",
        imageUrl = "https://ratelog.example/list/7/preview.png?v=abc123",
        imageAlt = "Posters from Rock & Roll <Movies>",
        siteName = "Ratelog",
    )

    @Test
    fun `the preview tags are absolute and escaped`() {
        val html = render("fragments/share", "meta", mapOf("share" to share))

        assertTrue(html.contains("""<meta property="og:title" content="Rock &amp; Roll &lt;Movies&gt;">"""), html)
        assertTrue(html.contains("""<meta property="og:description" content="30 movies · Ratelog">"""))
        assertTrue(html.contains("""<meta property="og:url" content="https://ratelog.example/list/7">"""))
        assertTrue(html.contains("""<meta property="og:image" content="https://ratelog.example/list/7/preview.png?v=abc123">"""))
        assertTrue(html.contains("""<meta property="og:image:width" content="1200">"""))
        assertTrue(html.contains("""<meta property="og:image:height" content="630">"""))
        assertTrue(html.contains("""<meta property="og:site_name" content="Ratelog">"""))
        assertTrue(html.contains("""<meta name="twitter:card" content="summary_large_image">"""))
        assertTrue(html.contains("""<meta name="twitter:image" content="https://ratelog.example/list/7/preview.png?v=abc123">"""))
        assertTrue(html.contains("""<link rel="canonical" href="https://ratelog.example/list/7">"""))
    }

    @Test
    fun `the head carries them only on a shareable page`() {
        assertTrue(render("fragments/head", "head", mapOf("title" to "x", "shareMeta" to share)).contains("og:image"))
        assertFalse(render("fragments/head", "head", mapOf("title" to "x")).contains("og:"))
    }

    @Test
    fun `the Share button - its data, the static script, no inline handler`() {
        val html = render("fragments/share", "button", mapOf("share" to share, "followUrl" to false))

        assertTrue(html.contains("""<script src="/share.js" defer></script>"""))
        assertTrue(html.contains("""<link rel="stylesheet" href="/share.css">"""))
        assertTrue(html.contains("""data-share-url="https://ratelog.example/list/7""""))
        assertTrue(html.contains("""data-share-title="Rock &amp; Roll &lt;Movies&gt;""""))
        assertTrue(html.contains("""data-share-text="30 movies · Ratelog""""))
        assertTrue(html.contains("""data-share-copied="Link copied""""))
        assertTrue(html.contains("""aria-label="Share Rock &amp; Roll &lt;Movies&gt;""""))
        assertTrue(html.contains(">Share</span>"))
        assertFalse(html.contains("data-share-current"))
        assertFalse(Regex("""\son[a-z]+=""").containsMatchIn(html), "no inline handlers (CSP)")

        assertTrue(render("fragments/share", "button", mapOf("share" to share, "followUrl" to true)).contains("data-share-current"))
        assertFalse(render("fragments/share", "button", mapOf("share" to null, "followUrl" to false)).contains("share-button"))
    }

    private fun sharedList(numbered: Boolean = true) = SharedListView(
        id = 7, name = "Star Wars Movies in Order", countText = "3 titles", isOfficial = true,
        items = listOf(
            SharedListItemView(if (numbered) 1 else null, "Star Wars", 1977, "https://image.tmdb.org/t/p/w342/a.jpg", "https://image.tmdb.org/t/p/w500/a.jpg", true, "/login?next=%2Flist%2F7"),
            SharedListItemView(if (numbered) 2 else null, "The Mandalorian", 2019, null, null, false, "/login?next=%2Flist%2F7"),
            SharedListItemView(if (numbered) 3 else null, "Untitled", null, "https://image.tmdb.org/t/p/w342/c.jpg", "https://image.tmdb.org/t/p/w500/c.jpg", true, "/login?next=%2Flist%2F7"),
        ),
        loginHref = "/login?next=%2Flist%2F7",
    )

    @Test
    fun `the logged-out list page is read-only - posters, ranks, and every tap goes to the login page`() {
        val html = page("list-shared", mapOf("sharedList" to sharedList(), "shareMeta" to share))

        assertTrue(html.contains("<title>Star Wars Movies in Order</title>"))
        assertTrue(html.contains("""<h1 class="list-head-title">Star Wars Movies in Order</h1>"""))
        assertTrue(html.contains("3 titles"))
        assertTrue(html.contains("""property="og:image""""), "preview tags")
        assertTrue(html.contains("data-share"), "Share button")
        assertTrue(html.contains("""src="https://image.tmdb.org/t/p/w342/a.jpg""""))
        assertTrue(html.contains("""srcset="https://image.tmdb.org/t/p/w342/a.jpg 1x, https://image.tmdb.org/t/p/w500/a.jpg 2x""""))
        assertEquals(2, Regex("""loading="lazy"""").findAll(html).count(), "every poster loads lazily")
        assertTrue(html.contains("""<span class="list-rank">2</span>"""))
        assertTrue(html.contains("""<div class="poster-fallback">T</div>"""))
        assertTrue(html.contains("Unknown year"))

        // Links: the login page (with the way back), the stylesheets and scripts, nothing else.
        val hrefs = Regex("""href="([^"]*)"""").findAll(html).map { it.groupValues[1] }.toList()
        val pages = hrefs.filterNot { it.endsWith(".css") || it.endsWith(".webmanifest") || it.endsWith(".svg") || it.endsWith(".png") || it.startsWith("https://ratelog.example/") }
        assertTrue(pages.isNotEmpty() && pages.all { it == "/login?next=%2Flist%2F7" }, "$pages")
        // Nothing signed-in: no nav, no forms, no quick actions, no progress.
        listOf("<form", "bottom-nav", "nav-search", "class=\"tile-actions", "list-progress-line", "list-filter-tabs", "data-list-actions", "/movie/", "/tv/").forEach {
            assertFalse(html.contains(it), "no $it")
        }
    }

    @Test
    fun `signed out, an official list's page goes back to Official lists`() {
        // User (2026-12-22): "on an offical list if not logged in u can click the back button to all offical lists".
        val back = org.ratelog.customlist.official.web.OfficialListOrigin.of("official", "series", null)!!.backLink
        val html = page("list-shared", mapOf("sharedList" to sharedList().copy(back = back), "shareMeta" to share))
        val link = Regex("""<a class="list-back shared-back" href="([^"]*)">\s*<i data-lucide="arrow-left" aria-hidden="true"></i>\s*<span>Official lists</span>""").find(html)
        assertEquals("/lists/official?category=series", link?.groupValues?.get(1), html)
        assertTrue(html.indexOf("list-back") < html.indexOf("list-head-title"), "above the title")

        assertFalse(page("list-shared", mapOf("sharedList" to sharedList(), "shareMeta" to share)).contains("list-back"), "no back link without one")
        // Signed in, SharedListPage never sets one (only render(), for visitors, does); the template checks signedIn too.
    }

    @Test
    fun `the login page links to the Official lists`() {
        // Only the link: the whole page needs a signed-in check (the nav) this template test has no security context for.
        val html = render("login", "a.login-browse", emptyMap())
        val link = Regex("""<a class="login-browse" href="/lists/official">\s*<span>Browse the Official lists</span>\s*<i data-lucide="arrow-right" aria-hidden="true"></i>""")
        assertTrue(link.containsMatchIn(html), html)
    }

    @Test
    fun `Remember me is ticked by default, so a deploy doesn't sign anyone out`() {
        val html = render("login", "input#remember-me", emptyMap())
        assertTrue(html.contains("""<input type="checkbox" id="remember-me" name="remember-me" checked>"""), html)
    }

    @Test
    fun `an unnumbered list has no ranks`() {
        assertFalse(page("list-shared", mapOf("sharedList" to sharedList(numbered = false), "shareMeta" to share)).contains("list-rank"))
    }

    @Test
    fun `the logged-out bar - the name and Log in, back to the page`() {
        val html = render("fragments/share", "publicBar", mapOf("loginHref" to "/login?next=%2Flist%2F7"))

        assertTrue(html.contains("Ratelog"))
        assertTrue(html.contains("""<a class="share-login" href="/login?next=%2Flist%2F7" data-share-login>"""), html)
        assertTrue(html.contains("Log in"))
        assertFalse(html.contains("nav-links"))
    }

    private fun officialPage(signedOut: Boolean): String {
        val lists = listOf(
            OfficialListProgress(ListSummary(CustomList.Id(1), User.Id(1), "admin", "AFI 100", true, 100, listOf("/a.jpg"), 1, isOfficial = true), seen = 4, saved = true, baseOrder = 0),
            OfficialListProgress(ListSummary(CustomList.Id(2), User.Id(1), "admin", "Star Wars Movies in Order", true, 9, emptyList(), 1, isOfficial = true), seen = 0, baseOrder = 1),
        )
        val vars = mutableMapOf<String, Any?>(
            "officialPage" to OfficialListsPageView.of(lists, null, null, readOnly = signedOut),
            "signedOut" to signedOut,
            "shareMeta" to share.copy(title = "Official lists", url = "https://ratelog.example/lists/official"),
        )
        if (signedOut) vars["officialLoginHref"] = "/login?next=%2Flists%2Fofficial"
        return page("lists-official", vars)
    }

    @Test
    fun `logged out, the official page has the bar, the Share button and plain cards`() {
        val html = officialPage(signedOut = true)

        assertTrue(html.contains("""href="/login?next=%2Flists%2Fofficial""""))
        assertTrue(html.contains("data-share-current"), "a tab shares itself")
        assertTrue(html.contains("""href="/list/1?from=official""""), "a card opens the list's public page, which can go back here")
        listOf("list-back", "data-list-save", "list-tile-seen", "id=\"official-saved\"", "<form").forEach { assertFalse(html.contains(it), "no $it") }
    }

    private fun header(listShare: ShareMeta?): String {
        val list = ListDetail(
            CustomList.Id(7), User.Id(1), "AFI 100", true, 1,
            listOf(ListDetailItem(CustomListItem.Id(1), 1, 11, "movie", 0, "Star Wars", "/a.jpg", 1977, null, false)),
        )
        return render(
            "fragments/list-header", "head",
            mapOf(
                "list" to list, "isOwner" to false, "progress" to null, "order" to null,
                "official" to ListOfficialView(official = true, canToggle = false, toggleHref = "/list/7/official", listName = "AFI 100"),
                "listShare" to listShare,
            ),
        )
    }

    @Test
    fun `the list page's title row gets Share on a shareable list only`() {
        assertTrue(header(share).contains("""class="share-button" data-share"""))
        assertFalse(header(null).contains("share-button"))
    }

    // --- Private share links (2026-12-07) ---

    private fun owner(url: String?, showButton: Boolean = true) =
        OwnerShareView(listId = 9, url = url, showButton = showButton, title = "Comfort <movies>", description = "3 movies · Ratelog")

    @Test
    fun `the owner's Share button turns link sharing on first, then shares the link`() {
        val off = render("fragments/share-link", "ownerButton", mapOf("owner" to owner(null)))
        assertTrue(off.contains("""<form class="share-create-form" method="post" action="/list/9/share-link">"""), off)
        assertTrue(off.contains("""name="_csrf" value="tok123""""))
        assertTrue(off.contains("""data-share-create="true""""))
        assertFalse(off.contains("data-share-url"))
        assertTrue(off.contains("Link ready. Tap Share again to send it."))
        assertTrue(off.contains("Comfort &lt;movies&gt;"), "escaped")

        val on = render("fragments/share-link", "ownerButton", mapOf("owner" to owner("https://ratelog.example/s/abcdefghijklmnopqrstuv")))
        assertFalse(on.contains("data-share-create"))
        assertTrue(on.contains("""data-share-url="https://ratelog.example/s/abcdefghijklmnopqrstuv""""))

        assertFalse(render("fragments/share-link", "ownerButton", mapOf("owner" to owner(null, showButton = false))).contains("share-button"), "official lists keep their own button")
        assertFalse(render("fragments/share-link", "ownerButton", mapOf("owner" to null)).contains("share-button"))
    }

    @Test
    fun `the menu's link items - Link sharing On, New link, Turn off - in place, hidden while off`() {
        val on = render("fragments/share-link", "linkItems", mapOf("owner" to owner("https://ratelog.example/s/abcdefghijklmnopqrstuv")))
        assertTrue(on.contains("Link sharing: On"))
        assertFalse(on.contains("""hidden="hidden""""))
        assertTrue(on.contains("""action="/list/9/share-link/new" data-inplace="#listRegion" data-share-renew"""), on)
        assertTrue(on.contains("""action="/list/9/share-link/off" data-inplace="#listRegion""""))
        assertTrue(on.contains(">New link<") && on.contains(">Turn off<"))

        val off = render("fragments/share-link", "linkItems", mapOf("owner" to owner(null)))
        assertTrue(off.contains("""data-share-link-items hidden="hidden"""") || off.contains("data-share-link-items hidden"), off)
        assertFalse(render("fragments/share-link", "linkItems", mapOf("owner" to null)).contains("share-link-items"))
    }

    @Test
    fun `a list opened through its secret link says who made it`() {
        val view = sharedList().copy(ownerName = "andre", loginHref = "/login?next=%2Fs%2Fabc")
        val html = page("list-shared", mapOf("sharedList" to view, "shareMeta" to share))
        // No picture (2026-12-20): the owner's initial before the name.
        assertTrue(Regex("""<span class="shared-owner"><span class="avatar xs" aria-hidden="true">A</span><span>A list by andre</span></span>""")
            .containsMatchIn(html.replace(Regex(""">\s+<"""), "><")), html)
        assertTrue(html.contains("is-shared-page"))
        val official = page("list-shared", mapOf("sharedList" to sharedList(), "shareMeta" to share))
        assertFalse(official.contains("A list by") || official.contains("shared-owner") || official.contains("avatar"), "official lists name no owner")

        // With a picture: the link's own URL, never /avatar/{id}.
        val withPicture = page("list-shared", mapOf("sharedList" to view.copy(ownerAvatarUrl = "/s/abc/avatar?v=0123456789abcdef"), "shareMeta" to share))
        assertTrue(withPicture.contains("""<img class="avatar avatar-photo xs" src="/s/abc/avatar?v=0123456789abcdef" alt=""""), withPicture)
        assertFalse(withPicture.contains("""src="/avatar/"""))
    }

    @Test
    fun `a turned-off link's page says so and nothing else`() {
        val html = page("share-link-gone", mapOf("signedIn" to false))
        assertTrue(html.contains("This link was turned off or doesn"))
        assertTrue(html.contains("Ask the person who sent it for a new link."))
        assertTrue(html.contains("share-public-bar") && html.contains("""href="/login""""))
    }
}
