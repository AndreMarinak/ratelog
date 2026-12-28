package org.ratelog.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.ratelog.test.MutableClock
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.TestingAuthenticationToken

class LoginThrottleFilterTest {

    private val throttle = LoginThrottle(MutableClock(), maxFailuresPerUsername = 2, maxFailuresPerIp = 100)
    private val clientIp = ClientIpResolver()
    private val filter = LoginThrottleFilter(throttle, clientIp, "/login/process", "/login?error=locked")
    private val failureHandler = ThrottlingFailureHandler(throttle, clientIp, "/login?error=true", "/login?error=locked")
    private val successHandler = ThrottlingSuccessHandler(throttle, "/")

    private fun loginPost(username: String = "admin", realIp: String? = null) = MockHttpServletRequest("POST", "/login/process").apply {
        servletPath = "/login/process"
        addParameter("username", username)
        addParameter("password", "guess")
        realIp?.let { addHeader("X-Real-IP", it) }
    }

    private fun fail(request: MockHttpServletRequest = loginPost()): MockHttpServletResponse =
        MockHttpServletResponse().also { failureHandler.onAuthenticationFailure(request, it, BadCredentialsException("bad")) }

    @Test
    fun `a sign-in for an unlocked username goes on to the password check`() {
        val chain = MockFilterChain()
        filter.doFilter(loginPost(), MockHttpServletResponse(), chain)

        assertNotNull(chain.request)
    }

    @Test
    fun `failures show the usual error until the limit, then the lock notice`() {
        assertEquals("/login?error=true", fail().redirectedUrl)
        assertEquals("/login?error=locked", fail().redirectedUrl)
    }

    @Test
    fun `an email whose account is locked gets the unknown-email answer, after the same password work`() {
        var checks = 0
        val byEmail = LoginThrottleFilter(throttle, clientIp, "/login/process", "/login?error=locked",
            resolve = { if (it == "a@example.com") "admin" else null }, dummyPasswordCheck = { checks++ })
        repeat(2) { fail() }
        val chain = MockFilterChain()
        val response = MockHttpServletResponse()

        byEmail.doFilter(loginPost("a@example.com"), response, chain)

        assertNull(chain.request, "authentication never ran")
        assertEquals("/login?error=true", response.redirectedUrl)
        assertEquals(1, checks, "a dummy password check stands in for the real one")
    }

    @Test
    fun `a locked username is refused before the password is checked`() {
        repeat(2) { fail() }
        val chain = MockFilterChain()
        val response = MockHttpServletResponse()

        filter.doFilter(loginPost(), response, chain)

        assertNull(chain.request, "authentication never ran")
        assertEquals("/login?error=locked", response.redirectedUrl)
    }

    @Test
    fun `other requests are never throttled`() {
        repeat(2) { fail() }
        val get = MockHttpServletRequest("GET", "/login/process").apply { servletPath = "/login/process"; addParameter("username", "admin") }
        val otherPost = MockHttpServletRequest("POST", "/edit-profile").apply { servletPath = "/edit-profile"; addParameter("username", "admin") }

        listOf(get, otherPost).forEach { request ->
            val chain = MockFilterChain()
            filter.doFilter(request, MockHttpServletResponse(), chain)
            assertNotNull(chain.request)
        }
    }

    @Test
    fun `a success clears the username's failures and redirects home`() {
        fail()
        val response = MockHttpServletResponse()

        successHandler.onAuthenticationSuccess(loginPost(), response, TestingAuthenticationToken("admin", null))

        assertEquals("/", response.redirectedUrl)
        assertEquals("/login?error=true", fail().redirectedUrl, "count restarted")
    }

    // --- Fork (2026-12-06): client address strategies, the slow-down, one attempt at a time, known devices ---

    private fun forwarded(xff: String?, realIp: String? = null, socket: String = "10.0.0.1") =
        loginPost(realIp = realIp).apply { remoteAddr = socket; xff?.let { addHeader("X-Forwarded-For", it) } }

    @Test
    fun `by default the client address is the right-most public X-Forwarded-For entry, never a client-sent header`() {
        // What a client sends stays on the left; the proxy appends the address it saw.
        assertEquals("203.0.113.7", clientIp.resolve(forwarded("1.2.3.4, 203.0.113.7", realIp = "5.6.7.8")))
        assertEquals("203.0.113.7", clientIp.resolve(forwarded("1.2.3.4, 203.0.113.7, 10.0.0.9, 100.64.0.1")), "internal proxy hops are skipped")
        assertEquals("2001:db8::1", clientIp.resolve(forwarded("2001:db8::1, fd00::2")))
        assertEquals("10.0.0.1", clientIp.resolve(forwarded(null, realIp = "5.6.7.8")), "no X-Forwarded-For: the socket address")
        assertEquals("10.0.0.5", clientIp.resolve(forwarded("10.0.0.5, 10.0.0.9")), "all internal: the first")
    }

    @Test
    fun `the header and socket strategies`() {
        val header = ClientIpResolver(ClientIpResolver.Strategy.HEADER)
        val socket = ClientIpResolver(ClientIpResolver.Strategy.SOCKET)
        val request = forwarded("1.2.3.4, 203.0.113.7", realIp = "198.51.100.9, 10.0.0.1")

        assertEquals("198.51.100.9", header.resolve(request))
        assertEquals("10.0.0.1", header.resolve(forwarded("1.2.3.4")), "no header: the socket address")
        assertEquals("10.0.0.1", socket.resolve(request))
        assertEquals(ClientIpResolver.Strategy.HEADER, ClientIpResolver.Strategy.parse("header"))
        assertEquals(ClientIpResolver.Strategy.FORWARDED_FOR, ClientIpResolver.Strategy.parse("forwarded-for"))
        assertThrows<IllegalArgumentException> { ClientIpResolver.Strategy.parse("x-real-ip") }
    }

    @Test
    fun `the socket address and X-Forwarded-For are read as they arrived, before Spring rewrites them`() {
        val request = forwarded("1.2.3.4, 203.0.113.7", socket = "10.0.0.1")
        var seen: String? = null
        TrustedForwardedHeaderFilter().doFilter(request, MockHttpServletResponse()) { req, _ ->
            val wrapped = req as jakarta.servlet.http.HttpServletRequest
            assertEquals("1.2.3.4", wrapped.remoteAddr, "Spring's view: the left-most entry")
            seen = clientIp.resolve(wrapped)
            assertEquals("10.0.0.1", clientIp.socketAddress(wrapped))
        }
        assertEquals("203.0.113.7", seen)
    }

    @Test
    fun `IPv6 addresses are grouped by their 64-bit network`() {
        assertEquals("2001:db8:1:2::/64", ClientIpResolver.groupKey("2001:db8:1:2:aaaa:bbbb:cccc:dddd"))
        assertEquals("2001:db8:1:2::/64", ClientIpResolver.groupKey("[2001:db8:1:2::9]"))
        assertEquals("203.0.113.7", ClientIpResolver.groupKey("203.0.113.7"))
        assertEquals("not-an-address", ClientIpResolver.groupKey("not-an-address"))
    }

    @Test
    fun `IP failures are counted per client address`() {
        val ipThrottle = LoginThrottle(MutableClock(), maxFailuresPerUsername = 100, maxFailuresPerIp = 2)
        val handler = ThrottlingFailureHandler(ipThrottle, clientIp, "/login?error=true", "/login?error=locked")
        repeat(2) { i -> handler.onAuthenticationFailure(forwarded("203.0.113.$i, 198.51.100.7").apply { setParameter("username", "user$i") }, MockHttpServletResponse(), BadCredentialsException("bad")) }

        assertTrue(ipThrottle.isLocked("anyone", "198.51.100.7"), "rotating the left part changes nothing")
        assertTrue(!ipThrottle.isLocked("anyone", "198.51.100.8"))
    }

    @Test
    fun `failures from other addresses slow the next sign-in down, inside the one-at-a-time gate`() {
        val slowThrottle = LoginThrottle(MutableClock(), maxFailuresPerUsername = 100, maxFailuresPerIp = 100, slowAfter = 2)
        val paused = mutableListOf<java.time.Duration>()
        val slowFilter = LoginThrottleFilter(slowThrottle, clientIp, "/login/process", "/login?error=locked", pause = { paused += it })
        repeat(3) { i -> slowThrottle.recordFailure("admin", "203.0.113.$i") }

        val chain = MockFilterChain()
        slowFilter.doFilter(forwarded("198.51.100.1"), MockHttpServletResponse(), chain)

        assertNotNull(chain.request, "slowed down, never refused")
        assertEquals(listOf(java.time.Duration.ofMillis(500)), paused)
    }

    @Test
    fun `a sign-in waiting too long behind another one for the same username is sent back to try again`() {
        val gateThrottle = LoginThrottle(MutableClock())
        val inside = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val first = Thread { gateThrottle.oneAtATime("admin", java.time.Duration.ofSeconds(5)) { inside.countDown(); release.await() } }.apply { start() }
        inside.await()

        assertNull(gateThrottle.oneAtATime("Admin", java.time.Duration.ofMillis(100)) { "ran" }, "the same username waits its turn")
        assertEquals("ran", gateThrottle.oneAtATime("bob", java.time.Duration.ofMillis(100)) { "ran" }, "others are not held up")

        release.countDown()
        first.join()
        assertEquals("ran", gateThrottle.oneAtATime("admin", java.time.Duration.ofMillis(100)) { "ran" })
    }

    @Test
    fun `the username-wide ceiling refuses unknown browsers but lets a known device through`() {
        val ceiling = LoginThrottle(MutableClock(), maxFailuresPerUsername = 100, maxFailuresPerIp = 100, maxFailuresPerUsernameEverywhere = 3)
        var known = false
        val ceilingFilter = LoginThrottleFilter(ceiling, clientIp, "/login/process", "/login?error=locked", pause = {}, knownDevice = { _, _ -> known })
        repeat(3) { i -> ceiling.recordFailure("admin", "203.0.113.$i") }

        val refused = MockHttpServletResponse()
        val chain = MockFilterChain()
        ceilingFilter.doFilter(forwarded("198.51.100.1"), refused, chain)
        assertNull(chain.request)
        assertEquals("/login?error=locked", refused.redirectedUrl)

        known = true
        val allowed = MockFilterChain()
        ceilingFilter.doFilter(forwarded("198.51.100.1"), MockHttpServletResponse(), allowed)
        assertNotNull(allowed.request, "the owner's device still reaches the password check")
    }
}
