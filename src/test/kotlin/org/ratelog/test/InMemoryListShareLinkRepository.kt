package org.ratelog.test

import org.ratelog.customlist.CustomList
import org.ratelog.customlist.share.link.ListShareLink
import org.ratelog.customlist.share.link.ListShareLinkRepository
import org.ratelog.customlist.share.link.ShareLinkTarget
import org.ratelog.customlist.share.link.ShareLinkToken
import org.ratelog.user.User
import java.util.concurrent.ConcurrentHashMap

/**
 * Secret share links (fork, private share links 2026-12-07) in memory. [ownerOf] answers what the real query joins in
 * (the list's owner and username); null means the list is gone.
 */
class InMemoryListShareLinkRepository(
    private val ownerOf: (CustomList.Id) -> Pair<User.Id, String>? = { User.Id(1) to "andre" },
) : ListShareLinkRepository {
    private val tokens = ConcurrentHashMap<Long, String>()

    override fun findByListId(listId: CustomList.Id): ListShareLink? = tokens[listId.value]?.let { ListShareLink(listId, it) }

    override fun findByTokenHash(tokenHash: String): ShareLinkTarget? {
        val (listId, token) = tokens.entries.firstOrNull { ShareLinkToken.hash(it.value) == tokenHash } ?: return null
        val (ownerId, ownerName) = ownerOf(CustomList.Id(listId)) ?: return null
        return ShareLinkTarget(CustomList.Id(listId), token, ownerId, ownerName)
    }

    override fun createIfAbsent(listId: CustomList.Id, token: String, atEpochMs: Long): ListShareLink =
        ListShareLink(listId, tokens.putIfAbsent(listId.value, token) ?: token)

    override fun replace(listId: CustomList.Id, token: String, atEpochMs: Long): ListShareLink {
        tokens[listId.value] = token
        return ListShareLink(listId, token)
    }

    override fun delete(listId: CustomList.Id): Boolean = tokens.remove(listId.value) != null
}
