package org.ratelog.ratings.privacy

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.context.support.StaticApplicationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockServletContext
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.thymeleaf.context.WebContext
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.expression.ThymeleafEvaluationContext
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import org.thymeleaf.web.servlet.JakartaServletWebApplication
import java.util.Locale

/**
 * Private ratings (2026-12-19): the "Private" box in the three rate modals (movie, season, whole show) and the lock on the
 * owner's own private rating (title pages, feed rows).
 */
class RatingPrivacyTemplatesTest {

    data class Title(val id: Long, val tmdbId: Int, val name: String)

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

    private fun render(template: String, fragment: String): String {
        val application = JakartaServletWebApplication.buildApplication(MockServletContext())
        val context = WebContext(application.buildExchange(MockHttpServletRequest(), MockHttpServletResponse()), Locale.ENGLISH).apply {
            setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME, ThymeleafEvaluationContext(appContext, null))
            setVariable("_csrf", DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "t0k3n"))
            setVariable("movie", Title(7, 603, "The Matrix"))
            setVariable("show", Title(9, 1396, "Breaking Bad"))
        }
        return engine.process(template, setOf(fragment), context)
            .also { assertFalse(it.contains("??"), "every message key resolves: $it") }
    }

    /** The form of a modal, from its opening tag to its end. */
    private fun form(html: String, action: String): String {
        val start = html.indexOf("action=\"$action\"")
        assertTrue(start >= 0, "no form posting to $action in $html")
        return html.substring(html.lastIndexOf("<form", start), html.indexOf("</form>", start))
    }

    private fun assertPrivateBox(form: String) {
        val hidden = form.indexOf("""<input type="hidden" name="private" value="false">""")
        val box = Regex("""<input type="checkbox"[^>]*name="private" value="true"[^>]*>""").find(form)
        assertTrue(hidden >= 0, "a hidden private=false, so an unticked box says public: $form")
        assertTrue(box != null, "the box: $form")
        assertTrue(hidden < box!!.range.first, "the hidden field comes first (ticked: private=false,true)")
        assertTrue(box.value.contains("data-rating-private"), "title-page.js ticks it from the trigger: ${box.value}")
        assertFalse(box.value.contains("checked"), "unticked by default: ${box.value}")
        assertTrue(form.contains("Only you see this rating"), form)
    }

    @Test
    fun `the movie modal (quick and detailed) has the Private box in its one form`() {
        assertPrivateBox(form(render("fragments/rate-movie-modal", "rateMovieModal(movie)"), "/movie/rate"))
    }

    @Test
    fun `the season modal has it`() {
        assertPrivateBox(form(render("fragments/rate-tvshow-modal", "rateTvShowModal(show)"), "/tv/rate"))
    }

    @Test
    fun `the whole-show modal has it`() {
        assertPrivateBox(form(render("fragments/rate-show-modal", "rateShowModal(show)"), "/tv/rate/show"))
    }

    @Test
    fun `the lock says Private`() {
        val lock = render("fragments/rating-privacy", "lock")
        assertTrue(lock.contains("class=\"rating-private-lock\""), lock)
        assertTrue(lock.contains("data-lucide=\"lock\""), lock)
        assertTrue(lock.contains(">Private<"), lock)
    }

    @Test
    fun `title pages pass the rating's privacy to every rate trigger and show the lock to its owner`() {
        val movie = javaClass.classLoader.getResource("templates/movie-detail.html")!!.readText()
        assertEquals(2, Regex("""th:data-private="\$\{movie.privateRating}"""").findAll(movie).count(), "the card's pencil and the panel's Edit rating")
        assertTrue(movie.contains("""<th:block th:if="${'$'}{movie.privateRating}"><span th:replace="~{fragments/rating-privacy :: lock}">"""))

        val tv = javaClass.classLoader.getResource("templates/tvshow-detail.html")!!.readText()
        assertEquals(4, Regex("""th:data-private="\$\{show.privateRating}"""").findAll(tv).count(), "panel, show card, new season, edit season")
        assertTrue(tv.contains("fragments/rating-privacy :: lock"))

        for (page in listOf("community.html", "profile.html")) {
            val source = javaClass.classLoader.getResource("templates/$page")!!.readText()
            assertTrue(source.contains("""<th:block th:if="${'$'}{item.privateRating}"><span th:replace="~{fragments/rating-privacy :: lock}">"""), page)
        }
    }
}
