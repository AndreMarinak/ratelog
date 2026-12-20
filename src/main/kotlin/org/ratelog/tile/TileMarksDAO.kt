package org.ratelog.tile

import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Repository as SpringRepository

data class TileKeyRow(
    @Column("media_type") val mediaType: String,
    @Column("tmdb_id") val tmdbId: Int,
)

/** Fork (poster ladder, 2026-12-07): a title in the viewer's lists, and in how many of them. */
data class TileListCountRow(
    @Column("media_type") val mediaType: String,
    @Column("tmdb_id") val tmdbId: Int,
    @Column("lists") val lists: Long,
)

class TileMarksMarker

/*
 * Whole-account lookups for poster tiles, each run at most once per page (TileMarks): which titles are in the viewer's
 * own lists and in how many (the list button's tick and the ☰ mark's "In 2 of your lists"), and which movies the viewer
 * rated in detail (all five categories, so `directing` is set: the DB CHECK constraints keep the five together).
 * Indexes: custom_lists(user_id), custom_list_items(list_id) and its UNIQUE(list_id, media_id, media_type).
 */
@SpringRepository
interface TileMarksDAO : Repository<TileMarksMarker, Long> {

    @Query(
        """
        SELECT i.media_type AS media_type, COALESCE(m.tmdb_id, t.tmdb_id) AS tmdb_id, COUNT(DISTINCT i.list_id) AS lists
        FROM custom_list_items i
        LEFT JOIN movies m ON i.media_type = 'movie' AND m.id = i.media_id
        LEFT JOIN tv t ON i.media_type = 'tvshow' AND t.id = i.media_id
        WHERE i.list_id IN (
            SELECT l.id FROM custom_lists l WHERE l.user_id = :userId
            UNION
            SELECT s.list_id FROM saved_lists s
            JOIN custom_lists sl ON sl.id = s.list_id AND sl.is_public
            JOIN official_lists o ON o.list_id = s.list_id
            WHERE s.user_id = :userId
        ) AND COALESCE(m.tmdb_id, t.tmdb_id) IS NOT NULL
        GROUP BY i.media_type, COALESCE(m.tmdb_id, t.tmdb_id)
        """
    )
    fun findListCounts(userId: Long): List<TileListCountRow>

    @Query(
        """
        SELECT DISTINCT 'movie' AS media_type, m.tmdb_id AS tmdb_id
        FROM movie_ratings r
        JOIN movies m ON m.id = r.movie_id
        WHERE r.user_id = :userId AND r.directing IS NOT NULL
        """
    )
    fun findDetailedMovieRatings(userId: Long): List<TileKeyRow>

    /** Fork: shows with at least one rated season (their score is the season average, not a whole-show score). */
    @Query(
        """
        SELECT DISTINCT 'tvshow' AS media_type, t.tmdb_id AS tmdb_id
        FROM season_ratings sr
        JOIN tv t ON t.id = sr.tv_show_id
        WHERE sr.user_id = :userId
        """
    )
    fun findSeasonRatedShows(userId: Long): List<TileKeyRow>

    /** Fork (2026-12-19): the viewer's private ratings (movies, and shows: one flag per show). */
    @Query(
        """
        SELECT 'movie' AS media_type, m.tmdb_id AS tmdb_id
        FROM movie_ratings r
        JOIN movies m ON m.id = r.movie_id
        WHERE r.user_id = :userId AND r.is_private
        UNION
        SELECT 'tvshow' AS media_type, t.tmdb_id AS tmdb_id
        FROM tv_ratings r
        JOIN tv t ON t.id = r.tv_show_id
        WHERE r.user_id = :userId AND r.is_private
        """
    )
    fun findPrivateRatings(userId: Long): List<TileKeyRow>
}
