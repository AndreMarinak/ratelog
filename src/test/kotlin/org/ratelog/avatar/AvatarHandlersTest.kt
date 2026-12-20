package org.ratelog.avatar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.avatar.AvatarTestImages.jpeg
import org.ratelog.avatar.AvatarTestImages.png
import org.ratelog.avatar.AvatarTestImages.twoTone
import org.ratelog.avatar.remove.RemoveAvatar
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.upload.UploadAvatar
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.avatar.web.AvatarLookup
import org.ratelog.test.InMemoryAvatarRepository
import org.ratelog.user.User

/** Upload, replace and remove your own picture, and how pages find everyone's picture URL. */
class AvatarHandlersTest {
    private val repo = InMemoryAvatarRepository()
    private val upload = UploadAvatarHandler(repo)
    private val remove = RemoveAvatarHandler(repo)
    private val me = User.Id(7)
    private val other = User.Id(8)

    @Test
    fun `an upload stores the processed picture under your id and gives its versioned URL`() {
        val saved = upload.handle(UploadAvatar(me, jpeg(twoTone(2000, 1500)))).fold({ error("refused: $it") }, { it })

        val stored = repo.find(me)!!
        assertEquals("/avatar/7?v=${stored.version}", saved.url)
        assertEquals(stored.bytes.size, saved.storedBytes)
        assertEquals(AvatarImages.Format.JPEG, AvatarImages.sniff(stored.bytes))
        assertNull(repo.find(other), "nobody else's picture changed")
    }

    @Test
    fun `a new picture replaces the old one and gets a new URL`() {
        val first = upload.handle(UploadAvatar(me, jpeg(twoTone(800, 600)))).fold({ error("$it") }, { it })
        val second = upload.handle(UploadAvatar(me, png(twoTone(500, 500, noise = false)))).fold({ error("$it") }, { it })

        assertNotEquals(first.url, second.url)
        assertEquals(second.version, repo.find(me)!!.version)
    }

    @Test
    fun `a refused upload keeps the picture you had`() {
        upload.handle(UploadAvatar(me, jpeg(twoTone(800, 600))))
        val before = repo.find(me)!!.version

        val result = upload.handle(UploadAvatar(me, "<svg/>".toByteArray()))

        assertTrue(result.isLeft())
        assertEquals(before, repo.find(me)!!.version)
    }

    @Test
    fun `remove deletes only your picture and says whether there was one`() {
        upload.handle(UploadAvatar(me, jpeg(twoTone(300, 300))))
        upload.handle(UploadAvatar(other, jpeg(twoTone(300, 300))))

        assertTrue(remove.handle(RemoveAvatar(me)))
        assertFalse(remove.handle(RemoveAvatar(me)))
        assertNull(repo.find(me))
        assertTrue(repo.find(other) != null)
    }

    @Test
    fun `the page lookup finds pictures by id or username, loads once, and never when unused`() {
        upload.handle(UploadAvatar(me, jpeg(twoTone(300, 300))))
        val version = repo.find(me)!!.version

        val unused = AvatarLookup(repo::versions)
        assertEquals(0, repo.versionsCalls, "a page without avatars runs no query")

        val lookup = AvatarLookup(repo::versions)
        assertEquals("/avatar/7?v=$version", lookup.url(7, null))
        assertEquals("/avatar/7?v=$version", lookup.url(null, "user7"))
        assertEquals(7L, lookup.idOf(null, "user7"))
        assertNull(lookup.url(8, "user8"), "no picture: the template shows the initial")
        assertNull(lookup.idOf(null, "nobody"))
        assertNull(lookup.url(null, null))
        assertEquals(1, repo.versionsCalls, "one query for the whole page")
        assertNull(unused.mine(), "signed out: no picture of mine")
    }
}
