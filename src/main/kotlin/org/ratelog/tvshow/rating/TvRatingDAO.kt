package org.ratelog.tvshow.rating

import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.repository.query.Modifying
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import org.springframework.data.repository.CrudRepository
import org.springframework.stereotype.Repository
import java.util.Optional

@Table("tv_ratings")
data class TvRatingEntity(
    @Id val id: Long? = null,
    @Column("tv_show_id") val tvShowId: Long,
    @Column("user_id") val userId: Long,
    @Column("created_at_epoch_ms") val createdAtEpochMs: Long,
    val score: Double?,
    // Fork (V1140): the whole-show score, used as `score` while no season is rated.
    @Column("show_score") val showScore: Double? = null,
    @Column("show_rated_at_epoch_ms") val showRatedAtEpochMs: Long? = null,
    // Fork (V1156): the show's rating (whole-show score and every season) is private.
    @Column("is_private") val isPrivate: Boolean = false,
)

@Table("season_ratings")
data class SeasonRatingEntity(
    @Id val id: Long? = null,
    @Column("tv_show_id") val tvShowId: Long,
    @Column("season_number") val seasonNumber: Int,
    @Column("user_id") val userId: Long,
    // Null for a quick rating (score only).
    val directing: Double?,
    val cinematography: Double?,
    val acting: Double?,
    val soundtrack: Double?,
    val screenplay: Double?,
    val score: Double,
    @Column("created_at_epoch_ms") val createdAtEpochMs: Long,
    @Column("review_title") val reviewTitle: String? = null,
    @Column("review_text") val reviewText: String? = null,
)

data class RatedTvRow(
    val id: Long?,
    val tvShowId: Long,
    val userId: Long,
    val createdAtEpochMs: Long,
    val score: Double?,
    val showScore: Double?,
    val showRatedAtEpochMs: Long?,
    val isPrivate: Boolean = false,
    val rank: Long,
    val avgDirecting: Double?,
    val avgCinematography: Double?,
    val avgActing: Double?,
    val avgSoundtrack: Double?,
    val avgScreenplay: Double?,
    val avgScore: Double?,
)

@Repository
interface TvRatingDAO : CrudRepository<TvRatingEntity, Long> {
    fun findFirstByTvShowIdAndUserId(tvShowId: Long, userId: Long): Optional<TvRatingEntity>

    @Query("SELECT * FROM tv_ratings WHERE user_id = :userId AND tv_show_id IN (:tvShowIds)")
    fun findByUserIdAndTvShowIds(userId: Long, tvShowIds: Collection<Long>): List<TvRatingEntity>

    /**
     * Fork (2026-12-06): one TV rating save at a time per user and show, until the transaction ends (works before the
     * show has a rating row, unlike a row lock). Saves only write their own changes, so the next one keeps them.
     */
    @Query("SELECT COUNT(*) FROM (SELECT pg_advisory_xact_lock(hashtextextended('tv_rating:' || CAST(:userId AS TEXT) || ':' || CAST(:tvShowId AS TEXT), 0))) l")
    fun lockShowRating(userId: Long, tvShowId: Long): Long

    @Modifying
    @Query("UPDATE tv_ratings SET show_score = :showScore, show_rated_at_epoch_ms = :showRatedAt WHERE user_id = :userId AND tv_show_id = :tvShowId")
    fun updateShowScore(userId: Long, tvShowId: Long, showScore: Double?, showRatedAt: Long?): Int

    /** Fork (2026-12-19): private ratings, one flag per show. */
    @Modifying
    @Query("UPDATE tv_ratings SET is_private = :isPrivate WHERE user_id = :userId AND tv_show_id = :tvShowId")
    fun updatePrivacy(userId: Long, tvShowId: Long, isPrivate: Boolean): Int

    /** The show's score from the rows as they are now: the average of its rated seasons, else the whole-show score. */
    @Modifying
    @Query(
        """
        UPDATE tv_ratings tr
        SET score = COALESCE((SELECT AVG(sr.score) FROM season_ratings sr
                              WHERE sr.user_id = tr.user_id AND sr.tv_show_id = tr.tv_show_id), tr.show_score)
        WHERE tr.user_id = :userId AND tr.tv_show_id = :tvShowId
        """
    )
    fun recomputeScore(userId: Long, tvShowId: Long): Int

    @Modifying
    @Query(
        """
        DELETE FROM tv_ratings tr
        WHERE tr.id = :id
          AND NOT EXISTS (SELECT 1 FROM season_ratings sr WHERE sr.user_id = tr.user_id AND sr.tv_show_id = tr.tv_show_id)
        """
    )
    fun deleteIfEmpty(id: Long): Int

    /**
     * Ranked by score, or by one category when `ratingCategory` is set. A show's category score is the
     * average over its detailed seasons (AVG skips quick ratings' nulls); shows rated only quickly are
     * left out of a category ranking.
     * Fork: shows rated only as a whole (`show_score`, no seasons) are ranked by that score (LEFT JOIN), and like
     * quick-only shows they have no categories.
     * Fork (ranking scroll): ties rank by rating id so pages of `limit` from `offset` never repeat or skip a show.
     */
    @Query(
        """
        WITH season_averages AS (
            SELECT sr.tv_show_id,
                   AVG(sr.directing) as avg_directing,
                   AVG(sr.cinematography) as avg_cinematography,
                   AVG(sr.acting) as avg_acting,
                   AVG(sr.soundtrack) as avg_soundtrack,
                   AVG(sr.screenplay) as avg_screenplay,
                   AVG(sr.score) as avg_score
            FROM season_ratings sr
            WHERE sr.user_id = :userId
            GROUP BY sr.tv_show_id
        ),
        ranked AS (
            SELECT r.id, r.tv_show_id, r.user_id, r.created_at_epoch_ms, r.score, r.show_score, r.show_rated_at_epoch_ms, r.is_private,
                   sa.avg_directing, sa.avg_cinematography, sa.avg_acting,
                   sa.avg_soundtrack, sa.avg_screenplay, sa.avg_score,
                   ROW_NUMBER() OVER (
                       ORDER BY CASE :ratingCategory
                           WHEN 'directing' THEN sa.avg_directing
                           WHEN 'cinematography' THEN sa.avg_cinematography
                           WHEN 'acting' THEN sa.avg_acting
                           WHEN 'soundtrack' THEN sa.avg_soundtrack
                           WHEN 'screenplay' THEN sa.avg_screenplay
                           ELSE r.score
                       END DESC NULLS LAST, r.id
                   ) AS rank
            FROM tv_ratings r
            LEFT JOIN season_averages sa ON r.tv_show_id = sa.tv_show_id
            WHERE r.user_id = :userId
              AND (sa.tv_show_id IS NOT NULL OR r.show_score IS NOT NULL)
              AND (CASE :ratingCategory
                       WHEN 'directing' THEN sa.avg_directing
                       WHEN 'cinematography' THEN sa.avg_cinematography
                       WHEN 'acting' THEN sa.avg_acting
                       WHEN 'soundtrack' THEN sa.avg_soundtrack
                       WHEN 'screenplay' THEN sa.avg_screenplay
                       ELSE 0
                   END) IS NOT NULL
        )
        SELECT ranked.*
        FROM ranked
        INNER JOIN tv t ON ranked.tv_show_id = t.id
        WHERE (:genreId IS NULL OR t.genres LIKE CONCAT('%', :genreId, '%'))
          AND (:name IS NULL OR LOWER(t.original_name) LIKE LOWER(CONCAT('%', :name, '%')))
          AND (:tagId IS NULL OR EXISTS (SELECT 1 FROM tag_assignments ta INNER JOIN tags tg ON tg.id = ta.tag_id
               WHERE ta.tag_id = :tagId AND tg.user_id = :userId AND ta.media_type = 'tvshow' AND ta.media_id = t.id))
        ORDER BY ranked.rank
        LIMIT :limit OFFSET :offset
        """
    )
    fun findRankedRows(userId: Long, genreId: String?, name: String?, limit: Int, ratingCategory: String?, tagId: Long?, offset: Int): List<RatedTvRow>
}

@Repository
interface SeasonRatingDAO : CrudRepository<SeasonRatingEntity, Long> {
    fun findByTvShowIdAndUserId(tvShowId: Long, userId: Long): List<SeasonRatingEntity>

    @Query("SELECT * FROM season_ratings WHERE user_id = :userId AND tv_show_id IN (:tvShowIds)")
    fun findByUserIdAndTvShowIds(userId: Long, tvShowIds: Collection<Long>): List<SeasonRatingEntity>

    /** Fork (2026-12-06): replaces one season's scores and review (its date stays). 0 when the season isn't rated. */
    @Modifying
    @Query(
        """
        UPDATE season_ratings
        SET directing = :directing, cinematography = :cinematography, acting = :acting, soundtrack = :soundtrack,
            screenplay = :screenplay, score = :score, review_title = :reviewTitle, review_text = :reviewText
        WHERE user_id = :userId AND tv_show_id = :tvShowId AND season_number = :seasonNumber
        """
    )
    fun updateSeason(
        userId: Long, tvShowId: Long, seasonNumber: Int,
        directing: Double?, cinematography: Double?, acting: Double?, soundtrack: Double?, screenplay: Double?,
        score: Double, reviewTitle: String?, reviewText: String?,
    ): Int

    @Modifying
    @Query("DELETE FROM season_ratings WHERE user_id = :userId AND tv_show_id = :tvShowId AND season_number = :seasonNumber")
    fun deleteSeason(userId: Long, tvShowId: Long, seasonNumber: Int): Int
}