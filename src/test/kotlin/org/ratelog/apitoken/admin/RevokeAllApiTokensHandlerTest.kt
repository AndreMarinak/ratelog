package org.ratelog.apitoken.admin

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.apitoken.ApiToken
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User

class RevokeAllApiTokensHandlerTest {
    private val users = InMemoryUserRepository()
    private val tokens = InMemoryApiTokenRepository()
    private val handler = RevokeAllApiTokensHandler(users, tokens)

    private fun account(role: Role) = users.save(UserFactory.aUser(role = role))
    private fun tokenOf(user: User, n: Int = 1) = repeat(n) {
        tokens.save(ApiToken(null, user.id!!, "t$it", "h-${user.id!!.value}-$it", "rl_abc", 0L, null))
    }
    private fun revoke(actor: User, target: User) = handler.handle(RevokeAllApiTokensCommand(actor, target.id!!))

    @Test
    fun `an admin revokes every token of a user or manager, and nobody else's`() {
        val admin = account(Role.ADMIN)
        val user = account(Role.USER)
        val manager = account(Role.MANAGER)
        tokenOf(user, 3); tokenOf(manager, 1); tokenOf(admin, 1)

        assertEquals(3, revoke(admin, user).getOrNull())
        assertEquals(1, revoke(admin, manager).getOrNull())
        assertEquals(0, tokens.findByUserId(user.id!!).size)
        assertEquals(1, tokens.findByUserId(admin.id!!).size)
        assertEquals(0, revoke(admin, user).getOrNull(), "nothing left is fine")
    }

    @Test
    fun `an admin can't reach another admin or a superadmin, a superadmin reaches everyone`() {
        val admin = account(Role.ADMIN)
        val otherAdmin = account(Role.ADMIN)
        val superadmin = account(Role.SUPERADMIN)
        tokenOf(otherAdmin); tokenOf(superadmin)

        assertEquals(RevokeAllApiTokensError.Forbidden, revoke(admin, otherAdmin).leftOrNull())
        assertEquals(RevokeAllApiTokensError.Forbidden, revoke(admin, superadmin).leftOrNull())
        assertEquals(1, revoke(superadmin, otherAdmin).getOrNull())
        assertEquals(1, revoke(admin, admin.also { tokenOf(it) }).getOrNull(), "an admin may revoke its own")
    }

    @Test
    fun `users and managers can't, and a missing account is reported`() {
        val user = account(Role.USER)
        val manager = account(Role.MANAGER)
        val target = account(Role.USER).also { tokenOf(it) }

        assertEquals(RevokeAllApiTokensError.Forbidden, revoke(user, target).leftOrNull())
        assertEquals(RevokeAllApiTokensError.Forbidden, revoke(manager, target).leftOrNull())
        assertEquals(1, tokens.findByUserId(target.id!!).size)
        assertEquals(RevokeAllApiTokensError.UserNotFound,
            handler.handle(RevokeAllApiTokensCommand(account(Role.SUPERADMIN), User.Id(999_999))).leftOrNull())
    }
}
