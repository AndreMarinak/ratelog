package org.ratelog.movie.rating

import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import org.springframework.data.repository.CrudRepository
import org.springframework.stereotype.Repository

/** Category columns are null for a quick rating (score only). */
@Table("movie_ratings")
data class RatingEntity(
    @Id val id: Long? = null,
    @Column("movie_id") val movieId: Long,
    @Column("user_id") val userId: Long,
    val directing: Double?,
    val cinematography: Double?,
    val acting: Double?,
    val soundtrack: Double?,
    val screenplay: Double?,
    @Column("created_at_epoch_ms") val createdAtEpochMs: Long,
    val score: Double?,
    @Column("review_title") val reviewTitle: String?,
    @Column("review_text") val reviewText: String?,
    // Fork (V1156): private ratings.
    @Column("is_private") val isPrivate: Boolean = false,
)

data class RatedMovieRow(
    val id: Long?,
    val movieId: Long,
    val userId: Long,
    val directing: Double?,
    val cinematography: Double?,
    val acting: Double?,
    val soundtrack: Double?,
    val screenplay: Double?,
    val createdAtEpochMs: Long,
    val score: Double?,
    val reviewTitle: String?,
    val reviewText: String?,
    val isPrivate: Boolean = false,
    val rank: Long,
)

@Repository
interface RatingDAO : CrudRepository<RatingEntity, Long> {
    fun findFirstByMovieIdAndUserId(movieId: Long, userId: Long): RatingEntity?

    @Query("SELECT * FROM movie_ratings WHERE user_id = :userId AND movie_id IN (:movieIds)")
    fun findByUserIdAndMovieIds(userId: Long, movieIds: Collection<Long>): List<RatingEntity>

    /**
     * Fork (2026-12-06): a new rating, or (when another request saved this title first: a double tap, two tabs, an API
     * retry) an update of that one, on the unique `(user_id, movie_id)` key from V1151. The first rating date stays.
     * Fork (2026-12-19): `isPrivate` null keeps the stored privacy on a conflict (a new row is public).
     */
    @Modifying
    @Query(
        """
        INSERT INTO movie_ratings (movie_id, user_id, directing, cinematography, acting, soundtrack, screenplay,
                                   created_at_epoch_ms, score, review_title, review_text, is_private)
        VALUES (:movieId, :userId, :directing, :cinematography, :acting, :soundtrack, :screenplay,
                :createdAtEpochMs, :score, :reviewTitle, :reviewText, COALESCE(CAST(:isPrivate AS BOOLEAN), FALSE))
        ON CONFLICT (user_id, movie_id) DO UPDATE SET
            directing = EXCLUDED.directing, cinematography = EXCLUDED.cinematography, acting = EXCLUDED.acting,
            soundtrack = EXCLUDED.soundtrack, screenplay = EXCLUDED.screenplay, score = EXCLUDED.score,
            review_title = EXCLUDED.review_title, review_text = EXCLUDED.review_text,
            is_private = COALESCE(CAST(:isPrivate AS BOOLEAN), movie_ratings.is_private)
        """
    )
    fun upsert(
        movieId: Long, userId: Long,
        directing: Double?, cinematography: Double?, acting: Double?, soundtrack: Double?, screenplay: Double?,
        createdAtEpochMs: Long, score: Double?, reviewTitle: String?, reviewText: String?, isPrivate: Boolean?,
    ): Int

    /**
     * Ranked by score, or by one category when `ratingCategory` is set. Quick ratings have no
     * categories, so they are left out of a category ranking (they still rank by overall score).
     * Fork (ranking scroll): ties rank by rating id (the earlier rating first) so pages of `limit` from `offset`
     * never repeat or skip a title; the Ratings tab loads 30 at a time as you scroll.
     */
    @Query(
        """
        WITH ranked AS (
            SELECT r.id, r.movie_id, r.user_id, r.directing, r.cinematography, r.acting,
                   r.soundtrack, r.screenplay, r.created_at_epoch_ms, r.score, r.review_title, r.review_text, r.is_private,
                   ROW_NUMBER() OVER (
                       ORDER BY CASE :ratingCategory
                           WHEN 'directing' THEN r.directing
                           WHEN 'cinematography' THEN r.cinematography
                           WHEN 'acting' THEN r.acting
                           WHEN 'soundtrack' THEN r.soundtrack
                           WHEN 'screenplay' THEN r.screenplay
                           ELSE r.score
                       END DESC NULLS LAST, r.id
                   ) AS rank
            FROM movie_ratings r
            WHERE r.user_id = :userId
              AND (CASE :ratingCategory
                       WHEN 'directing' THEN r.directing
                       WHEN 'cinematography' THEN r.cinematography
                       WHEN 'acting' THEN r.acting
                       WHEN 'soundtrack' THEN r.soundtrack
                       WHEN 'screenplay' THEN r.screenplay
                       ELSE 0
                   END) IS NOT NULL
        )
        SELECT ranked.*
        FROM ranked
        INNER JOIN movies m ON ranked.movie_id = m.id
        WHERE (:genreId IS NULL OR m.genres LIKE CONCAT('%', :genreId, '%'))
          AND (:name IS NULL OR LOWER(m.original_title) LIKE LOWER(CONCAT('%', :name, '%')))
          AND (:tagId IS NULL OR EXISTS (SELECT 1 FROM tag_assignments ta INNER JOIN tags tg ON tg.id = ta.tag_id
               WHERE ta.tag_id = :tagId AND tg.user_id = :userId AND ta.media_type = 'movie' AND ta.media_id = m.id))
        ORDER BY ranked.rank
        LIMIT :limit OFFSET :offset
        """
    )
    fun findRankedRows(userId: Long, genreId: String?, name: String?, limit: Int, ratingCategory: String?, tagId: Long?, offset: Int): List<RatedMovieRow>
}
