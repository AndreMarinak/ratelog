package org.ratelog.apitoken

import arrow.core.getOrElse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.apitoken.create.CreateApiTokenCommand
import org.ratelog.apitoken.create.CreateApiTokenError
import org.ratelog.apitoken.create.CreateApiTokenHandler
import org.ratelog.apitoken.revoke.RevokeApiTokenCommand
import org.ratelog.apitoken.revoke.RevokeApiTokenError
import org.ratelog.apitoken.revoke.RevokeApiTokenHandler
import org.ratelog.test.FakePasswordEncoder
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User

class ApiTokenHandlersTest {

    private val repository = InMemoryApiTokenRepository()
    private val users = InMemoryUserRepository().apply {
        save(UserFactory.aUser(id = 1, username = "one"))
        save(UserFactory.aUser(id = 2, username = "two"))
    }
    private val create = CreateApiTokenHandler(repository, users, FakePasswordEncoder())
    private val revoke = RevokeApiTokenHandler(repository)

    @Test
    fun `creates a token and stores only its hash`() {
        val created = create.handle(CreateApiTokenCommand(User.Id(1), "  Claude  ", "password")).getOrElse { error("unexpected $it") }

        assertTrue(created.plainToken.startsWith(ApiTokens.PREFIX))
        assertEquals("Claude", created.token.name)
        assertNotEquals(created.plainToken, created.token.tokenHash)
        assertEquals(ApiTokens.hash(created.plainToken), created.token.tokenHash)
        assertEquals(created.token, repository.findByTokenHash(ApiTokens.hash(created.plainToken)))
        assertTrue(created.plainToken.startsWith(created.token.tokenPrefix))
    }

    @Test
    fun `generated tokens are unique`() {
        val tokens = (1..50).map { ApiTokens.generate() }.toSet()
        assertEquals(50, tokens.size)
    }

    @Test
    fun `rejects blank or too long names`() {
        assertEquals(CreateApiTokenError.InvalidName, create.handle(CreateApiTokenCommand(User.Id(1), "   ", "password")).leftOrNull())
        assertEquals(CreateApiTokenError.InvalidName, create.handle(CreateApiTokenCommand(User.Id(1), "x".repeat(101), "password")).leftOrNull())
    }

    @Test
    fun `enforces the per-user token limit`() {
        repeat(CreateApiTokenHandler.MAX_TOKENS_PER_USER) { create.handle(CreateApiTokenCommand(User.Id(1), "t$it", "password")) }
        assertEquals(CreateApiTokenError.TokenLimitExceeded, create.handle(CreateApiTokenCommand(User.Id(1), "one more", "password")).leftOrNull())
        assertTrue(create.handle(CreateApiTokenCommand(User.Id(2), "other user", "password")).isRight())
    }

    @Test
    fun `revokes own token`() {
        val created = create.handle(CreateApiTokenCommand(User.Id(1), "Claude", "password")).getOrElse { error("unexpected") }
        assertTrue(revoke.handle(RevokeApiTokenCommand(User.Id(1), created.token.id!!)).isRight())
        assertNull(repository.findById(created.token.id))
    }

    @Test
    fun `cannot revoke someone else's token`() {
        val created = create.handle(CreateApiTokenCommand(User.Id(1), "Claude", "password")).getOrElse { error("unexpected") }
        assertEquals(RevokeApiTokenError.NotFound, revoke.handle(RevokeApiTokenCommand(User.Id(2), created.token.id!!)).leftOrNull())
        assertEquals(created.token, repository.findById(created.token.id))
    }

    // --- Fork (2026-12-07): creating a token needs the account password ---

    @Test
    fun `a wrong, empty or another account's password makes no token`() {
        assertEquals(CreateApiTokenError.WrongPassword, create.handle(CreateApiTokenCommand(User.Id(1), "Claude", "wrong")).leftOrNull())
        assertEquals(CreateApiTokenError.WrongPassword, create.handle(CreateApiTokenCommand(User.Id(1), "Claude", "")).leftOrNull())
        assertEquals(CreateApiTokenError.WrongPassword, create.handle(CreateApiTokenCommand(User.Id(99), "Claude", "password")).leftOrNull(),
            "an unknown account")
        assertTrue(repository.findByUserId(User.Id(1)).isEmpty())
    }
}
