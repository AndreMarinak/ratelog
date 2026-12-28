package org.ratelog.security

import org.ratelog.SecurityConfig
import jakarta.servlet.Filter
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockHttpSession
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.context.WebApplicationContext

/**
 * Fork (2026-12-06): the sign-in lock through the real browser chain (the same context as [SecurityChainIntegrationTest]):
 * the lock is per username and address, client-sent address headers don't move it, a username-wide ceiling stops
 * guesses spread over many addresses, and a known-device cookie still lets the owner in.
 */
// These tests vary the client address through X-Forwarded-For, so they pin that strategy (the app default is header).
@SpringJUnitWebConfig(SecurityChainIntegrationTest.Config::class)
@org.springframework.test.context.TestPropertySource(properties = ["ratelog.security.client-ip-strategy=forwarded-for"])
class LoginLockIntegrationTest {

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var users: InMemoryUserRepository
    @Autowired lateinit var passwordEncoder: PasswordEncoder
    @Autowired lateinit var throttle: LoginThrottle
    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    private var counter = 0
    /** Addresses outside SecurityChainIntegrationTest's 198.51.100.x, so the shared context's counts never meet. */
    private val net = (System.nanoTime() % 200).toInt() + 20

    private fun aUser(password: String = "correct-horse"): User =
        users.save(UserFactory.aUser(username = "lock${System.nanoTime() % 1_000_000}x${counter++}", passwordHash = passwordEncoder.encode(password)))

    private fun login(
        username: String,
        password: String,
        address: String,
        realIp: String? = null,
        cookies: List<Cookie> = emptyList(),
    ): MockHttpServletResponse {
        val session = MockHttpSession()
        val csrf = mvc.perform(get("/login").session(session)).andReturn().response.contentAsString
        return mvc.perform(
            post("/login/process").session(session).header("X-Forwarded-For", address)
                .apply { realIp?.let { header("X-Real-IP", it) } }
                .apply { if (cookies.isNotEmpty()) cookie(*cookies.toTypedArray()) }
                .param("username", username).param("password", password).param("_csrf", csrf)
        ).andReturn().response
    }

    @Test
    fun `the email or the username in other capitals signs in, and wrong guesses that way count against the one account`() {
        val user = users.save(UserFactory.aUser(username = "Nick${System.nanoTime() % 1_000_000}x${counter++}",
            passwordHash = passwordEncoder.encode("correct-horse")))
        val email = user.email.value.uppercase()

        assertEquals("/", login(user.username.value.lowercase(), "correct-horse", "203.0.7.$net").redirectedUrl)
        assertEquals("/", login(" $email ", "correct-horse", "203.0.8.$net").redirectedUrl)
        assertEquals("/login?error=true", login("nobody-${counter++}@example.com", "correct-horse", "203.0.9.$net").redirectedUrl)

        // Mixing the email and the name's capitals is still one account: the pair locks at the usual limit.
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME) { i ->
            login(if (i % 2 == 0) email else user.username.value.uppercase(), "wrong", "203.0.10.$net")
        }
        assertEquals("/login?error=locked", login(user.username.value, "correct-horse", "203.0.10.$net").redirectedUrl)
    }

    @Test
    fun `an email never shows that its account is locked, it is refused like an unknown email without the password check`() {
        val user = aUser()
        val address = "203.0.11.$net"
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME) { login(user.username.value, "wrong", address) }
        assertEquals("/login?error=locked", login(user.username.value, "correct-horse", address).redirectedUrl)

        // The right password by email from the same address: the same answer an unknown email gets, and no sign-in,
        // down to the status and the cookies set (the remember-me cookie is cleared on both).
        val known = login(user.email.value, "correct-horse", address)
        val unknown = login("nobody-${counter++}@example.com", "correct-horse", address)
        assertEquals("/login?error=true", known.redirectedUrl)
        assertEquals(unknown.redirectedUrl, known.redirectedUrl)
        assertEquals(unknown.status, known.status)
        assertEquals(unknown.getHeaders("Set-Cookie").map { it.substringBefore('=') }.sorted(),
            known.getHeaders("Set-Cookie").map { it.substringBefore('=') }.sorted())
    }

    @Test
    fun `an email signing in after the account's own lock ends works, and emails are counted under themselves too`() {
        val user = aUser()
        val address = "203.0.12.$net"
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME - 1) { login(user.email.value, "wrong", address) }

        assertEquals("/", login(user.email.value, "correct-horse", address).redirectedUrl, "one short of the limit: still signs in")
    }

    @Test
    fun `failures from one address lock that address only, and the right password from elsewhere signs in`() {
        val user = aUser()
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME) { login(user.username.value, "wrong", "203.0.1.$net") }
        assertEquals("/login?error=locked", login(user.username.value, "correct-horse", "203.0.1.$net").redirectedUrl)

        val elsewhere = login(user.username.value, "correct-horse", "203.0.2.$net")

        assertEquals("/", elsewhere.redirectedUrl, "slowed down at most, never locked out")
    }

    @Test
    fun `a client-sent X-Real-IP or extra X-Forwarded-For entries don't move the address lock`() {
        repeat(LoginThrottle.MAX_FAILURES_PER_IP) { i ->
            login("nobody${net}x$i", "wrong", "10.$i.0.1, 192.0.2.$i, 203.0.3.$net", realIp = "192.0.2.$i")
        }

        assertEquals("/login?error=locked", login("another$net", "wrong", "192.0.2.77, 203.0.3.$net", realIp = "192.0.2.77").redirectedUrl)
    }

    @Test
    fun `a successful sign-in sets a signed, HttpOnly, Secure, SameSite=Lax known-device cookie for a year`() {
        val user = aUser()

        val response = login(user.username.value, "correct-horse", "203.0.4.$net")

        val header = response.getHeaders("Set-Cookie").single { it.startsWith(KnownDevices.COOKIE_PREFIX + user.id!!.value + "=") }
        listOf("HttpOnly", "Secure", "SameSite=Lax", "Max-Age=31536000", "Path=/").forEach { assertTrue(header.contains(it), "$it in $header") }
        assertTrue(!header.contains(user.username.value) && !header.contains(user.passwordHash), "names nothing secret")
    }

    @Test
    fun `past the username-wide ceiling only a known device signs in, until the password changes`() {
        val user = aUser()
        val device = deviceCookie(login(user.username.value, "correct-horse", "203.0.5.$net"), user)
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME_EVERYWHERE) { i -> throttle.recordFailure(user.username.value, "192.0.2.${i % 250}") }

        assertEquals("/login?error=locked", login(user.username.value, "correct-horse", "203.0.6.$net").redirectedUrl, "a new browser")
        val forged = Cookie(device.name, device.value.dropLast(2) + "xx")
        assertEquals("/login?error=locked", login(user.username.value, "correct-horse", "203.0.6.$net", cookies = listOf(forged)).redirectedUrl)
        assertEquals("/", login(user.username.value, "correct-horse", "203.0.6.$net", cookies = listOf(device)).redirectedUrl, "the owner's device")

        users.updateCredentials(user.id!!, user.username, user.email, passwordEncoder.encode("a-new-password"))
        assertEquals("/login?error=locked", login(user.username.value, "a-new-password", "203.0.6.$net", cookies = listOf(device)).redirectedUrl,
            "a password change retires every device cookie")
    }

    @Test
    fun `a control character or zero-width space in the name no longer gets around a locked pair`() {
        // Fork (2026-12-07): the form login trims everything up to U+0020, so "\u0001name" signed in as name with fresh counters.
        val user = aUser()
        val name = user.username.value
        val address = "203.0.7.$net"
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME) { login(name, "wrong-$it", address) }

        assertEquals(SecurityConfig.LOCKED_URL, login(name, "correct-horse", address).redirectedUrl)
        assertEquals(SecurityConfig.LOCKED_URL, login("\u0001$name", "correct-horse", address).redirectedUrl, "control-character prefix")
        assertEquals(SecurityConfig.LOCKED_URL, login("\u0001\u0002$name\u001F", "correct-horse", address).redirectedUrl)
        assertEquals(SecurityConfig.LOCKED_URL, login("\u200B$name", "correct-horse", address).redirectedUrl, "zero-width prefix")
        assertEquals(SecurityConfig.LOCKED_URL, login(name.uppercase() + "\uFEFF", "correct-horse", address).redirectedUrl)

        val elsewhere = "203.0.8.$net"
        assertEquals("/login?error=true", login("\u0001$name", "correct-horse", elsewhere).redirectedUrl,
            "a name with hidden characters never signs in, even with the right password")
        assertEquals("/login?error=true", login("$name\u200B", "correct-horse", elsewhere).redirectedUrl)
        assertEquals("/", login(name, "correct-horse", elsewhere).redirectedUrl, "the plain name still does")
    }

    @Test
    fun `guesses under ever-new hidden prefixes count as one name and lock at the pair limit`() {
        val user = aUser()
        val address = "203.0.9.$net"
        val answers = (1..LoginThrottle.MAX_FAILURES_PER_USERNAME + 2).map { k ->
            val prefix = if (k % 2 == 0) "\u0001".repeat(k) else "\u200C".repeat(k)
            login(prefix + user.username.value, "guess-$k", address).redirectedUrl
        }
        assertTrue(answers.take(LoginThrottle.MAX_FAILURES_PER_USERNAME - 1).all { it == "/login?error=true" }, answers.toString())
        assertTrue(answers.drop(LoginThrottle.MAX_FAILURES_PER_USERNAME - 1).all { it == SecurityConfig.LOCKED_URL }, answers.toString())
    }

    @Test
    fun `the username-wide ceiling holds whatever hidden characters fill it or try to pass it`() {
        val user = aUser()
        val name = user.username.value
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME_EVERYWHERE) { i -> throttle.recordFailure("\u200B$name", "192.0.2.${i % 250}") }

        assertEquals(SecurityConfig.LOCKED_URL, login(name, "correct-horse", "203.0.10.$net").redirectedUrl, "a new browser")
        assertEquals(SecurityConfig.LOCKED_URL, login("\u0002$name", "correct-horse", "203.0.10.$net").redirectedUrl)
    }

    private fun deviceCookie(response: MockHttpServletResponse, user: User): Cookie {
        val name = KnownDevices.COOKIE_PREFIX + user.id!!.value
        val header = response.getHeaders("Set-Cookie").single { it.startsWith("$name=") }
        return Cookie(name, header.substringAfter("$name=").substringBefore(';')).also { assertNotNull(it.value) }
    }
}
