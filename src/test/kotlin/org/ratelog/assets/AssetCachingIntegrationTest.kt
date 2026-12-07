package org.ratelog.assets

import jakarta.servlet.Filter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.SecurityConfig
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.customlist.share.SharedListAccess
import org.ratelog.security.RateLimitConfig
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.user.UserDetailsService
import org.ratelog.user.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.http.CacheControl
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import org.springframework.web.servlet.resource.ResourceUrlProvider
import org.springframework.web.servlet.resource.VersionResourceResolver
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.StringTemplateResolver

/**
 * Fork (2026-12-07, speed pass): the real security chain and the app's static folder behind the same resource chain as
 * `spring.web.resources` in application.yml (content-hashed URLs, plain URLs revalidated), plus [AssetCacheFilter] and
 * [AssetUrlDialect]. Pages stay no-store; hashed static URLs are cached for a year; templates link the hashed URLs.
 */
@SpringJUnitWebConfig(AssetCachingIntegrationTest.Config::class)
class AssetCachingIntegrationTest {

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfig::class, RateLimitConfig::class)
    class Config : WebMvcConfigurer {
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)
        @Bean fun messageSource() = ResourceBundleMessageSource().apply { setBasenames("messages"); setDefaultEncoding("UTF-8") }
        @Bean fun sharedListAccess() = SharedListAccess(InMemorySharedListRepository())
        @Bean fun pages() = Pages()

        /** What Spring Boot builds from `spring.web.resources` (chain + content strategy on every path, cache-control no-cache). */
        override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
            registry.addResourceHandler("/**").addResourceLocations("classpath:/static/")
                .setCacheControl(CacheControl.noCache())
                .resourceChain(true)
                .addResolver(VersionResourceResolver().addContentVersionStrategy("/**"))
        }
    }

    @RestController
    class Pages {
        @GetMapping("/login") fun login() = "<html><body>login</body></html>"
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var urls: ResourceUrlProvider
    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(AssetCacheFilter(), context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    private fun hashed(path: String): String = urls.getForLookupPath(path)!!.also { assertTrue(it != path, "$path has no hash") }

    @Test
    fun `pages stay no-store`() {
        val page = mvc.perform(get("/login")).andReturn().response
        assertEquals(200, page.status)
        assertTrue(page.getHeader("Cache-Control")!!.contains("no-store"), page.getHeader("Cache-Control"))
    }

    @Test
    fun `a hashed static URL is cached for a year, and its CSS links are hashed too`() {
        val url = hashed("/styles.css")
        assertTrue(Regex("^/styles-[0-9a-f]{32}\\.css$").matches(url), url)

        val css = mvc.perform(get(url)).andReturn().response
        assertEquals(200, css.status)
        assertEquals(AssetCacheFilter.LONG_CACHE, css.getHeader("Cache-Control"))
        assertEquals(null, css.getHeader("Pragma"))
        assertTrue(Regex("fonts-[0-9a-f]{32}\\.css").containsMatchIn(css.contentAsString), "@import not hashed: " + css.contentAsString.take(300))

        val js = mvc.perform(get(hashed("/nav.js"))).andReturn().response
        assertEquals(200, js.status)
        assertEquals(AssetCacheFilter.LONG_CACHE, js.getHeader("Cache-Control"))
    }

    @Test
    fun `a plain static URL is revalidated, and an unknown hash is a 404 that is never cached`() {
        val plain = mvc.perform(get("/nav.js")).andReturn().response
        assertEquals(200, plain.status)
        assertEquals("no-cache", plain.getHeader("Cache-Control"))
        assertNotNull(plain.getHeader("Last-Modified"))

        val stale = mvc.perform(get("/nav-0123456789abcdef0123456789abcdef.js")).andReturn().response
        assertEquals(404, stale.status)
        assertEquals("no-store", stale.getHeader("Cache-Control"))
    }

    @Test
    fun `templates link the hashed URLs of stylesheets and scripts and leave everything else alone`() {
        val engine = SpringTemplateEngine().apply {
            setTemplateResolver(StringTemplateResolver().apply { templateMode = TemplateMode.HTML })
            addDialect(AssetUrlDialect(context.getBeanProvider(ResourceUrlProvider::class.java)))
        }
        val html = engine.process(
            """<link rel="stylesheet" href="/styles.css"><script src="/nav.js"></script><script src="/missing.js"></script>""" +
                """<a href="/nav.js">x</a><link rel="icon" href="/img/logo.svg"><script src="https://example.com/x.js"></script>""",
            Context(),
        )
        assertTrue(html.contains("href=\"${hashed("/styles.css")}\""), html)
        assertTrue(html.contains("src=\"${hashed("/nav.js")}\""), html)
        assertTrue(html.contains("src=\"/missing.js\""), html)
        assertTrue(html.contains("<a href=\"/nav.js\">"), html)
        assertTrue(html.contains("href=\"/img/logo.svg\""), html)
        assertTrue(html.contains("src=\"https://example.com/x.js\""), html)
    }

    @Test
    fun `only hashed static file names count as versioned`() {
        assertTrue(AssetCacheFilter.isVersioned("/styles-0123456789abcdef0123456789abcdef.css"))
        assertTrue(AssetCacheFilter.isVersioned("/fonts/CrimsonPro-Bold-0123456789abcdef0123456789abcdef.woff2"))
        assertTrue(!AssetCacheFilter.isVersioned("/styles.css"))
        assertTrue(!AssetCacheFilter.isVersioned("/s/0123456789abcdef0123456789abcdef"))
        assertTrue(!AssetCacheFilter.isVersioned("/list/5/preview.png"))
    }
}
