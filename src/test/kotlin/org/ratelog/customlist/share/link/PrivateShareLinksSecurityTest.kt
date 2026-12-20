package org.ratelog.customlist.share.link

import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.ratelog.ListName
import org.ratelog.Role
import org.ratelog.SecurityConfig
import org.ratelog.WebConfig
import org.ratelog.avatar.AvatarImages
import org.ratelog.avatar.AvatarTestImages
import org.ratelog.avatar.serve.AvatarImageController
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.getlistdetail.GetListDetailController
import org.ratelog.customlist.getlistdetail.GetListDetailHandler
import org.ratelog.customlist.share.AnonymousShareViewNoApiCallsTest.RecordingPosterImages
import org.ratelog.customlist.share.ShareMetaFactory
import org.ratelog.customlist.share.SharePreviewImages
import org.ratelog.customlist.share.SharedListAccess
import org.ratelog.customlist.share.SharedListPage
import org.ratelog.extras.mdblist.MdbListClient
import org.ratelog.security.RateLimitConfig
import org.ratelog.system.FeatureFlagsAdvice
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryAvatarRepository
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemoryListShareLinkRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemorySharedListRepository.Companion.movie
import org.ratelog.test.InMemorySharedListRepository.Companion.show
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.tmdb.TmdbClient
import org.ratelog.user.User
import org.ratelog.user.UserDetailsService
import org.ratelog.user.UserRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.MessageSource
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.i18n.LocaleContextHolder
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
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.view.ThymeleafViewResolver
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Private share links (user, 2026-12-07) through the real security chain, controllers and templates: the owner turns
 * link sharing on, a logged-out visitor opens `/s/{token}` read-only ("A list by andre", no ratings, seen marks or
 * anything else about the owner, no TMDB or MDBList call), "Turn off" and "New link" kill the old link at once (a 404
 * that says nothing about the list), nobody else can manage the link, `/list/{id}` still needs a login, and visitors
 * count against the anonymous rate limit.
 */
@SpringJUnitWebConfig(PrivateShareLinksSecurityTest.Config::class)
@TestPropertySource(properties = ["ratelog.rate-limit.reads-per-minute=30", "ratelog.rate-limit.read-burst=0"])
class PrivateShareLinksSecurityTest {

    @Configuration
    @EnableWebMvc
    @Import(WebConfig::class, SecurityConfig::class, RateLimitConfig::class, FeatureFlagsAdvice::class)
    class Config {
        @Bean fun tmdbClient(): TmdbClient = mock()
        @Bean fun mdbListClient(): MdbListClient = mock()
        @Bean fun listDetailHandler(): GetListDetailHandler = mock()

        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)

        @Bean fun customLists() = InMemoryCustomListRepository()
        @Bean fun sharedLists() = InMemorySharedListRepository()
        @Bean fun shareLinks(lists: InMemoryCustomListRepository, users: InMemoryUserRepository) = InMemoryListShareLinkRepository { id ->
            lists.findById(id)?.let { list -> list.userId to users.findById(list.userId)!!.username.value }
        }
        @Bean fun shareLinkHandler(lists: InMemoryCustomListRepository, links: InMemoryListShareLinkRepository) = ShareLinkHandler(lists, links)
        @Bean fun posterImages() = RecordingPosterImages()

        @Bean fun shareMetaFactory(messages: MessageSource) = ShareMetaFactory(messages)
        @Bean fun sharedListPage(lists: InMemorySharedListRepository, meta: ShareMetaFactory) = SharedListPage(lists, meta)
        @Bean fun sharedListAccess(lists: InMemorySharedListRepository) = SharedListAccess(lists)
        @Bean fun listDetailController(handler: GetListDetailHandler, page: SharedListPage) = GetListDetailController(handler, page)
        @Bean fun shareLinkPageController(
            links: InMemoryListShareLinkRepository, page: SharedListPage, lists: InMemorySharedListRepository,
            posters: RecordingPosterImages, meta: ShareMetaFactory, messages: MessageSource, avatars: InMemoryAvatarRepository,
        ) = ShareLinkPageController(links, page, lists, SharePreviewImages(posters), meta, messages, avatars)
        @Bean fun avatarRepository() = InMemoryAvatarRepository()
        @Bean fun avatarImageController(avatars: InMemoryAvatarRepository) = AvatarImageController(avatars)
        @Bean fun shareLinkController(handler: ShareLinkHandler, meta: ShareMetaFactory, messages: MessageSource) =
            ShareLinkController(handler, meta, messages)
        @Bean fun loginPage() = LoginPage()

        @Bean fun viewResolver(messages: MessageSource) = ThymeleafViewResolver().apply {
            templateEngine = SpringTemplateEngine().apply {
                setTemplateResolver(ClassLoaderTemplateResolver().apply {
                    prefix = "templates/"
                    suffix = ".html"
                    templateMode = TemplateMode.HTML
                    characterEncoding = "UTF-8"
                })
                setTemplateEngineMessageSource(messages)
                addDialect(SpringSecurityDialect())
            }
            characterEncoding = "UTF-8"
        }
    }

    /** The login page's stand-in: its CSRF token. */
    @RestController
    class LoginPage {
        @GetMapping("/login")
        fun login(request: HttpServletRequest): String = (request.getAttribute(CsrfToken::class.java.name) as CsrfToken).token
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var users: InMemoryUserRepository
    @Autowired lateinit var passwordEncoder: PasswordEncoder
    @Autowired lateinit var lists: InMemoryCustomListRepository
    @Autowired lateinit var sharedLists: InMemorySharedListRepository
    @Autowired lateinit var tmdb: TmdbClient
    @Autowired lateinit var mdbList: MdbListClient
    @Autowired lateinit var listDetailHandler: GetListDetailHandler
    @Autowired lateinit var avatars: InMemoryAvatarRepository
    private lateinit var mvc: MockMvc

    /** Each test is its own visitor and its own accounts (the rate limiter is shared by the context). */
    private val ip = "203.0.113.${nextIp.getAndIncrement()}"
    private val suffix = nextIp.get()
    private lateinit var owner: User
    private lateinit var listId: CustomList.Id

    @BeforeEach
    fun setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
        owner = account("andre$suffix", email = "andre$suffix@private.example")
        val list = lists.save(CustomList(null, owner.id!!, ListName("Comfort movies $suffix"), isPublic = false, createdAtEpochMs = 0))
        listId = list.id!!
        sharedLists.put(
            listId.value, list.name.value, isPublic = false, isOfficial = false,
            items = listOf(movie(11, "Star Wars", 1977), movie(1891, "The Empire Strikes Back", 1980), show(1399, "Game of Thrones", 2011)),
        )
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun account(name: String, email: String = "$name@example.com"): User =
        users.save(UserFactory.aUser(username = name, email = email, role = Role.USER, passwordHash = passwordEncoder.encode("correct-horse")))

    private fun run(request: MockHttpServletRequestBuilder, session: MockHttpSession = MockHttpSession()): MockHttpServletResponse =
        mvc.perform(request.session(session).header("X-Real-IP", ip).locale(Locale.ENGLISH)).andReturn().response

    private fun anonymous(path: String) = run(get(path))

    private fun signIn(user: User): MockHttpSession {
        val session = MockHttpSession()
        val token = run(get("/login"), session).contentAsString
        val login = run(post("/login/process").param("username", user.username.value).param("password", "correct-horse").param("_csrf", token), session)
        assertEquals("/", login.redirectedUrl, "signed in")
        return session
    }

    private fun csrf(session: MockHttpSession) = run(get("/login"), session).contentAsString

    /** The Share button's first tap (share.js): JSON with the absolute link. */
    private fun share(session: MockHttpSession, id: CustomList.Id = listId): MockHttpServletResponse =
        run(post("/list/${id.value}/share-link").header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)

    private fun tokenOf(response: MockHttpServletResponse): String {
        assertEquals(200, response.status, response.contentAsString)
        val url = Regex("\"url\":\"([^\"]+)\"").find(response.contentAsString)!!.groupValues[1]
        assertTrue(url.matches(Regex("^http://localhost/s/[A-Za-z0-9_-]{22}$")), url)
        return url.substringAfterLast('/')
    }

    private fun assertGone(response: MockHttpServletResponse, what: String) {
        assertEquals(404, response.status, "$what: status")
        val html = response.contentAsString
        assertTrue(html.contains("This link was turned off or doesn"), "$what: the friendly page")
        assertFalse(html.contains("Comfort movies") || html.contains("Star Wars") || html.contains("andre"), "$what: nothing about the list")
    }

    @Test
    fun `a visitor opens the secret link read-only - name, order, owner, and nothing private, with no API call`() {
        val token = tokenOf(share(signIn(owner)))

        val page = anonymous("/s/$token")
        assertEquals(200, page.status)
        assertEquals("noindex, nofollow", page.getHeader("X-Robots-Tag"))
        val html = page.contentAsString
        assertTrue(html.contains("Comfort movies $suffix"))
        assertTrue(html.contains("A list by andre$suffix"))
        assertTrue(html.contains("3 titles"))
        val ranks = Regex("""class="list-rank">(\d+)<""").findAll(html).map { it.groupValues[1] }.toList()
        assertEquals(listOf("1", "2", "3"), ranks)
        assertTrue(html.indexOf("Star Wars") < html.indexOf("The Empire Strikes Back") && html.contains("1980"))
        assertTrue(html.contains("""href="/login?next=%2Fs%2F$token""""), "titles go to the login page, back to the link")
        assertTrue(html.contains("""property="og:url" content="http://localhost/s/$token""""))
        assertTrue(html.contains("""property="og:image" content="http://localhost/s/$token/preview.png?v="""))
        assertTrue(html.contains("share-public-bar"), "the logged-out bar, not the nav")
        // Nothing about the owner beyond the name, nor where the list lives.
        listOf("@private.example", "/list/${listId.value}", "tile-seen", "tile-rate", "list-progress-line", "list-actions", "_csrf").forEach {
            assertFalse(html.contains(it), "the page shows $it")
        }

        assertEquals(200, run(head("/s/$token")).status, "HEAD too (link unfurlers)")
        val preview = anonymous("/s/$token/preview.png")
        assertEquals(200, preview.status)
        assertEquals("image/png", preview.contentType)
        assertTrue(preview.getHeader("Cache-Control")!!.contains("no-cache"), preview.getHeader("Cache-Control"))

        verifyNoInteractions(tmdb, mdbList, listDetailHandler)
    }

    @Test
    fun `Share keeps the same link, Turn off kills it at once, New link replaces it`() {
        val session = signIn(owner)
        val first = tokenOf(share(session))
        assertEquals(first, tokenOf(share(session)), "a second tap shares the same link")

        val renewed = run(post("/list/${listId.value}/share-link/new").param("_csrf", csrf(session)), session)
        assertEquals("/list/${listId.value}", renewed.redirectedUrl)
        assertGone(anonymous("/s/$first"), "the old link after New link")
        assertEquals(404, anonymous("/s/$first/preview.png").status, "the old preview")
        val second = tokenOf(share(session))
        assertNotEquals(first, second)
        assertEquals(200, anonymous("/s/$second").status)

        val off = run(post("/list/${listId.value}/share-link/off").param("_csrf", csrf(session)), session)
        assertEquals("/list/${listId.value}", off.redirectedUrl)
        assertGone(anonymous("/s/$second"), "after Turn off")
        assertEquals(404, anonymous("/s/$second/preview.png").status, "the preview stops too")
    }

    @Test
    fun `unknown, malformed and turned-off links all get the same 404`() {
        val session = signIn(owner)
        val token = tokenOf(share(session))
        run(post("/list/${listId.value}/share-link/off").param("_csrf", csrf(session)), session)

        val turnedOff = anonymous("/s/$token")
        val unknown = anonymous("/s/${ShareLinkToken.generate()}")
        assertGone(turnedOff, "turned off")
        assertGone(unknown, "unknown")
        assertGone(anonymous("/s/abc"), "malformed")
        assertGone(anonymous("/s/${token}x"), "too long")
        assertEquals(turnedOff.contentAsString, unknown.contentAsString, "no hint whether a list was there")
        assertEquals(404, anonymous("/s/${ShareLinkToken.generate()}/preview.png").status)
    }

    @Test
    fun `nobody else can make, renew or turn off the link`() {
        val token = tokenOf(share(signIn(owner)))
        val other = signIn(account("someone$suffix"))

        assertEquals(404, share(other).status, "Share on someone else's list")
        run(post("/list/${listId.value}/share-link/new").param("_csrf", csrf(other)), other)
        run(post("/list/${listId.value}/share-link/off").param("_csrf", csrf(other)), other)
        assertEquals(200, anonymous("/s/$token").status, "the owner's link still works, unchanged")

        // Logged out, every write goes to the login page, even with a CSRF token.
        val visitor = MockHttpSession()
        val csrf = run(get("/login"), visitor).contentAsString
        listOf("/list/${listId.value}/share-link", "/list/${listId.value}/share-link/new", "/list/${listId.value}/share-link/off").forEach { path ->
            val response = run(post(path).param("_csrf", csrf), visitor)
            assertEquals(302, response.status, path)
            assertEquals("/login", response.redirectedUrl, path)
        }
        assertEquals(200, anonymous("/s/$token").status)
    }

    @Test
    fun `the list's own page still sends visitors to the login page, link or not`() {
        tokenOf(share(signIn(owner)))

        listOf("/list/${listId.value}", "/list/${listId.value}/preview.png").forEach { path ->
            val response = anonymous(path)
            assertEquals(302, response.status, path)
            assertEquals("/login", response.redirectedUrl, path)
        }
    }

    @Test
    fun `signed in, someone else sees the read-only page with the app's header, the owner goes to the list`() {
        val token = tokenOf(share(signIn(owner)))
        val other = signIn(account("friend$suffix"))

        val page = run(get("/s/$token"), other)
        assertEquals(200, page.status)
        val html = page.contentAsString
        assertTrue(html.contains("A list by andre$suffix"))
        assertTrue(html.contains("site-header") && !html.contains("share-public-bar"), "the app's header")
        assertTrue(html.contains("""href="/movie/11"""") && html.contains("""href="/tv/1399""""), "titles open their pages")
        assertFalse(html.contains("@private.example"))

        val own = run(get("/s/$token"), signIn(owner))
        assertEquals("/list/${listId.value}", own.redirectedUrl)
    }

    @Test
    fun `visitors of a link count against the anonymous rate limit`() {
        val token = tokenOf(share(signIn(owner)))

        // 30 reads a minute in this test (application.yml: 600 + a burst of 100), from a visitor's own address.
        // The bucket refills one read every 2 seconds, so on a busy machine visit 31 can still pass: keep visiting
        // (at most 60) until the limit answers, instead of expecting the 429 on exactly visit 31.
        val visitor = "198.51.100.${nextIp.getAndIncrement()}"
        val statuses = mutableListOf<Int>()
        while (statuses.size < 60 && statuses.lastOrNull() != 429) {
            statuses += mvc.perform(get("/s/$token").header("X-Real-IP", visitor)).andReturn().response.status
        }

        assertTrue(statuses.take(30).all { it == 200 }, "$statuses")
        assertEquals(429, statuses.last(), "$statuses")
    }

    // --- The owner's picture through the link (user, 2026-12-20) ---

    /** Gives [user] a stored picture (a distinct colour each, so their bytes differ) and returns its version. */
    private fun givePicture(user: User, rgb: Int): String {
        val image = AvatarImages.process(AvatarTestImages.jpeg(AvatarTestImages.twoTone(300, 300).apply {
            createGraphics().run { color = AvatarTestImages.color(rgb); fillRect(0, 0, 150, 300); dispose() }
        })).fold({ error("not processed: $it") }, { it })
        avatars.save(user.id!!, image)
        return image.version
    }

    private fun assertEmpty404(response: MockHttpServletResponse, what: String) {
        assertEquals(404, response.status, "$what: status")
        assertTrue(response.contentAsByteArray.isEmpty(), "$what: no body")
        assertNull(response.contentType?.takeIf { it.startsWith("image/") }, "$what: no image")
    }

    @Test
    fun `signed out, the link shows the owner's picture from the link's own URL - a nosniff JPEG cached a year`() {
        val version = givePicture(owner, 0x3366CC)
        val token = tokenOf(share(signIn(owner)))

        val html = anonymous("/s/$token").contentAsString
        val src = "/s/$token/avatar?v=$version"
        assertTrue(html.contains("""class="avatar avatar-photo xs" src="$src""""), "the picture beside the name")
        assertTrue(html.contains("A list by andre$suffix"))
        assertFalse(html.contains("/avatar/${owner.id!!.value}"), "never the signed-in-only URL with the owner's id")

        val picture = anonymous(src)
        assertEquals(200, picture.status)
        assertEquals("image/jpeg", picture.contentType)
        assertEquals("nosniff", picture.getHeader("X-Content-Type-Options"))
        assertEquals("noindex, nofollow", picture.getHeader("X-Robots-Tag"))
        val cache = picture.getHeader("Cache-Control")!!
        assertTrue(cache.contains("max-age=31536000") && cache.contains("private") && cache.contains("immutable"), cache)
        assertTrue(avatars.find(owner.id!!)!!.bytes.contentEquals(picture.contentAsByteArray))
        assertEquals(200, run(head(src)).status, "HEAD too")

        // A stale version gets the current picture, revalidated; a matching ETag a 304.
        val stale = anonymous("/s/$token/avatar?v=0000000000000000")
        assertEquals(200, stale.status)
        assertTrue(stale.getHeader("Cache-Control")!!.contains("no-cache"), stale.getHeader("Cache-Control"))
        assertEquals(304, run(get("/s/$token/avatar").header("If-None-Match", "\"$version\"")).status)

        // The ordinary picture URL still needs a login.
        val direct = anonymous("/avatar/${owner.id!!.value}?v=$version")
        assertEquals(302, direct.status)
        assertEquals("/login", direct.redirectedUrl)
        verifyNoInteractions(tmdb, mdbList, listDetailHandler)
    }

    @Test
    fun `an owner with no picture shows the initial and the link's picture URL is an empty 404`() {
        val token = tokenOf(share(signIn(owner)))

        val html = anonymous("/s/$token").contentAsString
        assertTrue(Regex("""<span class="avatar xs" aria-hidden="true">A</span>""").containsMatchIn(html), "the initial")
        assertFalse(html.contains("/s/$token/avatar"))
        assertEmpty404(anonymous("/s/$token/avatar"), "no picture")
    }

    @Test
    fun `signed in, someone else sees the owner's picture through the link too`() {
        val version = givePicture(owner, 0x22AA55)
        val token = tokenOf(share(signIn(owner)))
        val other = signIn(account("friend$suffix"))

        val html = run(get("/s/$token"), other).contentAsString
        assertTrue(html.contains("""src="/s/$token/avatar?v=$version""""), "the same scoped URL")
        assertEquals(200, run(get("/s/$token/avatar").param("v", version), other).status)
    }

    @Test
    fun `turning the link off or making a new one stops the old link's picture at once`() {
        val version = givePicture(owner, 0xCC3333)
        val session = signIn(owner)
        val first = tokenOf(share(session))
        assertEquals(200, anonymous("/s/$first/avatar?v=$version").status)

        run(post("/list/${listId.value}/share-link/new").param("_csrf", csrf(session)), session)
        assertEmpty404(anonymous("/s/$first/avatar?v=$version"), "the old link after New link")
        val second = tokenOf(share(session))
        assertEquals(200, anonymous("/s/$second/avatar?v=$version").status, "the new link's picture")

        run(post("/list/${listId.value}/share-link/off").param("_csrf", csrf(session)), session)
        assertEmpty404(anonymous("/s/$second/avatar?v=$version"), "after Turn off")
        assertEmpty404(anonymous("/s/$second/avatar"), "after Turn off, no version")
    }

    @Test
    fun `unknown and malformed links, and other people's pictures, are never served`() {
        givePicture(owner, 0x8844CC)
        val stranger = account("stranger$suffix")
        givePicture(stranger, 0x11CCCC)
        val token = tokenOf(share(signIn(owner)))

        assertEmpty404(anonymous("/s/${ShareLinkToken.generate()}/avatar"), "unknown token")
        assertEmpty404(anonymous("/s/abc/avatar"), "malformed token")
        assertEmpty404(anonymous("/s/${token}x/avatar"), "too long")

        // Only the owner's picture, whatever is added to the URL: there is nothing to pick another account with.
        val ownerBytes = avatars.find(owner.id!!)!!.bytes
        listOf("?user=${stranger.id!!.value}", "?userId=${stranger.id!!.value}", "?id=${stranger.id!!.value}").forEach { query ->
            val response = anonymous("/s/$token/avatar$query")
            assertEquals(200, response.status, query)
            assertTrue(ownerBytes.contentEquals(response.contentAsByteArray), "$query: still the owner's picture")
            assertFalse(avatars.find(stranger.id!!)!!.bytes.contentEquals(response.contentAsByteArray), query)
        }
        // Other shapes aren't open: the login page, as before.
        listOf(
            "/s/$token/avatar/${stranger.id!!.value}", "/avatar/${stranger.id!!.value}", "/avatar/999999",
            "/list/${listId.value}/avatar", "/list/${listId.value}/owner-avatar",
        ).forEach { path ->
            val response = anonymous(path)
            assertEquals(302, response.status, path)
            assertEquals("/login", response.redirectedUrl, path)
        }
    }

    companion object {
        private val nextIp = AtomicInteger(1)
    }
}
