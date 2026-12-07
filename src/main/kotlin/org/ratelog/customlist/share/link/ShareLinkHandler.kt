package org.ratelog.customlist.share.link

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListRepository
import org.ratelog.user.User
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

sealed interface ShareLinkError {
    /**
     * No such list, or someone else's (reported the same way, so list ids can't be probed): only the owner can see,
     * make, replace or turn off a list's link.
     */
    data object ListNotFound : ShareLinkError
}

/** The list's link after an action; [token] is null when link sharing is off. */
data class ShareLinkState(
    val listId: CustomList.Id,
    val listName: String,
    val token: String?,
)

/**
 * A list owner's secret share link (fork, private share links 2026-12-07; user: "I want to be able to share a link of my
 * private list to someone (who doesn't have an account)", with "turn off and new link"). Owner only, for any of their
 * lists (private or public). [enable] is what the Share button does: it keeps an existing link, so tapping Share twice
 * sends the same one; [renew] ("New link") and [turnOff] kill the old token at once.
 */
@Service
class ShareLinkHandler(
    private val customLists: CustomListRepository,
    private val links: ListShareLinkRepository,
    private val tokens: ShareLinkTokens = ShareLinkTokens.RANDOM,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun current(listId: CustomList.Id, userId: User.Id): Either<ShareLinkError, ShareLinkState> = either {
        val list = owned(listId, userId)
        ShareLinkState(listId, list.name.value, links.findByListId(listId)?.token)
    }

    /** The token of a list already loaded, for its owner only (the API's `shareLink`); null for anyone else or when off. */
    fun tokenFor(list: CustomList, userId: User.Id): String? =
        if (list.id != null && list.userId == userId) links.findByListId(list.id)?.token else null

    @Transactional
    fun enable(listId: CustomList.Id, userId: User.Id): Either<ShareLinkError, ShareLinkState> = either {
        val list = owned(listId, userId)
        val link = links.findByListId(listId) ?: links.createIfAbsent(listId, tokens.next(), clock.millis())
        ShareLinkState(listId, list.name.value, link.token)
    }

    @Transactional
    fun renew(listId: CustomList.Id, userId: User.Id): Either<ShareLinkError, ShareLinkState> = either {
        val list = owned(listId, userId)
        val link = links.replace(listId, tokens.next(), clock.millis())
        ShareLinkState(listId, list.name.value, link.token)
    }

    @Transactional
    fun turnOff(listId: CustomList.Id, userId: User.Id): Either<ShareLinkError, ShareLinkState> = either {
        val list = owned(listId, userId)
        links.delete(listId)
        ShareLinkState(listId, list.name.value, null)
    }

    private fun Raise<ShareLinkError>.owned(listId: CustomList.Id, userId: User.Id): CustomList {
        val list = customLists.findById(listId) ?: raise(ShareLinkError.ListNotFound)
        ensure(list.userId == userId) { ShareLinkError.ListNotFound }
        return list
    }
}
