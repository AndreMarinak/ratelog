package org.ratelog.test

import org.ratelog.Lang
import org.ratelog.feed.FeedItem
import org.ratelog.feed.FeedRepository
import org.ratelog.user.User

/**
 * The Community feed / profile rows, mirroring FeedDAO's rules (fork, 2026-12-19, private ratings): the rows of
 * `userIds`, newest first, and a private row only when `viewerId` owns it. Add rows with [add] (owner + row).
 */
class InMemoryFeedRepository : FeedRepository {
    private val rows = mutableListOf<Pair<User.Id, FeedItem>>()

    fun add(owner: User.Id, item: FeedItem) {
        rows += owner to item
    }

    private fun visible(userIds: List<User.Id>, viewerId: User.Id) =
        rows.filter { (owner, item) -> owner in userIds && (!item.isPrivate || owner == viewerId) }

    override fun findAll(userIds: List<User.Id>, viewerId: User.Id, lang: Lang, limit: Int): List<FeedItem> =
        visible(userIds, viewerId).map { it.second }.sortedByDescending { it.createdAtEpochMs }.take(limit)

    override fun count(userIds: List<User.Id>, viewerId: User.Id): Long = visible(userIds, viewerId).size.toLong()
}
