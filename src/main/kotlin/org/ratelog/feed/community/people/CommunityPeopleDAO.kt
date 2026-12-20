package org.ratelog.feed.community.people

import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Repository as SpringRepository

data class CommunityPersonEntity(
    val id: Long,
    val username: String,
    val ratingCount: Long,
    val following: Boolean,
)

class CommunityPersonMarker

/**
 * Fork: every account except the viewer, A-Z (case-insensitive), with its number of ratings (movie ratings plus rated
 * seasons, the same rows the Community feed shows) and whether the viewer follows it. Fork (2026-12-19): private
 * ratings are not counted (the viewer is never in this list, so they are always someone else's). One query, no paging: a
 * self-hosted instance has a handful of accounts.
 */
@SpringRepository
interface CommunityPeopleDAO : Repository<CommunityPersonMarker, Long> {

    @Query(
        """
        SELECT
            u.id AS id,
            u.username AS username,
            (SELECT COUNT(*) FROM movie_ratings mr WHERE mr.user_id = u.id AND NOT mr.is_private)
              + (SELECT COUNT(*) FROM season_ratings sr WHERE sr.user_id = u.id
                   AND NOT EXISTS (SELECT 1 FROM tv_ratings p WHERE p.user_id = sr.user_id
                                   AND p.tv_show_id = sr.tv_show_id AND p.is_private)) AS rating_count,
            EXISTS (
                SELECT 1 FROM users_follows uf WHERE uf.follower_id = :viewerId AND uf.followed_id = u.id
            ) AS following
        FROM users u
        WHERE u.id <> :viewerId
        ORDER BY LOWER(u.username), u.id
        """
    )
    fun findAllExcept(viewerId: Long): List<CommunityPersonEntity>
}
