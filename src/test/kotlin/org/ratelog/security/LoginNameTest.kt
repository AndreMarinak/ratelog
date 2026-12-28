package org.ratelog.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory

class LoginNameTest {

    private val users = InMemoryUserRepository()
    private val names = LoginName(users)

    @Test
    fun `the username in any capitals gives the account's own spelling`() {
        users.save(UserFactory.aUser(username = "Nicholas", email = "n.someone@example.com"))

        assertEquals("Nicholas", names.canonical("Nicholas"))
        assertEquals("Nicholas", names.canonical("nicholas"))
        assertEquals("Nicholas", names.canonical("NICHOLAS"))
    }

    @Test
    fun `an email address in any capitals gives that account's username`() {
        users.save(UserFactory.aUser(username = "Nicholas", email = "n.someone@example.com"))

        assertEquals("Nicholas", names.canonical("n.someone@example.com"))
        assertEquals("Nicholas", names.canonical("N.Someone@Example.COM"))
    }

    @Test
    fun `an exact username wins over one that differs only in capitals`() {
        users.save(UserFactory.aUser(username = "sam"))
        users.save(UserFactory.aUser(username = "Sam"))

        assertEquals("Sam", names.canonical("Sam"))
        assertEquals("sam", names.canonical("sam"))
    }

    @Test
    fun `unknown names, unknown emails, empty and over-long text match nothing`() {
        users.save(UserFactory.aUser(username = "Nicholas", email = "n.someone@example.com"))

        assertNull(names.canonical("nick"))
        assertNull(names.canonical("other@example.com"))
        assertNull(names.canonical(""))
        assertNull(names.canonical("a".repeat(LoginName.MAX_LENGTH + 1)))
    }
}
