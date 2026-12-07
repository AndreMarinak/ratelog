package org.ratelog.watchlist.getwatchlist

import org.ratelog.MediaType
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.WatchStatus
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.stereotype.Component
import org.springframework.data.repository.Repository as DataRepository
import org.springframework.stereotype.Repository as SpringRepository

/**
 * Fork (2026-12-06): rated titles with no status row, which count as seen ([org.ratelog.watchlist.seen.SeenState]: a
 * rating from before statuses existed, or a movie whose status was cleared). The Seen tab and `GET /api/v1/statuses`
 * list them as Watched (dated by the rating) so they match the seen counts everywhere else, without rewriting any data.
 */
fun interface LegacySeenRepository {
    fun find(userId: User.Id, mediaType: MediaType?): List<MediaStatus>

    companion object {
        val NONE = LegacySeenRepository { _, _ -> emptyList() }
    }
}

data class LegacySeenRow(
    @Column("media_type") val mediaType: String,
    @Column("media_id") val mediaId: Long,
    @Column("rated_at") val ratedAt: Long,
)

class LegacySeenMarker

@SpringRepository
interface LegacySeenDAO : DataRepository<LegacySeenMarker, Long> {
    /** A movie rating, or a show with a rated season or a whole-show score, and no status for it. Newest first. */
    @Query(
        """
        SELECT 'movie' AS media_type, r.movie_id AS media_id, MAX(r.created_at_epoch_ms) AS rated_at
        FROM movie_ratings r
        WHERE r.user_id = :userId AND (CAST(:mediaType AS VARCHAR) IS NULL OR CAST(:mediaType AS VARCHAR) = 'movie')
          AND NOT EXISTS (SELECT 1 FROM media_statuses s
                          WHERE s.user_id = r.user_id AND s.media_type = 'movie' AND s.media_id = r.movie_id)
        GROUP BY r.movie_id
        UNION ALL
        SELECT 'tvshow' AS media_type, tr.tv_show_id AS media_id, MAX(tr.created_at_epoch_ms) AS rated_at
        FROM tv_ratings tr
        WHERE tr.user_id = :userId AND (CAST(:mediaType AS VARCHAR) IS NULL OR CAST(:mediaType AS VARCHAR) = 'tvshow')
          AND (tr.show_score IS NOT NULL
               OR EXISTS (SELECT 1 FROM season_ratings sr WHERE sr.user_id = tr.user_id AND sr.tv_show_id = tr.tv_show_id))
          AND NOT EXISTS (SELECT 1 FROM media_statuses s
                          WHERE s.user_id = tr.user_id AND s.media_type = 'tvshow' AND s.media_id = tr.tv_show_id)
        GROUP BY tr.tv_show_id
        ORDER BY rated_at DESC, media_id DESC
        """
    )
    fun find(userId: Long, mediaType: String?): List<LegacySeenRow>
}

@Component
class LegacySeenRepositoryImpl(private val dao: LegacySeenDAO) : LegacySeenRepository {
    override fun find(userId: User.Id, mediaType: MediaType?): List<MediaStatus> =
        dao.find(userId.value, mediaType?.name).map {
            MediaStatus(userId, MediaType.valueOf(it.mediaType), it.mediaId, WatchStatus.WATCHED, it.ratedAt)
        }
}
