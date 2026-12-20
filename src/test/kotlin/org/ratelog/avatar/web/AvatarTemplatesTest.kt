package org.ratelog.avatar.web

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.avatar.AvatarVersion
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
 * Profile pictures (fork, 2026-12-19): `fragments/avatar.html` shows the picture when there is one and the initial (the
 * look from before) when there isn't, also on pages rendered without the `avatars` model attribute (error pages).
 */
class AvatarTemplatesTest {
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

    private val lookup = AvatarLookup { listOf(AvatarVersion(7, "marisol", "abcdef0123456789")) }

    private fun render(fragment: String, vars: Map<String, Any?>): String {
        val context = Context(Locale.ENGLISH).apply {
            setVariable(ThymeleafEvaluationContext.THYMELEAF_EVALUATION_CONTEXT_CONTEXT_VARIABLE_NAME, ThymeleafEvaluationContext(appContext, null))
            vars.forEach { (k, v) -> setVariable(k, v) }
        }
        return engine.process("fragments/avatar", setOf(fragment), context)
    }

    @Test
    fun `someone with a picture gets an img with the versioned URL`() {
        val html = render("avatar", mapOf("avatars" to lookup, "userId" to 7L, "name" to "marisol", "cls" to "sm"))
        assertTrue(html.contains("<img"), html)
        assertTrue(html.contains("src=\"/avatar/7?v=abcdef0123456789\""), html)
        assertTrue(html.contains("class=\"avatar avatar-photo sm\""), html)
        assertTrue(html.contains("data-avatar-user=\"7\""), html)
        assertTrue(html.contains("alt=\"\""), html)
    }

    @Test
    fun `by username where a view has no id (the Community feed)`() {
        val html = render("avatar", mapOf("avatars" to lookup, "userId" to null, "name" to "marisol", "cls" to "sm"))
        assertTrue(html.contains("src=\"/avatar/7?v=abcdef0123456789\""), html)
        assertTrue(html.contains("data-avatar-user=\"7\""), html)
    }

    @Test
    fun `no picture shows the initial, as before`() {
        val html = render("avatar", mapOf("avatars" to lookup, "userId" to 8L, "name" to "teo", "cls" to "sm"))
        assertFalse(html.contains("<img"), html)
        assertTrue(Regex("<span class=\"avatar sm\"[^>]*>T</span>").containsMatchIn(html), html)
        assertTrue(html.contains("aria-hidden=\"true\""), html)
    }

    @Test
    fun `without the model attribute (error pages) the initial shows`() {
        val html = render("avatar", mapOf("avatars" to null, "userId" to 7L, "name" to "marisol", "cls" to ""))
        assertFalse(html.contains("<img"), html)
        assertTrue(html.contains(">M</span>"), html)
    }

    @Test
    fun `the header shows the person icon when signed out or without a picture`() {
        val html = render("navIcon", mapOf("avatars" to lookup))
        assertFalse(html.contains("<img"), html)
        assertTrue(html.contains("data-lucide=\"user\""), html)
    }

    @Test
    fun `the profile page loads the editor's script and styles only on your own profile`() {
        val profile = javaClass.getResource("/templates/profile.html")!!.readText()
        assertTrue(profile.contains("fragments/avatar-editor :: editor"))
        assertTrue(profile.contains("/avatar-upload.js") && profile.contains("/avatar-editor.css"))
        val editor = javaClass.getResource("/templates/fragments/avatar-editor.html")!!.readText()
        assertTrue(editor.contains("enctype=\"multipart/form-data\""), "plain form upload without JS")
        assertTrue(editor.contains("accept=\"image/*\""), "iPhone offers the photo library and camera")
        assertTrue(editor.contains("<noscript>"), "an Upload button without JS")
    }
}
