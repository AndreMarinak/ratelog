package org.ratelog.user.adminlist

import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.SecurityConfig
import org.ratelog.WebConfig
import org.ratelog.apitoken.ApiTokenRepository
import org.ratelog.apitoken.admin.AdminApiTokenCountsAdvice
import org.ratelog.apitoken.admin.AdminApiTokensController
import org.ratelog.apitoken.admin.RevokeAllApiTokensHandler
import org.ratelog.avatar.AvatarTestImages
import org.ratelog.avatar.admin.AdminAvatarController
import org.ratelog.avatar.admin.AdminAvatarHandler
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.upload.UploadAvatar
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.customlist.share.SharedListAccess
import org.ratelog.security.RateLimitConfig
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryAvatarRepository
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.ratelog.user.UserDetailsService
import org.ratelog.user.UserRepository
import org.ratelog.user.delete.DeleteUserController
import org.ratelog.user.delete.DeleteUserHandler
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
import org.springframework.test.web.servlet.MvcResult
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
 * Admin > Users (2026-12-28) through the real browser security chain: only admins reach the page and its actions (a
 * manager or user goes back to /profile and nothing changes), the search and page come from the URL, every action
 * returns to the same search and page, and the picture menu follows the edit rules (an admin can't change another
 * admin's picture) with CSRF required.
 */
@SpringJUnitWebConfig(AdminUsersIntegrationTest.Config::class)
class AdminUsersIntegrationTest {

    @Configuration
    @EnableWebMvc
    @Import(WebConfig::class, SecurityConfig::class, RateLimitConfig::class)
    class Config {
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)
        @Bean fun sharedListAccess() = SharedListAccess(InMemorySharedListRepository())
        @Bean fun apiTokenRepository(): InMemoryApiTokenRepository = InMemoryApiTokenRepository()
        @Bean fun avatarRepository(users: InMemoryUserRepository) =
            InMemoryAvatarRepository { id -> users.findById(User.Id(id))?.username?.value }
        @Bean fun uploadAvatarHandler(repo: InMemoryAvatarRepository) = UploadAvatarHandler(repo)
        @Bean fun removeAvatarHandler(repo: InMemoryAvatarRepository) = RemoveAvatarHandler(repo)
        @Bean fun adminAvatarHandler(users: InMemoryUserRepository, upload: UploadAvatarHandler, remove: RemoveAvatarHandler) =
            AdminAvatarHandler(users, upload, remove)
        @Bean fun adminAvatarController(handler: AdminAvatarHandler, messages: MessageSource) = AdminAvatarController(handler, messages)
        @Bean fun adminUsersController(users: InMemoryUserRepository) = AdminUsersController(AdminUsersHandler(users))
        @Bean fun deleteUserController(users: InMemoryUserRepository) = DeleteUserController(DeleteUserHandler(users))
        @Bean fun adminApiTokensController(users: InMemoryUserRepository, tokens: ApiTokenRepository) =
            AdminApiTokensController(RevokeAllApiTokensHandler(users, tokens))
        @Bean fun adminApiTokenCountsAdvice(tokens: ApiTokenRepository) = AdminApiTokenCountsAdvice(tokens)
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

    private val ip = "198.51.100.${nextIp.getAndIncrement()}"
    private val suffix = nextIp.get()

    @BeforeEach
    fun setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun account(name: String, role: Role): User =
        users.save(UserFactory.aUser(username = "$name$suffix", email = "$name$suffix@example.com", role = role, passwordHash = passwordEncoder.encode("correct-horse")))

    private fun perform(request: MockHttpServletRequestBuilder, session: MockHttpSession = MockHttpSession()): MvcResult =
        mvc.perform(request.session(session).header("X-Real-IP", ip).locale(Locale.ENGLISH)).andReturn()

    private fun run(request: MockHttpServletRequestBuilder, session: MockHttpSession = MockHttpSession()): MockHttpServletResponse =
        perform(request, session).response

    private fun csrf(session: MockHttpSession) = run(get("/login"), session).contentAsString

    private fun signIn(user: User): MockHttpSession {
        val session = MockHttpSession()
        val login = run(post("/login/process").param("username", user.username.value).param("password", "correct-horse").param("_csrf", csrf(session)), session)
        assertEquals("/", login.redirectedUrl, "signed in")
        return session
    }

    private fun photo() = MockMultipartFile("file", "me.jpg", "image/jpeg", AvatarTestImages.jpeg(AvatarTestImages.twoTone(900, 700)))

    @Test
    fun `an admin gets the page with the search and page from the URL`() {
        val admin = account("boss", Role.ADMIN)
        account("findme", Role.USER)

        val result = perform(get("/admin/users").param("q", "FINDME").param("page", "7"), signIn(admin))

        assertEquals(200, result.response.status)
        assertEquals("admin/users", result.modelAndView!!.viewName)
        val model = result.modelAndView!!.model
        @Suppress("UNCHECKED_CAST")
        val shown = (model["users"] as List<User>).map { it.username.value }
        assertEquals(listOf("findme$suffix"), shown)
        assertEquals("FINDME", model["q"])
        assertEquals("?q=FINDME", model["returnQuery"], "page 7 of 1 is clamped to page 1")
    }

    @Test
    fun `managers and users can't open the page or use its actions`() {
        val target = account("target", Role.USER)
        for (role in listOf(Role.MANAGER, Role.USER)) {
            val session = signIn(account("nope${role.name}", role))
            assertEquals("/profile", run(get("/admin/users"), session).redirectedUrl)
            val upload = run(multipart("/admin/users/${target.id!!.value}/avatar").file(photo()).param("_csrf", csrf(session)), session)
            assertEquals("/profile", upload.redirectedUrl)
            val delete = run(post("/admin/users/${target.id!!.value}/delete").param("_csrf", csrf(session)), session)
            assertEquals("/profile", delete.redirectedUrl)
        }
        assertNull(avatars.find(target.id!!))
        assertNotNull(users.findById(target.id!!))
    }

    @Test
    fun `actions come back to the same search and page`() {
        val session = signIn(account("boss", Role.ADMIN))
        val target = account("gone", Role.USER)
        val other = account("kept", Role.USER)

        val revoke = run(post("/admin/users/${other.id!!.value}/api-tokens/revoke").param("q", "a+b").param("page", "2").param("_csrf", csrf(session)), session)
        assertEquals("/admin/users?q=a%2Bb&page=2", revoke.redirectedUrl)

        val delete = run(post("/admin/users/${target.id!!.value}/delete?q=gone&page=3").param("_csrf", csrf(session)), session)
        assertEquals("/admin/users?q=gone&page=3", delete.redirectedUrl)
        assertNull(users.findById(target.id!!))
    }

    @Test
    fun `an admin changes and removes a user's picture, by form and in place`() {
        val session = signIn(account("boss", Role.ADMIN))
        val target = account("pic", Role.USER)
        val id = target.id!!.value

        val form = run(multipart("/admin/users/$id/avatar?q=pic&page=2").file(photo()).param("_csrf", csrf(session)), session)
        assertEquals("/admin/users?q=pic&page=2", form.redirectedUrl)
        val first = avatars.find(target.id!!)!!.version

        val inPlace = run(multipart("/admin/users/$id/avatar").file(photo()).header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)
        assertEquals(200, inPlace.status, inPlace.contentAsString)
        val second = avatars.find(target.id!!)!!.version
        assertTrue(inPlace.contentAsString.contains("\"url\":\"/avatar/$id?v=$second\""), inPlace.contentAsString)
        assertTrue(inPlace.contentAsString.contains("Profile picture updated."), inPlace.contentAsString)
        assertNotNull(first)

        val removed = run(post("/admin/users/$id/avatar/delete").header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)
        assertEquals(200, removed.status)
        assertTrue(removed.contentAsString.contains("Profile picture removed."), removed.contentAsString)
        assertNull(avatars.find(target.id!!))
    }

    @Test
    fun `an admin can't change another admin's picture, and CSRF is required`() {
        val session = signIn(account("boss", Role.ADMIN))
        val otherAdmin = account("peer", Role.ADMIN)
        val user = account("plain", Role.USER)
        UploadAvatarHandler(avatars).handle(UploadAvatar(otherAdmin.id!!, AvatarTestImages.jpeg(AvatarTestImages.twoTone(300, 300))))
        val before = avatars.find(otherAdmin.id!!)!!.version

        val upload = run(multipart("/admin/users/${otherAdmin.id!!.value}/avatar").file(photo()).header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)
        assertEquals(403, upload.status)
        val remove = run(post("/admin/users/${otherAdmin.id!!.value}/avatar/delete?q=peer").param("_csrf", csrf(session)), session)
        assertEquals("/admin/users?q=peer", remove.redirectedUrl)
        assertEquals(before, avatars.find(otherAdmin.id!!)?.version, "the other admin's picture is untouched")

        val noCsrf = run(multipart("/admin/users/${user.id!!.value}/avatar").file(photo()), session)
        assertEquals(302, noCsrf.status)
        assertNull(avatars.find(user.id!!))
    }

    @Test
    fun `a superadmin changes another admin's picture`() {
        val session = signIn(account("root", Role.SUPERADMIN))
        val admin = account("adm", Role.ADMIN)

        val upload = run(multipart("/admin/users/${admin.id!!.value}/avatar").file(photo()).header("X-Requested-With", "fetch").param("_csrf", csrf(session)), session)

        assertEquals(200, upload.status, upload.contentAsString)
        assertNotNull(avatars.find(admin.id!!))
    }

    companion object {
        private val nextIp = AtomicInteger(10)
    }
}
