package org.ratelog.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.test.MutableClock
import java.time.Duration

class LoginThrottleTest {

    private val clock = MutableClock()
    private val throttle = LoginThrottle(clock, maxFailuresPerUsername = 3, maxFailuresPerIp = 5)

    private fun fail(times: Int, username: String = "admin", ip: String = "1.1.1.1") =
        repeat(times) { throttle.recordFailure(username, ip) }

    @Test
    fun `a username locks from the failing address after its limit, not before, and never from other addresses`() {
        fail(2)
        assertFalse(throttle.isLocked("admin", "1.1.1.1"))

        fail(1)
        assertTrue(throttle.isLocked("admin", "1.1.1.1"))
        assertFalse(throttle.isLocked("admin", "9.9.9.9"), "the right password from another address still gets in (2026-12-06)")
        assertFalse(throttle.isLocked("bob", "1.1.1.1"))
    }

    @Test
    fun `usernames are matched case-insensitively and trimmed`() {
        fail(1, username = "Admin")
        fail(1, username = " admin ")
        fail(1, username = "ADMIN")

        assertTrue(throttle.isLocked("admin", "1.1.1.1"))
    }

    @Test
    fun `control and invisible characters in the name share the account's counters`() {
        // Fork (2026-12-07): the form login trims everything up to U+0020, so these could sign in as admin under fresh counters.
        fail(1, username = "\u0001admin")
        fail(1, username = "\u0000\u0002ADMIN\u001B")
        fail(1, username = "ad\u200Bmin\uFEFF")

        assertTrue(throttle.isLocked("admin", "1.1.1.1"))
        assertTrue(throttle.isLocked("\u0005admin", "1.1.1.1"), "and every other spelling is locked with it")
        assertTrue(throttle.isLocked("\u200Dadmin\u2060", "1.1.1.1"))
    }

    @Test
    fun `the owner's check leaves out only the username-wide ceiling`() {
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME_EVERYWHERE) { i -> throttle.recordFailure("carol", "10.0.${i / 200}.${i % 200}") }
        assertTrue(throttle.isLocked("carol", "203.0.113.9"), "a new browser is locked out by the ceiling")
        assertFalse(throttle.isLockedForOwner("carol", "203.0.113.9"), "the signed-in owner isn't (token form)")

        fail(3, username = "carol", ip = "203.0.113.9")
        assertTrue(throttle.isLockedForOwner("carol", "203.0.113.9"), "the owner's own address still locks after its limit")
    }

    @Test
    fun `the lock expires after the lock duration`() {
        fail(3)
        clock.advance(LoginThrottle.LOCK_DURATION.minusSeconds(1))
        assertTrue(throttle.isLocked("admin", "1.1.1.1"))

        clock.advance(Duration.ofSeconds(1))
        assertFalse(throttle.isLocked("admin", "1.1.1.1"))
    }

    @Test
    fun `attempts made while locked do not extend the lock`() {
        val pairOnly = LoginThrottle(clock, maxFailuresPerUsername = 3, maxFailuresPerIp = 1000)
        repeat(3) { pairOnly.recordFailure("admin", "1.1.1.1") }
        clock.advance(Duration.ofMinutes(10))
        repeat(20) { pairOnly.recordFailure("admin", "1.1.1.1") }

        clock.advance(Duration.ofMinutes(5))
        assertFalse(pairOnly.isLocked("admin", "1.1.1.1"), "still expires 15 minutes after it started")
    }

    @Test
    fun `failures older than the window are forgotten`() {
        fail(2)
        clock.advance(LoginThrottle.WINDOW)
        fail(2)

        assertFalse(throttle.isLocked("admin", "1.1.1.1"))
    }

    @Test
    fun `one IP trying many usernames is locked by its own limit`() {
        listOf("a1", "a2", "a3", "a4", "a5").forEach { fail(1, username = it, ip = "6.6.6.6") }

        assertTrue(throttle.isLocked("someone-new", "6.6.6.6"))
        assertFalse(throttle.isLocked("someone-new", "7.7.7.7"))
    }

    @Test
    fun `a success clears the username's failures but keeps the IP's`() {
        fail(2, ip = "6.6.6.6")
        throttle.recordSuccess("admin")
        fail(2, ip = "6.6.6.6")
        assertFalse(throttle.isLocked("admin", "6.6.6.6"), "username count restarted after the success")

        fail(1, username = "other", ip = "6.6.6.6")
        assertTrue(throttle.isLocked(null, "6.6.6.6"), "IP count kept all 5 failures")
    }

    @Test
    fun `unknown usernames are counted exactly like real ones`() {
        fail(3, username = "does-not-exist")

        assertTrue(throttle.isLocked("does-not-exist", "1.1.1.1"))
    }

    @Test
    fun `blank usernames and IPs are ignored`() {
        repeat(10) { throttle.recordFailure("  ", null) }

        assertEquals(0, throttle.trackedKeys())
        assertFalse(throttle.isLocked("", ""))
    }

    @Test
    fun `a flood of distinct usernames is capped while active locks are kept`() {
        val small = LoginThrottle(clock, maxFailuresPerUsername = 2, maxFailuresPerIp = 1_000_000, maxTrackedKeys = 50)
        repeat(2) { small.recordFailure("admin", null) }
        repeat(500) { small.recordFailure("spray$it", null) }

        assertTrue(small.trackedKeys() <= 51)
        assertTrue(small.isLocked("admin", null))
    }

    // --- Fork (2026-12-06): the username-wide ceiling, the slow-down and IPv6 networks ---

    private val wide = LoginThrottle(clock, maxFailuresPerUsername = 3, maxFailuresPerIp = 5, maxFailuresPerUsernameEverywhere = 8, slowAfter = 2, maxDelay = Duration.ofSeconds(1))

    @Test
    fun `failures spread over many addresses reach the username's ceiling, which a known device skips`() {
        repeat(7) { i -> wide.recordFailure("admin", "203.0.113.$i") }
        assertFalse(wide.isLocked("admin", "198.51.100.1"))

        wide.recordFailure("admin", "203.0.113.99")
        assertTrue(wide.isLocked("admin", "198.51.100.1"), "every address, every browser without the cookie")
        assertFalse(wide.isLocked("admin", "198.51.100.1") { true }, "a known device still gets to the password check")
        assertFalse(wide.isLocked("bob", "198.51.100.1"))

        wide.recordSuccess("admin")
        assertTrue(wide.isLocked("admin", "198.51.100.1"), "a sign-in on a known device doesn't lift the ceiling for others")
        clock.advance(LoginThrottle.LOCK_DURATION)
        assertFalse(wide.isLocked("admin", "198.51.100.1"))
    }

    @Test
    fun `failures from other addresses slow sign-ins down, doubling up to the cap`() {
        assertEquals(Duration.ZERO, wide.delayFor("admin", "198.51.100.1"))
        repeat(2) { i -> wide.recordFailure("admin", "203.0.113.$i") }
        assertEquals(Duration.ofMillis(250), wide.delayFor("admin", "198.51.100.1"))
        wide.recordFailure("admin", "203.0.113.2")
        assertEquals(Duration.ofMillis(500), wide.delayFor("admin", "198.51.100.1"))
        repeat(3) { i -> wide.recordFailure("admin", "203.0.113.${10 + i}") }
        assertEquals(Duration.ofSeconds(1), wide.delayFor("admin", "198.51.100.1"), "capped")

        assertEquals(Duration.ZERO, wide.delayFor("bob", "198.51.100.1"))
        wide.recordSuccess("admin")
        assertEquals(Duration.ZERO, wide.delayFor("admin", "198.51.100.1"), "a correct password resets it")
    }

    @Test
    fun `an address's own failures don't slow it down`() {
        repeat(2) { wide.recordFailure("admin", "203.0.113.1") }

        assertEquals(Duration.ZERO, wide.delayFor("admin", "203.0.113.1"))
        assertEquals(Duration.ofMillis(250), wide.delayFor("admin", "203.0.113.2"))
    }

    @Test
    fun `IPv6 addresses of one 64-bit network count as one address`() {
        listOf("1", "2", "3").forEach { wide.recordFailure("admin", "2001:db8:1:2::$it") }
        assertTrue(wide.isLocked("admin", "2001:db8:1:2:ffff::1"), "the pair lock covers the network")
        assertFalse(wide.isLocked("admin", "2001:db8:1:3::1"))

        listOf("a", "b").forEach { wide.recordFailure(it, "2001:db8:1:2::$it") }
        assertTrue(wide.isLocked("someone-new", "2001:db8:1:2::42"), "5 failures from the network lock it")
    }

    @Test
    fun `lock logs show a masked username and a shortened address`() {
        assertEquals("ad…(5)", LoginThrottle.maskUser("user:admin"))
        assertEquals("203.0.113.x", LoginThrottle.maskIp("203.0.113.7"))
        assertEquals("2001:db8:1::", LoginThrottle.maskIp("2001:db8:1:2::/64"))
    }
}
