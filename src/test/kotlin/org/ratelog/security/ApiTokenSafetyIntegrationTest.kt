package org.ratelog.security

import jakarta.servlet.Filter
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.SecurityConfig
import org.ratelog.annotations.CurrentUserArgumentResolver
import org.ratelog.api.ApiSecurityConfig
import org.ratelog.apitoken.ApiToken
import org.ratelog.apitoken.ApiTokens
import org.ratelog.apitoken.admin.AdminApiTokensController
import org.ratelog.apitoken.admin.RevokeAllApiTokensHandler
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.customlist.share.SharedListAccess
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.ratelog.user.UserDetailsService
import org.ratelog.user.UserRepository
import org.ratelog.user.edit.EditUserController
import org.ratelog.user.edit.EditUserHandler
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * Fork (2026-12-07): API token safety through the real browser and API chains (SecurityConfig + ApiSecurityConfig): a new
 * password (own change or an admin reset) and an admin's "Revoke API tokens" cut off the account's tokens at once.
 */
@SpringJUnitWebConfig(ApiTokenSafetyIntegrationTest.Config::class)
class ApiTokenSafetyIntegrationTest {

    @Configuration
    @EnableWebMvc
    @Import(
        SecurityConfig::class, ApiSecurityConfig::class, RateLimitConfig::class,
        EditUserController::class, EditUserHandler::class, AdminApiTokensController::class, RevokeAllApiTokensHandler::class,
    )
    class Config : WebMvcConfigurer {
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun apiTokenRepository(): InMemoryApiTokenRepository = InMemoryApiTokenRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)
        @Bean fun messageSource() = ResourceBundleMessageSource().apply { setBasenames("messages"); setDefaultEncoding("UTF-8") }
        @Bean fun sharedListAccess() = SharedListAccess(InMemorySharedListRepository())
        @Bean fun pages() = Pages()

        override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
            resolvers.add(CurrentUserArgumentResolver())
        }
    }

    @RestController
    class Pages {
        /** Stands in for the login page; hands out the CSRF token. */
        @GetMapping("/login")
        fun login(request: HttpServletRequest): String = (request.getAttribute(CsrfToken::class.java.name) as CsrfToken).token

        @GetMapping("/api/v1/stub") fun api() = mapOf("ok" to true)
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var users: InMemoryUserRepository
    @Autowired lateinit var tokens: InMemoryApiTokenRepository
    @Autowired lateinit var passwordEncoder: PasswordEncoder
    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    private var counter = 0
    private val ip = "198.51.100.${(System.nanoTime() % 250).toInt()}"

    private fun anAccount(role: Role = Role.USER, password: String = "correct-horse"): User =
        users.save(UserFactory.aUser(username = "t${System.nanoTime() % 1_000_000}x${counter++}", role = role, passwordHash = passwordEncoder.encode(password)))

    private fun tokenFor(user: User): String = ApiTokens.generate().also { raw ->
        tokens.save(ApiToken(null, user.id!!, "t", ApiTokens.hash(raw), raw.take(8), System.currentTimeMillis(), System.currentTimeMillis()))
    }

    private fun apiStatus(raw: String): Int =
        mvc.perform(get("/api/v1/stub").header("Authorization", "Bearer $raw")).andReturn().response.status

    private fun csrf(session: MockHttpSession): String = mvc.perform(get("/login").session(session)).andReturn().response.contentAsString

    private fun signedIn(user: User, password: String = "correct-horse"): MockHttpSession = MockHttpSession().also { session ->
        val result = mvc.perform(
            post("/login/process").session(session).header("X-Real-IP", ip)
                .param("username", user.username.value).param("password", password).param("_csrf", csrf(session))
        ).andReturn()
        assertEquals("/", result.response.redirectedUrl)
    }

    private fun flash(result: MvcResult, key: String): Any? = result.flashMap[key]

    @Test
    fun `changing your own password revokes your tokens, and a token made afterwards works`() {
        val user = anAccount()
        val old = tokenFor(user)
        val otherUsersToken = tokenFor(anAccount())
        assertEquals(200, apiStatus(old))
        val session = signedIn(user)

        val result = mvc.perform(
            post("/edit-profile").session(session).param("_csrf", csrf(session))
                .param("username", user.username.value).param("email", user.email.value)
                .param("currentPassword", "correct-horse").param("newPassword", "a-new-password-1")
        ).andReturn()

        assertEquals("edit.success.user.updated.tokens.revoked", flash(result, "success"))
        assertEquals(401, apiStatus(old), "the old token stops working")
        assertEquals(200, apiStatus(otherUsersToken), "other accounts keep theirs")
        assertEquals(200, apiStatus(tokenFor(user)), "a new token works")
    }

    @Test
    fun `an edit without a new password keeps the tokens`() {
        val user = anAccount()
        val raw = tokenFor(user)
        val session = signedIn(user)

        val result = mvc.perform(
            post("/edit-profile").session(session).param("_csrf", csrf(session))
                .param("username", user.username.value).param("email", "kept-${counter++}@example.com")
                .param("currentPassword", "correct-horse").param("newPassword", "")
        ).andReturn()

        assertEquals("edit.success.user.updated", flash(result, "success"))
        assertEquals(200, apiStatus(raw))
    }

    @Test
    fun `a superadmin password reset revokes the account's tokens`() {
        val superadmin = anAccount(Role.SUPERADMIN)
        val target = anAccount()
        val raw = tokenFor(target)
        val session = signedIn(superadmin)

        val result = mvc.perform(
            post("/admin/users/${target.id!!.value}").session(session).param("_csrf", csrf(session))
                .param("username", target.username.value).param("email", target.email.value)
                .param("newPassword", "reset-password-1").param("role", "USER")
        ).andReturn()

        assertEquals("admin.success.user.updated.tokens.revoked", flash(result, "success"))
        assertEquals(401, apiStatus(raw))
    }

    @Test
    fun `an admin revokes all of a user's tokens, an admin can't reach another admin's and a user can't use it`() {
        val admin = anAccount(Role.ADMIN)
        val target = anAccount()
        val first = tokenFor(target)
        val second = tokenFor(target)
        val otherAdmin = anAccount(Role.ADMIN)
        val otherAdminToken = tokenFor(otherAdmin)
        val session = signedIn(admin)

        val result = mvc.perform(post("/admin/users/${target.id!!.value}/api-tokens/revoke").session(session).param("_csrf", csrf(session))).andReturn()
        assertEquals("admin.api.tokens.revoked", flash(result, "success"))
        assertEquals(401, apiStatus(first))
        assertEquals(401, apiStatus(second))

        val refused = mvc.perform(post("/admin/users/${otherAdmin.id!!.value}/api-tokens/revoke").session(session).param("_csrf", csrf(session))).andReturn()
        assertEquals("admin.error.forbidden", flash(refused, "error"))
        assertEquals(200, apiStatus(otherAdminToken))

        val user = anAccount()
        val victim = tokenFor(admin)
        val userSession = signedIn(user)
        val byUser = mvc.perform(post("/admin/users/${admin.id!!.value}/api-tokens/revoke").session(userSession).param("_csrf", csrf(userSession))).andReturn()
        assertTrue(byUser.response.status in setOf(302, 403), "refused by the admin URL rule")
        assertEquals(200, apiStatus(victim))
        assertTrue(tokens.findByUserId(admin.id!!).isNotEmpty())
    }
}
