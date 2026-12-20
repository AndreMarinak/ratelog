package org.ratelog.tile

import org.ratelog.MediaType
import org.ratelog.user.User
import org.springframework.stereotype.Repository

/** A title as poster tiles know it: its type and TMDB id (the local ids differ per type). */
data class TileKey(val type: MediaType, val tmdbId: Int)

/** Account-wide marks for poster tiles that the per-page tile queries don't carry. */
interface TileMarksRepository {
    /** Every title in at least one of the user's own lists or saved official lists, with the number of those lists (fork, poster ladder). */
    fun findListCounts(userId: User.Id): Map<TileKey, Int>

    /** TMDB ids of the movies the user rated in detail (all five categories). */
    fun findDetailedMovieRatings(userId: User.Id): Set<Int>

    /** Fork: TMDB ids of the shows with at least one rated season. */
    fun findSeasonRatedShows(userId: User.Id): Set<Int> = emptySet()

    /** Fork (2026-12-19): the titles whose rating by the user is private (the ★'s lock and the picker's Private box). */
    fun findPrivateRatings(userId: User.Id): Set<TileKey> = emptySet()
}

@Repository
class TileMarksRepositoryImpl(
    private val dao: TileMarksDAO,
) : TileMarksRepository {
    override fun findListCounts(userId: User.Id): Map<TileKey, Int> =
        dao.findListCounts(userId.value).mapNotNull { row ->
            MediaType.entries.find { it.name == row.mediaType }?.let { TileKey(it, row.tmdbId) to row.lists.toInt() }
        }.toMap()

    override fun findDetailedMovieRatings(userId: User.Id): Set<Int> =
        dao.findDetailedMovieRatings(userId.value).map { it.tmdbId }.toSet()

    override fun findSeasonRatedShows(userId: User.Id): Set<Int> =
        dao.findSeasonRatedShows(userId.value).map { it.tmdbId }.toSet()

    override fun findPrivateRatings(userId: User.Id): Set<TileKey> =
        dao.findPrivateRatings(userId.value).mapNotNull { row ->
            MediaType.entries.find { it.name == row.mediaType }?.let { TileKey(it, row.tmdbId) }
        }.toSet()
}
