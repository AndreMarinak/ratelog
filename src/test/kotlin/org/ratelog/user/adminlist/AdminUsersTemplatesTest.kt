package org.ratelog.user.adminlist

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.avatar.AvatarVersion
import org.ratelog.avatar.web.AvatarLookup
import org.ratelog.browse.web.BrowseBarViewsTest
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.format.support.DefaultFormattingConversionService
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockServletContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.context.support.GenericWebApplicationContext
import org.thymeleaf.context.WebContext
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import org.thymeleaf.web.servlet.JakartaServletWebApplication
import java.util.Locale

/** The real Admin > Users template (2026-12-28): tabs, search, count, cards whose forms keep `?q=&page=`, pages. */
class AdminUsersTemplatesTest {
    private val servletContext = MockServletContext()
    private val appContext = GenericWebApplicationContext(servletContext).apply { refresh() }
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

    init {
        servletContext.setAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE, appContext)
        LocaleContextHolder.setLocale(Locale.ENGLISH)
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private val admin = UserFactory.aUser(id = 1, username = "boss", role = Role.ADMIN)
    private val ana = UserFactory.aUser(id = 7, username = "ana", email = "ana@example.com", role = Role.USER)
    private val peer = UserFactory.aUser(id = 8, username = "anabel", email = "anabel@example.com", role = Role.ADMIN)

    /** The page's own parts (the header, modals and head need the whole app, and other tests cover them). */
    private val parts = setOf("nav.admin-tabs", "form.admin-users-search", "p.admin-users-count", "div.admin-users-empty",
        "div.admin-user-cards", "nav.admin-pager")

    private fun render(users: List<User>, q: String, page: Int, pageCount: Int, total: Long): String {
        val result = AdminUsersPage(users, total, page, pageCount, q)
        val exchange = JakartaServletWebApplication.buildApplication(servletContext)
            .buildExchange(MockHttpServletRequest(servletContext, "GET", "/admin/users"), MockHttpServletResponse())
        val context = WebContext(exchange, Locale.ENGLISH).apply {
            setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME, ThymeleafEvaluationContext(appContext, DefaultFormattingConversionService()))
            setVariable("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "tok123"))
            setVariable("avatars", AvatarLookup { listOf(AvatarVersion(7, "ana", "abcdef0123456789")) })
            setVariable("users", users)
            setVariable("result", result)
            setVariable("q", q)
            setVariable("pager", AdminUsersLinks.pager(q, page, pageCount))
            setVariable("prevHref", if (page > 1) AdminUsersLinks.href(q, page - 1) else null)
            setVariable("nextHref", if (page < pageCount) AdminUsersLinks.href(q, page + 1) else null)
            setVariable("returnQuery", AdminUsersLinks.query(q, page))
            setVariable("currentUserId", admin.id!!.value)
            setVariable("currentUserRole", admin.role.name)
            setVariable("pictureEditable", setOf(7L))
            setVariable("apiTokenCounts", mapOf(7L to 2))
        }
        return engine.process("admin/users", parts, context).also { assertFalse(it.contains("??"), "every message key resolves") }
    }

    @Test
    fun `three tabs with Users active`() {
        val html = render(listOf(ana), "", 1, 1, 1)
        assertTrue(html.contains("""<a href="/admin/configuration">Configuration</a>"""), html)
        assertTrue(html.contains("""<a href="/admin/users" class="active" aria-current="page">Users</a>"""), html)
        assertTrue(html.contains("""<a href="/admin/usage">Usage</a>"""), html)
        assertTrue(html.contains("1 account"), html)
        assertFalse(html.contains("admin-pager"), "one page: no page row")
    }

    @Test
    fun `the search keeps its text and every action keeps the search and page`() {
        val html = render(listOf(ana, peer), "ana", 2, 3, 45)

        assertTrue(html.contains("""name="q" value="ana""""), html)
        assertTrue(html.contains("45 accounts match “ana”"), html)
        assertTrue(html.contains("showing 21–22"), html)
        assertTrue(html.contains("""data-action="/admin/users/7?q=ana&amp;page=2""""), html)
        assertTrue(html.contains("""action="/admin/users/7/delete?q=ana&amp;page=2""""), html)
        assertTrue(html.contains("""action="/admin/users/7/api-tokens/revoke?q=ana&amp;page=2""""), html)
        assertTrue(html.contains("""href="/admin/users" class="admin-users-clear""""), "a way back to everyone")
    }

    @Test
    fun `the picture menu shows only where this admin may change it`() {
        val html = render(listOf(ana, peer), "ana", 2, 3, 45)

        assertTrue(html.contains("""id="avatarEditor-7""""), html)
        assertTrue(html.contains("""action="/admin/users/7/avatar?q=ana&amp;page=2""""), html)
        assertTrue(html.contains("""action="/admin/users/7/avatar/delete?q=ana&amp;page=2""""), "ana has a picture to remove")
        assertTrue(html.contains("""src="/avatar/7?v=abcdef0123456789""""), "the current picture is on the card")
        assertFalse(html.contains("avatarEditor-8"), "another admin's picture is not this admin's to change")
        assertFalse(html.contains("/admin/users/8/avatar"))
        assertTrue(html.contains("""data-avatar-user="8">A</span>"""), "the initial shows instead")
    }

    @Test
    fun `the page row links previous, next and pages, with the current one marked`() {
        val html = render(listOf(ana), "ana", 2, 3, 45)

        assertTrue(html.contains("""href="/admin/users?q=ana" class="btn admin-pager-step" rel="prev""""), html)
        assertTrue(html.contains("""href="/admin/users?q=ana&amp;page=3" class="btn admin-pager-step" rel="next""""), html)
        assertTrue(Regex("""aria-current="page"\s+aria-label="Page 2">2</span>""").containsMatchIn(html), html)
    }

    @Test
    fun `nothing matching shows the empty state`() {
        val html = render(emptyList(), "zz", 1, 1, 0)
        assertTrue(html.contains("No users match “zz”."), html)
        assertTrue(html.contains("No accounts match “zz”"), html)
        assertFalse(html.contains("admin-user-card"))
    }

    @Test
    fun `Configuration keeps only the general settings, and Usage gets the Users tab`() {
        val config = javaClass.getResource("/templates/admin/configuration.html")!!.readText()
        assertFalse(config.contains("user-card"))
        assertFalse(config.contains("<script>"))
        assertTrue(config.contains("""<a href="/admin/users" th:text="#{admin.users.tab}">Users</a>"""))
        val usage = javaClass.getResource("/templates/admin/usage.html")!!.readText()
        assertTrue(usage.contains("""<a href="/admin/users" th:text="#{admin.users.tab}">Users</a>"""))
        assertEquals(1, Regex("admin/users").findAll(usage).count())
    }
}
