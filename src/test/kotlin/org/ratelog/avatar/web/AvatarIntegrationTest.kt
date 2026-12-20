package org.ratelog.avatar.web

import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.SecurityConfig
import org.ratelog.WebConfig
import org.ratelog.avatar.AvatarImages
import org.ratelog.avatar.AvatarTestImages
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.serve.AvatarImageController
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.customlist.share.SharedListAccess
import org.ratelog.security.RateLimitConfig
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryAvatarRepository
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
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
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.springframework.web.servlet.view.InternalResourceViewResolver
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Profile pictures (fork, 2026-12-19) through the real browser security chain: you change only your own picture (the
 * form has no user field; CSRF required), a plain form post and the in-place fetch both work, another signed-in account
 * sees it with year-long private caching and `nosniff`, a signed-out visitor gets the login page, a stale `?v=` gets the
 * current picture revalidated, and removing brings back the initial (a 404 for the picture).
 */
@SpringJUnitWebConfig(AvatarIntegrationTest.Config::class)
class AvatarIntegrationTest {

    @Configuration
    @EnableWebMvc
    @Import(WebConfig::class, SecurityConfig::class, RateLimitConfig::class)
    class Config {
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)
        @Bean fun sharedListAccess() = SharedListAccess(InMemorySharedListRepository())
        @Bean fun avatarRepository(users: InMemoryUserRepository) =
            InMemoryAvatarRepository { id -> users.findById(User.Id(id))?.username?.value }
        @Bean fun uploadAvatarHandler(repo: InMemoryAvatarRepository) = UploadAvatarHandler(repo)
        @Bean fun removeAvatarHandler(repo: InMemoryAvatarRepository) = RemoveAvatarHandler(repo)
        @Bean fun avatarController(upload: UploadAvatarHandler, remove: RemoveAvatarHandler, messages: MessageSource) =
            AvatarController(upload, remove, messages)
        @Bean fun avatarImageController(repo: InMemoryAvatarRepository) = AvatarImageController(repo)
        @Bean fun loginPage() = LoginPage()
        @Bean fun viewResolver() = InternalResourceViewResolver()
    }

    @RestController
    class LoginPage {
        @GetMapping("/login")
        fun login(request: HttpServletRequest): String = (request.getAttribute(CsrfToken::class.java.name) as CsrfToken).token
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var users: InMemoryUserRepository
    @Autowired lateinit var passwordEncoder: PasswordEncoder
    @Autowired lateinit var avatars: InMemoryAvatarRepository
    private lateinit var mvc: MockMvc

    private val ip = "192.0.2.${nextIp.getAndIncrement()}"
    private val suffix = nextIp.get()
    private lateinit var me: User
    private lateinit var friend: User

    @BeforeEach
    fun setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
        me = account("marisol$suffix")
        friend = account("teo$suffix")
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun account(name: String): User =
        users.save(UserFactory.aUser(username = name, email = "$name@example.com", role = Role.USER, passwordHash = passwordEncoder.encode("correct-horse")))

    private fun run(request: MockHttpServletRequestBuilder, session: MockHttpSession = MockHttpSession()): MockHttpServletResponse =
        mvc.perform(request.session(session).header("X-Real-IP", ip).locale(Locale.ENGLISH)).andReturn().response

    private fun csrf(session: MockHttpSession) = run(get("/login"), session).contentAsString

    private fun signIn(user: User): MockHttpSession {
        val session = MockHttpSession()
        val login = run(post("/login/process").param("username", user.username.value).param("password", "correct-horse").param("_csrf", csrf(session)), session)
        assertEquals("/", login.redirectedUrl, "signed in")
        return session
    }

    private fun photo() = MockMultipartFile("file", "IMG_0001.HEIC.jpg", "image/jpeg", AvatarTestImages.jpeg(AvatarTestImages.twoTone(1600, 1200)))

    private fun uploadForm(session: MockHttpSession, file: MockMultipartFile = photo(), withCsrf: Boolean = true) =
        run(multipart("/profile/avatar").file(file).apply { if (withCsrf) param("_csrf", csrf(session)) }, session)

    private fun uploadFetch(session: MockHttpSession, file: MockMultipartFile = photo()) =
        run(multipart("/profile/avatar").file(file).header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)

    @Test
    fun `a plain form upload saves your picture and returns to your profile`() {
        val session = signIn(me)

        val response = uploadForm(session)

        assertEquals("/profile/${me.id!!.value}", response.redirectedUrl)
        assertNotNull(avatars.find(me.id!!))
        assertNull(avatars.find(friend.id!!), "only the signed-in account's picture changes")
    }

    @Test
    fun `the in-place upload answers JSON with the new URL`() {
        val response = uploadFetch(signIn(me))

        assertEquals(200, response.status, response.contentAsString)
        val version = avatars.find(me.id!!)!!.version
        assertTrue(response.contentAsString.contains("\"url\":\"/avatar/${me.id!!.value}?v=$version\""), response.contentAsString)
        assertTrue(response.contentAsString.contains("Profile picture updated."), response.contentAsString)
    }

    @Test
    fun `a wrong type is refused with a message and nothing is stored`() {
        val fake = MockMultipartFile("file", "photo.jpg", "image/jpeg", "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray())

        val response = uploadFetch(signIn(me), fake)

        assertEquals(400, response.status)
        assertTrue(response.contentAsString.contains("JPEG or PNG"), response.contentAsString)
        assertNull(avatars.find(me.id!!))
    }

    @Test
    fun `an upload without the CSRF token is refused`() {
        val response = uploadForm(signIn(me), withCsrf = false)

        // The app's access-denied answer: back to /profile, nothing saved.
        assertEquals(302, response.status)
        assertEquals("/profile", response.redirectedUrl)
        assertNull(avatars.find(me.id!!))
    }

    @Test
    fun `signed out, uploads and pictures go to the login page`() {
        uploadFetch(signIn(me))
        val version = avatars.find(me.id!!)!!.version

        val picture = run(get("/avatar/${me.id!!.value}").param("v", version))
        assertEquals(302, picture.status)
        assertTrue(picture.redirectedUrl!!.endsWith("/login"), picture.redirectedUrl)
        assertTrue(picture.contentAsByteArray.isEmpty())

        val upload = run(multipart("/profile/avatar").file(photo()))
        assertTrue(upload.status == 302 || upload.status == 403, "status ${upload.status}")
    }

    @Test
    fun `another account sees your picture, cached privately for a year, as a nosniff JPEG`() {
        uploadFetch(signIn(me))
        val stored = avatars.find(me.id!!)!!

        val response = run(get("/avatar/${me.id!!.value}").param("v", stored.version), signIn(friend))

        assertEquals(200, response.status)
        assertEquals("image/jpeg", response.contentType)
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"))
        assertEquals(1, response.getHeaders("X-Content-Type-Options").size, "one nosniff header")
        val cache = response.getHeader("Cache-Control")!!
        assertTrue(cache.contains("max-age=31536000") && cache.contains("private") && cache.contains("immutable"), cache)
        assertEquals("\"${stored.version}\"", response.getHeader("ETag"))
        assertTrue(stored.bytes.contentEquals(response.contentAsByteArray))
        assertEquals(AvatarImages.Format.JPEG, AvatarImages.sniff(response.contentAsByteArray))
    }

    @Test
    fun `a stale version gets the current picture, revalidated, and a matching ETag gets 304`() {
        val session = signIn(friend)
        uploadFetch(signIn(me))
        val stored = avatars.find(me.id!!)!!

        val stale = run(get("/avatar/${me.id!!.value}").param("v", "0000000000000000"), session)
        assertEquals(200, stale.status)
        assertTrue(stale.getHeader("Cache-Control")!!.contains("no-cache"), stale.getHeader("Cache-Control"))
        assertFalse(stale.getHeader("Cache-Control")!!.contains("immutable"))

        val again = run(get("/avatar/${me.id!!.value}").header("If-None-Match", "\"${stored.version}\""), session)
        assertEquals(304, again.status)
        assertTrue(again.contentAsByteArray.isEmpty())
    }

    @Test
    fun `removing your picture brings back the initial (404 for the picture)`() {
        val session = signIn(me)
        uploadFetch(session)

        val removed = run(post("/profile/avatar/remove").header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)
        assertEquals(200, removed.status)
        assertTrue(removed.contentAsString.contains("\"url\":null"), removed.contentAsString)
        assertNull(avatars.find(me.id!!))
        assertEquals(404, run(get("/avatar/${me.id!!.value}"), signIn(friend)).status)

        // The no-JS form: back to the profile.
        uploadForm(session)
        val plain = run(post("/profile/avatar/remove").param("_csrf", csrf(session)), session)
        assertEquals("/profile/${me.id!!.value}", plain.redirectedUrl)
        assertNull(avatars.find(me.id!!))
    }

    @Test
    fun `nobody has a picture yet - 404, not an error page`() {
        assertEquals(404, run(get("/avatar/${friend.id!!.value}"), signIn(me)).status)
    }

    companion object {
        private val nextIp = AtomicInteger(10)
    }
}
