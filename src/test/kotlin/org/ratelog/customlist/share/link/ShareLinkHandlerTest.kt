package org.ratelog.customlist.share.link

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.customlist.CustomList
import org.ratelog.ListName
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryListShareLinkRepository
import org.ratelog.user.User

/** Private share links (user, 2026-12-07): owner only; Share keeps the link, "New link" and "Turn off" kill it. */
class ShareLinkHandlerTest {
    private val lists = InMemoryCustomListRepository()
    private val links = InMemoryListShareLinkRepository()
    private var counter = 0
    private val handler = ShareLinkHandler(lists, links, tokens = { "token" + (++counter).toString().padStart(17, '0') })
    private val owner = User.Id(1)
    private val other = User.Id(2)
    private val list = lists.save(CustomList(null, owner, ListName("Comfort movies"), isPublic = false, createdAtEpochMs = 0))
    private val listId = list.id!!

    @Test
    fun `Share turns link sharing on once and keeps the same link`() {
        assertNull(handler.current(listId, owner).getOrNull()!!.token, "off by default")

        val first = handler.enable(listId, owner).getOrNull()!!
        val again = handler.enable(listId, owner).getOrNull()!!

        assertEquals("Comfort movies", first.listName)
        assertEquals(first.token, again.token, "a second tap shares the same link")
        assertEquals(first.token, links.findByListId(listId)!!.token)
        assertEquals(first.token, handler.tokenFor(list, owner))
    }

    @Test
    fun `New link replaces the token, Turn off removes it`() {
        val first = handler.enable(listId, owner).getOrNull()!!.token!!

        val renewed = handler.renew(listId, owner).getOrNull()!!.token!!
        assertNotEquals(first, renewed)
        assertNull(links.findByTokenHash(ShareLinkToken.hash(first)), "the old link is dead")
        assertEquals(listId, links.findByTokenHash(ShareLinkToken.hash(renewed))!!.listId)

        assertNull(handler.turnOff(listId, owner).getOrNull()!!.token)
        assertNull(links.findByTokenHash(ShareLinkToken.hash(renewed)))
        assertNull(handler.current(listId, owner).getOrNull()!!.token)
        assertTrue(handler.turnOff(listId, owner).isRight(), "turning off twice is fine")
    }

    @Test
    fun `only the owner can see, make, renew or turn off the link - anyone else is told the list doesn't exist`() {
        val token = handler.enable(listId, owner).getOrNull()!!.token

        assertEquals(ShareLinkError.ListNotFound, handler.current(listId, other).leftOrNull())
        assertEquals(ShareLinkError.ListNotFound, handler.enable(listId, other).leftOrNull())
        assertEquals(ShareLinkError.ListNotFound, handler.renew(listId, other).leftOrNull())
        assertEquals(ShareLinkError.ListNotFound, handler.turnOff(listId, other).leftOrNull())
        assertEquals(ShareLinkError.ListNotFound, handler.enable(CustomList.Id(999), owner).leftOrNull())
        assertNull(handler.tokenFor(list, other))
        assertEquals(token, links.findByListId(listId)!!.token, "untouched")
    }

    @Test
    fun `tokens are 128 random bits, URL-safe, and looked up by hash`() {
        val tokens = (1..200).map { ShareLinkToken.generate() }

        assertEquals(200, tokens.toSet().size)
        assertTrue(tokens.all { ShareLinkToken.isWellFormed(it) && it.length == 22 }, tokens.first())
        assertEquals(64, ShareLinkToken.hash(tokens[0]).length)
        assertNotEquals(ShareLinkToken.hash(tokens[0]), ShareLinkToken.hash(tokens[1]))
        listOf(null, "", "short", "a".repeat(23), "has spaces in it 12345", "slash/es/aren't/ok/xx", "a".repeat(21) + "=").forEach {
            assertFalse(ShareLinkToken.isWellFormed(it), "$it")
        }
        assertTrue(ShareLinkToken.sameToken(tokens[0], tokens[0]))
        assertFalse(ShareLinkToken.sameToken(tokens[0], tokens[1]))
    }
}
