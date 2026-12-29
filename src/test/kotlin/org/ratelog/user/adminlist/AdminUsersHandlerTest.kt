package org.ratelog.user.adminlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.ratelog.Role
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.ratelog.user.UserDAO
import org.ratelog.user.UserFollowDAO
import org.ratelog.user.UserRepositoryImpl

/** Admin > Users (2026-12-28): search by name or email, 20 a page, newest first, only for admins. */
class AdminUsersHandlerTest {
    private val users = InMemoryUserRepository()
    private val handler = AdminUsersHandler(users)
    private val admin = users.save(UserFactory.aUser(username = "boss", email = "boss@site.test", role = Role.ADMIN, createdAtEpochMs = 1))

    private fun seed(count: Int) = (1..count).map {
        users.save(UserFactory.aUser(username = "member$it", email = "m$it@example.com", createdAtEpochMs = 1000L + it))
    }

    private fun page(text: String? = null, page: Int? = null, actor: User = admin) =
        handler.handle(AdminUsersQuery(actor, text, page)).fold({ error("refused: $it") }, { it })

    @Test
    fun `no search shows everyone, 20 a page, newest first`() {
        seed(45)

        val first = page()
        assertEquals(46, first.total)
        assertEquals(3, first.pageCount)
        assertEquals(20, first.users.size)
        assertEquals("member45", first.users.first().username.value)
        assertEquals(1L to 20L, first.from to first.to)

        val last = page(page = 3)
        assertEquals(6, last.users.size)
        assertEquals("boss", last.users.last().username.value, "the oldest account comes last")
        assertEquals(41L to 46L, last.from to last.to)
    }

    @Test
    fun `the search matches part of the name or the email, any capitals`() {
        seed(3)
        users.save(UserFactory.aUser(username = "Marisol", email = "ms@other.test"))
        users.save(UserFactory.aUser(username = "teo", email = "TEO.MARIS@mail.test"))

        val result = page("  mARis ")
        assertEquals("mARis", result.text, "the typed text is trimmed")
        assertEquals(setOf("Marisol", "teo"), result.users.map { it.username.value }.toSet())
        assertEquals(2, result.total)
        assertEquals(listOf("boss"), page("SITE.TEST").users.map { it.username.value })
    }

    @Test
    fun `a page out of range is clamped and nothing matching is an empty first page`() {
        seed(25)
        assertEquals(2, page(page = 99).page)
        assertEquals(1, page(page = -3).page)

        val none = page("nobody-like-this")
        assertEquals(0, none.total)
        assertEquals(1, none.page)
        assertEquals(1, none.pageCount)
        assertTrue(none.users.isEmpty())
        assertEquals(0L to 0L, none.from to none.to)
    }

    @Test
    fun `a very long paste is cut to 100 characters`() {
        assertEquals(100, page("x".repeat(500)).text.length)
    }

    @Test
    fun `managers and users are refused`() {
        listOf(Role.USER, Role.MANAGER).forEach { role ->
            val result = handler.handle(AdminUsersQuery(UserFactory.aUser(role = role), null, null))
            assertEquals(AdminUsersError.Forbidden, result.leftOrNull())
        }
    }

    @Test
    fun `a superadmin sees the list too`() {
        val root = users.save(UserFactory.aUser(role = Role.SUPERADMIN))
        assertEquals(2, page(actor = root).total)
    }

    @Test
    fun `the database query gets the escaped pattern and the page window`() {
        val dao = mock<UserDAO>()
        whenever(dao.findPageMatching(any(), any(), any())).thenReturn(emptyList())
        val repo = UserRepositoryImpl(dao, mock<UserFollowDAO>())

        repo.findPageMatching("50%_off!", 20, 40)
        repo.countMatching("")

        // `!` is the ESCAPE character: a typed `%`, `_` or `!` matches only itself.
        verify(dao).findPageMatching(eq("%50!%!_off!!%"), eq(20), eq(40L))
        verify(dao).countMatching(eq("%%"))
    }
}
