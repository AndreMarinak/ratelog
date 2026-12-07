package org.ratelog.customlist.share

import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.SecurityConfig
import org.ratelog.api.ApiSecurityConfig
import org.ratelog.apitoken.ApiTokenRepository
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.security.RateLimitConfig
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.UserDetailsService
import org.ratelog.user.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc

/**
 * Share links (fork, 2026-12-06) in the real security chains (SecurityConfig, ApiSecurityConfig) in front of stub pages:
 * a logged-out visitor opens `/lists/official` and an official, public list (and their preview images), and nothing
 * else: private, hidden and ordinary lists, title pages, the API and every write still need a login.
 */
@SpringJUnitWebConfig(ShareLinksSecurityTest.Config::class)
@TestPropertySource(properties = ["ratelog.rate-limit.reads-per-minute=30", "ratelog.rate-limit.read-burst=0", "ratelog.security.client-ip-strategy=forwarded-for"])
class ShareLinksSecurityTest {

    @Configuration
    @EnableWebMvc
    @Import(SecurityConfig::class, ApiSecurityConfig::class, RateLimitConfig::class)
    class Config {
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)
        @Bean fun apiTokenRepository(): ApiTokenRepository = InMemoryApiTokenRepository()
        @Bean fun messageSource() = ResourceBundleMessageSource().apply { setBasenames("messages"); setDefaultEncoding("UTF-8") }
        @Bean fun sharedLists() = InMemorySharedListRepository().apply {
            put(SHAREABLE)
            put(HIDDEN_OFFICIAL, isPublic = false)
            put(PUBLIC_ORDINARY, isOfficial = false)
            put(PRIVATE_ORDINARY, isPublic = false, isOfficial = false)
        }
        @Bean fun sharedListAccess(lists: InMemorySharedListRepository) = SharedListAccess(lists)
        @Bean fun pages() = Pages()
    }

    /** Stand-ins for the real pages: reaching one means security let the request through. */
    @RestController
    class Pages {
        @GetMapping("/login")
        fun login(request: HttpServletRequest): String = (request.getAttribute(CsrfToken::class.java.name) as CsrfToken).token

        @GetMapping("/list/{id}") fun list(@PathVariable id: String) = "list $id"
        @GetMapping("/list/{id}/preview.png") fun preview(@PathVariable id: String) = "preview $id"
        @GetMapping("/list/{id}/suggestions") fun suggestions(@PathVariable id: String) = "suggestions $id"
        @GetMapping("/lists/official") fun official() = "official lists"
        @GetMapping("/lists/official/preview.png") fun officialPreview() = "official preview"
        @GetMapping("/lists") fun lists() = "lists"
        @GetMapping("/") fun home() = "home"
        @GetMapping("/discover") fun discover() = "discover"
        @GetMapping("/movie/{id}") fun movie(@PathVariable id: String) = "movie $id"
        @GetMapping("/tv/{id}") fun tv(@PathVariable id: String) = "tv $id"
        @GetMapping("/tile/lists") fun tileLists() = "tile lists"
        @GetMapping("/api/v1/lists/official") fun apiOfficial() = "api official"
        @GetMapping("/api/v1/lists/{id}") fun apiList(@PathVariable id: String) = "api list $id"
        @PostMapping("/list/{id}/saved") fun save(@PathVariable id: String) = "saved $id"
        @PostMapping("/list/{id}/official") fun markOfficial(@PathVariable id: String) = "official $id"
        @PostMapping("/list/{id}/item/{itemId}/remove") fun remove(@PathVariable id: String) = "removed $id"
        @PostMapping("/list/{id}") fun postList(@PathVariable id: String) = "posted $id"
        @PostMapping("/lists/official") fun postOfficial() = "posted official"
    }

    companion object {
        const val SHAREABLE = 1L
        const val HIDDEN_OFFICIAL = 2L
        const val PUBLIC_ORDINARY = 3L
        const val PRIVATE_ORDINARY = 4L
        const val MISSING = 99L
        private val nextIp = java.util.concurrent.atomic.AtomicInteger(1)
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var users: InMemoryUserRepository
    @Autowired lateinit var passwordEncoder: PasswordEncoder
    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    /** Each test is its own visitor (the anonymous rate limit is per IP, and the context's limiter is shared). */
    private val ip = "198.51.100.${nextIp.getAndIncrement()}"

    private fun run(request: MockHttpServletRequestBuilder, session: MockHttpSession = MockHttpSession()): MockHttpServletResponse =
        mvc.perform(request.session(session).header("X-Forwarded-For", ip)).andReturn().response

    private fun anonymous(path: String) = run(get(path))

    private fun assertLogin(response: MockHttpServletResponse, what: String) {
        assertEquals(302, response.status, "$what: status")
        assertEquals("/login", response.redirectedUrl, "$what: to the login page")
    }

    @Test
    fun `logged out, an official public list and its preview open`() {
        assertEquals("list $SHAREABLE", anonymous("/list/$SHAREABLE").contentAsString)
        assertEquals("preview $SHAREABLE", anonymous("/list/$SHAREABLE/preview.png").contentAsString)
        assertEquals(200, run(head("/list/$SHAREABLE")).status, "HEAD too (link unfurlers)")
    }

    @Test
    fun `logged out, the official lists page and its preview open`() {
        assertEquals("official lists", anonymous("/lists/official").contentAsString)
        assertEquals("official lists", anonymous("/lists/official?category=series&type=movie").contentAsString)
        assertEquals("official preview", anonymous("/lists/official/preview.png").contentAsString)
    }

    @Test
    fun `logged out, hidden, ordinary, private and missing lists go to the login page`() {
        listOf(HIDDEN_OFFICIAL, PUBLIC_ORDINARY, PRIVATE_ORDINARY, MISSING).forEach { id ->
            assertLogin(anonymous("/list/$id"), "list $id")
            assertLogin(anonymous("/list/$id/preview.png"), "list $id preview")
        }
        assertLogin(anonymous("/list/abc"), "not an id")
        assertLogin(anonymous("/list/-1"), "negative id")
    }

    @Test
    fun `logged out, every other page still needs a login`() {
        listOf("/", "/lists", "/discover", "/movie/11", "/tv/1399", "/tile/lists", "/list/$SHAREABLE/suggestions")
            .forEach { assertLogin(anonymous(it), it) }
    }

    @Test
    fun `logged out, the API stays closed`() {
        listOf("/api/v1/lists/official", "/api/v1/lists/$SHAREABLE").forEach { path ->
            val response = anonymous(path)
            assertEquals(401, response.status, path)
            assertTrue(response.contentAsString.contains("unauthorized"), path)
        }
    }

    @Test
    fun `logged out, no write goes through, even with a CSRF token`() {
        val session = MockHttpSession()
        val token = run(get("/login"), session).contentAsString
        val writes = listOf(
            "/list/$SHAREABLE/saved", "/list/$SHAREABLE/official", "/list/$SHAREABLE/item/1/remove", "/list/$SHAREABLE", "/lists/official",
        )
        writes.forEach { path ->
            assertLogin(run(post(path).param("_csrf", token), session), "POST $path")
            val noToken = run(post(path), session)
            assertNotEquals(200, noToken.status, "POST $path without a token")
        }
    }

    @Test
    fun `signed in, lists are up to the page as before`() {
        val user = users.save(UserFactory.aUser(username = "sharer${System.nanoTime() % 100_000}", role = Role.USER, passwordHash = passwordEncoder.encode("correct-horse")))
        val session = MockHttpSession()
        val token = run(get("/login"), session).contentAsString
        val login = run(post("/login/process").param("username", user.username.value).param("password", "correct-horse").param("_csrf", token), session)
        assertEquals("/", login.redirectedUrl)

        listOf(SHAREABLE, HIDDEN_OFFICIAL, PUBLIC_ORDINARY, PRIVATE_ORDINARY).forEach { id ->
            assertEquals("list $id", run(get("/list/$id"), session).contentAsString, "the list page decides, as before")
        }
        assertEquals("movie 11", run(get("/movie/11"), session).contentAsString)
    }

    @Test
    fun `the anonymous rate limit still applies to shared pages`() {
        // 30 reads a minute in this test (application.yml: 600 + a burst of 100).
        val statuses = (1..40).map { anonymous("/list/$SHAREABLE").status }

        assertTrue(statuses.take(30).all { it == 200 }, "$statuses")
        val limited = anonymous("/lists/official")
        assertEquals(429, limited.status)
        assertTrue(limited.getHeader("Retry-After") != null)
    }
}
