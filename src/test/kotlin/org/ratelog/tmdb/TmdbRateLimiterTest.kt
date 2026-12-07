package org.ratelog.tmdb

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.ratelog.Lang
import org.ratelog.Role
import org.ratelog.user.AppUserDetails
import org.ratelog.user.User
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.time.Duration

class TmdbRateLimiterTest {

    @AfterEach
    fun tearDown() {
        RequestContextHolder.resetRequestAttributes()
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a page waits a bounded time for a permit, then gets TmdbBusyException`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1000, maxWait = Duration.ofMillis(150))
        repeat(1000) { limiter.acquire() } // this second's budget, used up at once

        val started = System.nanoTime()
        assertThrows<TmdbBusyException> { limiter.acquire() }
        val waitedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(waitedMs in 100..900, "waited $waitedMs ms")
    }

    @Test
    fun `background work waits for the next second's permits`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1, maxWait = Duration.ofMillis(50))
        limiter.acquire()

        TmdbRateLimiter.patiently { limiter.acquire() }
    }

    @Test
    fun `a signed-in account has at most N TMDB-using requests at once, and the slot frees when the request ends`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1000, maxWait = Duration.ofMillis(100), perAccountInFlight = 1)
        val first = request(account = 7)
        limiter.acquire()
        limiter.acquire() // the same request keeps its slot
        assertEquals(1, limiter.slotsInUse(7))

        request(account = 7)
        assertThrows<TmdbBusyException> { limiter.acquire() }

        request(account = 8)
        limiter.acquire() // other accounts are unaffected

        first.requestCompleted()
        assertEquals(0, limiter.slotsInUse(7))
        request(account = 7)
        limiter.acquire()
    }

    @Test
    fun `worker threads and signed-out requests take no account slot`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1000, maxWait = Duration.ofMillis(50), perAccountInFlight = 1)
        SecurityContextHolder.getContext().authentication = auth(7)
        repeat(3) { limiter.acquire() } // no request bound to this thread
        assertEquals(0, limiter.slotsInUse(7))

        SecurityContextHolder.clearContext()
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(MockHttpServletRequest()))
        repeat(3) { limiter.acquire() }
    }

    private fun request(account: Long): ServletRequestAttributes {
        val attributes = ServletRequestAttributes(MockHttpServletRequest())
        RequestContextHolder.setRequestAttributes(attributes)
        SecurityContextHolder.getContext().authentication = auth(account)
        return attributes
    }

    private fun auth(account: Long): UsernamePasswordAuthenticationToken {
        val principal = AppUserDetails(User.Id(account), "u$account", "u$account@example.com", "x", Lang.en, Lang.en, Role.USER)
        return UsernamePasswordAuthenticationToken(principal, null, principal.authorities)
    }
}
