package org.ratelog.feed

import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.Review
import org.ratelog.Score
import org.ratelog.SeasonNumber
import org.ratelog.Title
import org.ratelog.TmdbId
import org.ratelog.Username
import org.ratelog.user.User
import org.springframework.stereotype.Repository

data class FeedItem(
    val tmdbId: TmdbId,
    val title: Title,
    val score: Score?,
    val review: Review?,
    val username: Username,
    /** Fork: the poster (the Community feed links to their profile). */
    val userId: User.Id,
    val createdAtEpochMs: Long,
    val mediaType: MediaType,
    val seasonNumber: SeasonNumber?,
    /** Fork (2026-12-19): a private rating; only its owner (the viewer) ever gets one. */
    val isPrivate: Boolean = false,
)

@Repository
interface FeedRepository {
    /**
     * The ratings of [userIds], newest first. Fork (2026-12-19): private ratings are left out unless [viewerId] owns
     * them, so pass the account looking at the page, never the profile's owner.
     */
    fun findAll(userIds: List<User.Id>, viewerId: User.Id, lang: Lang, limit: Int): List<FeedItem>

    /** How many rows [findAll] can return for [viewerId] (private ones only for their owner). */
    fun count(userIds: List<User.Id>, viewerId: User.Id): Long
}
