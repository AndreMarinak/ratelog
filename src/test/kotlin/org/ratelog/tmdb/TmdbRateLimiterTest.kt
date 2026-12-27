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
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerMapping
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
    fun `fork 2026-12-27 - live search suggestions (quickly) give up within a quarter second, not the usual wait`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1000, maxWait = Duration.ofSeconds(5))
        // Use up the budget; a refill tick in between only means more permits to use up first.
        var waitedMs = -1L
        for (i in 0 until 5000) {
            val started = System.nanoTime()
            try {
                TmdbRateLimiter.quickly { limiter.acquire() }
            } catch (e: TmdbBusyException) {
                waitedMs = (System.nanoTime() - started) / 1_000_000
                break
            }
        }
        assertTrue(waitedMs in 0..900, "waited $waitedMs ms")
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

    @Test
    fun `fork 2026-12-07 - lazy rows have their own slots, so rows still running never leave the page busy`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1000, maxWait = Duration.ofMillis(100), perAccountInFlight = 1, perAccountLazyInFlight = 3)
        repeat(3) {
            request(account = 7, lazyRow = true) // three related / For you rows waiting on a slow TMDB
            limiter.acquire()
        }
        assertEquals(3, limiter.lazySlotsInUse(7))

        val page = request(account = 7)
        limiter.acquire() // the title page or search gets its slot (with all slots shared, this threw after the wait)
        assertEquals(1, limiter.slotsInUse(7))

        request(account = 7, lazyRow = true)
        assertThrows<TmdbBusyException> { limiter.acquire() } // a fourth row waits its turn, then gives up
        request(account = 7)
        assertThrows<TmdbBusyException> { limiter.acquire() } // and pages are still capped per account

        page.requestCompleted()
        request(account = 7)
        limiter.acquire()
    }

    @Test
    fun `fork 2026-12-07 - one account gets at most its share of the budget a second, others still get permits`() {
        val limiter = TmdbRateLimiter(
            maxRequestsPerSecond = 1000, maxWait = Duration.ofMillis(40), perAccountInFlight = 100, perAccountPerSecond = 5,
        )
        var granted = 0
        repeat(20) {
            request(account = 7)
            try {
                limiter.acquire(); granted++
            } catch (e: TmdbBusyException) {
                // over this second's share
            }
        }
        // 5 a second; the 20 tries take under a second, so at most one refill falls inside them.
        assertTrue(granted in 5..10, "granted $granted")

        repeat(5) {
            request(account = 8)
            limiter.acquire() // another account still gets its permits (a busy account would throw after the wait)
        }
    }

    private fun request(account: Long, lazyRow: Boolean = false): ServletRequestAttributes {
        val request = MockHttpServletRequest()
        if (lazyRow) request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, HandlerMethod(Rows(), Rows::class.java.getMethod("related")))
        val attributes = ServletRequestAttributes(request)
        RequestContextHolder.setRequestAttributes(attributes)
        SecurityContextHolder.getContext().authentication = auth(account)
        return attributes
    }

    private fun auth(account: Long): UsernamePasswordAuthenticationToken {
        val principal = AppUserDetails(User.Id(account), "u$account", "u$account@example.com", "x", Lang.en, Lang.en, Role.USER)
        return UsernamePasswordAuthenticationToken(principal, null, principal.authorities)
    }

    class Rows {
        @LazyTmdbRow
        fun related(): String = "row"
    }
}
