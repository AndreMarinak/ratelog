package org.ratelog.tvshow

import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import org.springframework.data.repository.CrudRepository
import org.springframework.stereotype.Repository

@Table("tv_descriptions")
data class TvDescriptionEntity(
    @Id val id: Long? = null,
    @Column("tmdb_id") val tmdbId: Int,
    val lang: String,
    val name: String,
    val overview: String?,
)

/** Fork (2026-12-07): one show's display name, from [TvDescriptionDAO.findTitles]. */
data class TvTitleRow(
    @Column("tmdb_id") val tmdbId: Int,
    val name: String,
)

@Repository
interface TvDescriptionDAO : CrudRepository<TvDescriptionEntity, Long> {

    @Query(
        """
        SELECT * FROM tv_descriptions
        WHERE tmdb_id = :tmdbId AND lang = :lang
        LIMIT 1
        """
    )
    fun findByTmdbIdAndLang(tmdbId: Int, lang: String): TvDescriptionEntity?

    @Query("SELECT * FROM tv_descriptions WHERE tmdb_id IN (:tmdbIds) AND lang IN (:langs) ORDER BY id")
    fun findByTmdbIdsAndLangs(tmdbIds: Collection<Int>, langs: Collection<String>): List<TvDescriptionEntity>

    @Query(
        """
        SELECT * FROM tv_descriptions
        WHERE tmdb_id = :tmdbId
        """
    )
    fun findAllByTmdbId(tmdbId: Int): List<TvDescriptionEntity>

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM tv_descriptions WHERE tmdb_id = :tmdbId)
        """
    )
    fun existsAnyByTmdbId(tmdbId: Int): Boolean

    /** Fork (2026-12-07): the [lang] name of each show, else its English one: one row per show that has either. */
    @Query(
        """
        SELECT DISTINCT ON (tmdb_id) tmdb_id, name
        FROM tv_descriptions
        WHERE tmdb_id IN (:tmdbIds) AND lang IN (:lang, 'en')
        ORDER BY tmdb_id, CASE WHEN lang = :lang THEN 0 ELSE 1 END, id
        """
    )
    fun findTitles(tmdbIds: Collection<Int>, lang: String): List<TvTitleRow>
}
