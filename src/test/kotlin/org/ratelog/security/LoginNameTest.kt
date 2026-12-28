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
    fun `two accounts that differ only in capitals resolve by exact spelling only, never by a third one`() {
        users.save(UserFactory.aUser(username = "sam", email = "sam@example.com"))
        users.save(UserFactory.aUser(username = "Sam", email = "SAM@example.com"))

        assertEquals("Sam", names.canonical("Sam"))
        assertEquals("sam", names.canonical("sam"))
        assertNull(names.canonical("SAM"))
        assertEquals("sam", names.canonical("sam@example.com"))
        assertEquals("Sam", names.canonical("SAM@example.com"))
        assertNull(names.canonical("Sam@Example.com"))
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
