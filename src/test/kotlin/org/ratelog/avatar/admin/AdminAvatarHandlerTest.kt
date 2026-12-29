package org.ratelog.avatar.admin

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.avatar.AvatarImageError
import org.ratelog.avatar.AvatarTestImages
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.upload.UploadAvatar
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.test.InMemoryAvatarRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * Admin > Users' picture menu (2026-12-28): the same reach as editing the account. A superadmin changes anyone's picture,
 * an admin their own and users' / managers' (not another admin's or a superadmin's), a manager or user nobody's.
 */
class AdminAvatarHandlerTest {
    private val users = InMemoryUserRepository()
    private val avatars = InMemoryAvatarRepository()
    private val uploads = UploadAvatarHandler(avatars)
    private val handler = AdminAvatarHandler(users, uploads, RemoveAvatarHandler(avatars))

    private val root = users.save(UserFactory.aUser(role = Role.SUPERADMIN))
    private val otherRoot = users.save(UserFactory.aUser(role = Role.SUPERADMIN))
    private val admin = users.save(UserFactory.aUser(role = Role.ADMIN))
    private val otherAdmin = users.save(UserFactory.aUser(role = Role.ADMIN))
    private val manager = users.save(UserFactory.aUser(role = Role.MANAGER))
    private val user = users.save(UserFactory.aUser(role = Role.USER))

    private val photo = AvatarTestImages.jpeg(AvatarTestImages.twoTone(1200, 900))

    private fun set(actor: User, target: User) = handler.upload(AdminSetAvatar(actor, target.id!!, photo))
    private fun clear(actor: User, target: User) = handler.remove(AdminRemoveAvatar(actor, target.id!!))

    @Test
    fun `an admin changes and removes a user's or a manager's picture`() {
        for (target in listOf(user, manager)) {
            val saved = set(admin, target).fold({ error("refused: $it") }, { it })
            val stored = avatars.find(target.id!!)
            assertNotNull(stored)
            assertEquals("/avatar/${target.id!!.value}?v=${stored!!.version}", saved.url)
            val image = ImageIO.read(ByteArrayInputStream(stored.bytes))
            assertEquals(256 to 256, image.width to image.height, "the same 256 px square as your own")

            assertEquals(true, clear(admin, target).getOrNull())
            assertNull(avatars.find(target.id!!))
        }
        assertNull(avatars.find(admin.id!!), "nobody else's picture changed")
    }

    @Test
    fun `an admin cannot touch another admin's or a superadmin's picture`() {
        uploads.handle(UploadAvatar(otherAdmin.id!!, photo))
        val before = avatars.find(otherAdmin.id!!)!!.version

        for (target in listOf(otherAdmin, root)) {
            assertEquals(AdminAvatarError.Forbidden, set(admin, target).leftOrNull())
            assertEquals(AdminAvatarError.Forbidden, clear(admin, target).leftOrNull())
        }
        assertEquals(before, avatars.find(otherAdmin.id!!)!!.version)
        assertNull(avatars.find(root.id!!))
    }

    @Test
    fun `an admin may change their own picture here`() {
        assertTrue(set(admin, admin).isRight())
    }

    @Test
    fun `a superadmin changes anyone's picture, another superadmin's included`() {
        for (target in listOf(otherRoot, otherAdmin, manager, user, root)) {
            assertTrue(set(root, target).isRight(), "superadmin -> ${target.role}")
            assertTrue(clear(root, target).isRight())
        }
    }

    @Test
    fun `managers and users change nobody's picture`() {
        for (actor in listOf(manager, user)) {
            for (target in listOf(user, manager, admin)) {
                assertEquals(AdminAvatarError.Forbidden, set(actor, target).leftOrNull())
                assertEquals(AdminAvatarError.Forbidden, clear(actor, target).leftOrNull())
            }
        }
        assertNull(avatars.find(user.id!!))
    }

    @Test
    fun `a missing account or a bad file is refused and nothing is stored`() {
        assertEquals(AdminAvatarError.UserNotFound, handler.upload(AdminSetAvatar(admin, User.Id(9999), photo)).leftOrNull())
        assertEquals(AdminAvatarError.Image(AvatarImageError.UnsupportedType),
            handler.upload(AdminSetAvatar(admin, user.id!!, "<svg/>".toByteArray())).leftOrNull())
        assertNull(avatars.find(user.id!!))
    }

    @Test
    fun `the template rule matches the handler`() {
        val actors = listOf(root, admin, manager, user)
        val targets = listOf(root, otherRoot, admin, otherAdmin, manager, user)
        for (actor in actors) for (target in targets) {
            assertEquals(set(actor, target).isRight(), AdminAvatarHandler.canChange(actor.role, actor.id!!.value, target),
                "${actor.role} -> ${target.role}${if (actor == target) " (self)" else ""}")
        }
    }
}
