package org.ratelog.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Username

/** One reading of a typed username for the lock, the login form and account names (fork, 2026-12-07). */
class LoginUsernameTest {

    @Test
    fun `every spelling that could reach an account has its key`() {
        listOf("admin", " Admin ", "\u0001admin", "\u0000\u001Fadmin\u0007", "\u200Badmin", "ad\u200Dmin\uFEFF", "\u202Eadmin",
            "admin\u2028", " admin", "ㅤadmin", "ad͏min").forEach { assertEquals("admin", LoginUsername.key(it), it) }
        assertNull(LoginUsername.key("\u0001\u200B "))
        assertNull(LoginUsername.key(null))
    }

    @Test
    fun `hidden characters are found, ordinary names pass`() {
        listOf("\u0001a", "a\u200B", "a\u200C", "a\uFEFF", "a\u2060", "a\u200E", "a\u00AD", "a\uD800", "a\uDB40\uDC01").forEach {
            assertTrue(LoginUsername.hasHidden(it), it)
        }
        listOf("andre", "lock_1-x", " admin ", "Ünïcödé").forEach { assertFalse(LoginUsername.hasHidden(it), it) }
        assertEquals("admin", LoginUsername.trimmed("\t admin "))
    }

    @Test
    fun `account names can't hold them (signup, account creation and rename all parse names this way)`() {
        listOf("\u0001carol", "carol\u200B", "car\u00ADol", " carol", "carol\n").forEach { assertTrue(Username.parse(it).isLeft(), it) }
        assertTrue(Username.parse("carol_1").isRight())
    }
}
