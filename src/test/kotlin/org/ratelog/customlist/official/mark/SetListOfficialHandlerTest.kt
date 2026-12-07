package org.ratelog.customlist.official.mark

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Role
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.official.OfficialListsFixture
import org.ratelog.test.UserFactory

class SetListOfficialHandlerTest {

    private val f = OfficialListsFixture()

    private fun set(list: CustomList, by: org.ratelog.user.User, official: Boolean) =
        f.setOfficial.handle(SetListOfficial(list.id!!, by.id!!, official))

    @Test
    fun `marking a private list official keeps it private, so it is hidden`() {
        val list = f.list(f.admin, "AFI 100", isPublic = false)

        val change = set(list, f.admin, official = true).getOrNull()!!

        assertTrue(change.official)
        assertTrue(change.changed)
        assertFalse(change.isPublic, "reported so the flash can say it stays hidden")
        assertTrue(f.official.isOfficial(list.id!!))
        assertFalse(f.reload(list)!!.isPublic, "official no longer implies public")
        assertTrue(f.getOfficial.handle(f.andre.id!!).isEmpty(), "a hidden official list is in no Official section")
    }

    @Test
    fun `marking a public list keeps it public and shows it to everyone`() {
        val list = f.list(f.admin, "Sight and Sound", isPublic = true)

        val change = set(list, f.admin, official = true).getOrNull()!!

        assertTrue(change.isPublic)
        assertTrue(f.reload(list)!!.isPublic)
        assertEquals(listOf("Sight and Sound"), f.getOfficial.handle(f.andre.id!!).map { it.list.name })
    }

    @Test
    fun `marking twice is a no-op the second time`() {
        val list = f.list(f.admin, "IMDb Top 100")
        set(list, f.admin, official = true)

        val again = set(list, f.admin, official = true).getOrNull()!!

        assertFalse(again.changed)
        assertTrue(f.official.isOfficial(list.id!!))
    }

    @Test
    fun `admins can mark someone else's public list, not a private one`() {
        // Fork (2026-12-06): only a list the admin can read (public, or its own) can be marked.
        val plainAdmin = f.users.save(UserFactory.aUser(username = "mod", role = Role.ADMIN))
        val andresPublic = f.list(f.andre, "Andre's picks", isPublic = true)
        val andresPrivate = f.list(f.andre, "Andre's drafts", isPublic = false)

        assertTrue(set(andresPublic, plainAdmin, official = true).isRight())
        assertTrue(f.official.isOfficial(andresPublic.id!!))
        assertEquals(f.andre.id, f.reload(andresPublic)!!.userId, "the owner doesn't change")

        assertEquals(SetListOfficialError.ListNotFound, set(andresPrivate, plainAdmin, official = true).leftOrNull())
        assertFalse(f.official.isOfficial(andresPrivate.id!!), "nothing changes")
        f.official.mark(andresPrivate.id!!, 1L)
        assertTrue(set(andresPrivate, plainAdmin, official = false).isRight(), "un-marking still reaches a hidden official list")
    }

    @Test
    fun `a regular user can't mark lists, not even their own, and nothing changes`() {
        val own = f.list(f.andre, "Mine", isPublic = false)
        val admins = f.list(f.admin, "Admin's", isPublic = false)

        assertEquals(SetListOfficialError.NotAdmin, set(own, f.andre, official = true).leftOrNull())
        assertEquals(SetListOfficialError.NotAdmin, set(admins, f.andre, official = true).leftOrNull())

        assertFalse(f.official.isOfficial(own.id!!))
        assertFalse(f.reload(own)!!.isPublic, "a refused request leaves the list private")
        assertFalse(f.official.isOfficial(admins.id!!))
    }

    @Test
    fun `a regular user can't un-mark an official list either`() {
        val list = f.list(f.admin, "MCU in order")
        f.markOfficial(list)

        assertEquals(SetListOfficialError.NotAdmin, set(list, f.andre, official = false).leftOrNull())
        assertTrue(f.official.isOfficial(list.id!!))
    }

    @Test
    fun `the role comes from the database, not from the caller's session`() {
        // A session created while this account was an admin; it has since been demoted to USER.
        val demoted = f.users.save(UserFactory.aUser(username = "former-admin", role = Role.USER))
        val staleSession = demoted.copy(role = Role.ADMIN)
        val list = f.list(f.admin, "Disney")

        assertEquals(SetListOfficialError.NotAdmin, set(list, staleSession, official = true).leftOrNull())
        assertEquals(SetListOfficialError.NotAdmin, set(list, UserFactory.aUser(id = 999, role = Role.SUPERADMIN), official = true).leftOrNull(),
            "an id with no account is not an admin")
    }

    @Test
    fun `un-marking never changes the visibility either`() {
        val shown = f.list(f.admin, "Pixar", isPublic = true)
        val hidden = f.list(f.admin, "Drafts", isPublic = false)
        f.markOfficial(shown)
        f.markOfficial(hidden)

        val change = set(shown, f.admin, official = false).getOrNull()!!

        assertFalse(change.official)
        assertTrue(change.changed)
        assertTrue(change.isPublic)
        assertFalse(f.official.isOfficial(shown.id!!))
        assertTrue(f.reload(shown)!!.isPublic, "still public")
        assertFalse(set(shown, f.admin, official = false).getOrNull()!!.changed, "un-marking twice is a no-op")

        assertFalse(set(hidden, f.admin, official = false).getOrNull()!!.isPublic)
        assertFalse(f.reload(hidden)!!.isPublic, "still private")
    }

    @Test
    fun `a missing list is reported as such`() {
        assertEquals(
            SetListOfficialError.ListNotFound,
            f.setOfficial.handle(SetListOfficial(CustomList.Id(404), f.admin.id!!, official = true)).leftOrNull(),
        )
    }
}
