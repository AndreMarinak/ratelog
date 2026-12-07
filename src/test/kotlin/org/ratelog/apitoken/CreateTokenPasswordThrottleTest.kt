package org.ratelog.apitoken

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.mockito.kotlin.mock
import org.ratelog.apitoken.create.CreateApiTokenHandler
import org.ratelog.apitoken.revoke.RevokeApiTokenHandler
import org.ratelog.security.ClientIpResolver
import org.ratelog.security.LoginThrottle
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fork (2026-12-07): the token form's password check runs one at a time per username, with the lock re-checked inside, so
 * parallel guesses from one session can't get more password comparisons than the sign-in lock allows.
 */
class CreateTokenPasswordThrottleTest {

    /** A slow password check that counts how often a password was compared (the window a race would use). */
    private class CountingEncoder : PasswordEncoder {
        val comparisons = AtomicInteger()
        override fun encode(raw: CharSequence) = "encoded_$raw"
        override fun matches(raw: CharSequence, encoded: String): Boolean {
            comparisons.incrementAndGet()
            Thread.sleep(20)
            return encoded == "encoded_$raw"
        }
    }

    private val users = InMemoryUserRepository()
    private val user = users.save(UserFactory.aUser(username = "victim", passwordHash = "encoded_right-password"))
    private val tokens = InMemoryApiTokenRepository()
    private val encoder = CountingEncoder()
    private val throttle = LoginThrottle()
    private val pauses = AtomicInteger()
    private val controller = ApiSettingsController(
        apiTokenRepository = tokens,
        createHandler = CreateApiTokenHandler(tokens, users, encoder),
        revokeHandler = mock<RevokeApiTokenHandler>(),
        apiGuide = ApiGuide(),
        loginThrottle = throttle,
        clientIp = ClientIpResolver(ClientIpResolver.Strategy.SOCKET),
    ).also { it.pause = { _: Duration -> pauses.incrementAndGet() } }

    private fun attempt(password: String, ip: String = "203.0.113.7"): Any? {
        val flash = RedirectAttributesModelMap()
        controller.create(user, "Claude", password, MockHttpServletRequest().apply { remoteAddr = ip }, flash)
        return flash.flashAttributes["error"] ?: "created"
    }

    @Test
    @Timeout(60)
    fun `parallel wrong passwords get no more comparisons than the lock allows, and the lock holds`() {
        val pool = Executors.newFixedThreadPool(16)
        val start = CountDownLatch(1)
        try {
            // Submit everything, then release them together (invokeAll would wait for tasks still held by the latch).
            val futures = (1..40).map { i -> pool.submit(Callable { start.await(10, TimeUnit.SECONDS); attempt("guess-$i") }) }
            start.countDown()
            val answers = futures.map { it.get(60, TimeUnit.SECONDS) }

            assertEquals(LoginThrottle.MAX_FAILURES_PER_USERNAME, encoder.comparisons.get(), "password comparisons")
            assertEquals(LoginThrottle.MAX_FAILURES_PER_USERNAME - 1, answers.count { it == "api.token.error.password" }, "answers $answers")
            assertTrue(answers.all { it == "api.token.error.password" || it == "api.token.error.locked" }, "answers $answers")
        } finally {
            pool.shutdownNow()
        }

        assertEquals("api.token.error.locked", attempt("right-password"), "the right password waits out the lock too")
        assertEquals(LoginThrottle.MAX_FAILURES_PER_USERNAME, encoder.comparisons.get(), "not even compared while locked")
        assertTrue(tokens.findByUserId(user.id!!).isEmpty())
    }

    @Test
    fun `failures from other addresses slow the check down before the password is compared`() {
        repeat(LoginThrottle.SLOW_AFTER) { throttle.recordFailure("victim", "198.51.100.$it") }

        assertEquals("created", attempt("right-password"))
        assertEquals(1, pauses.get(), "the delay was applied")
    }
}
