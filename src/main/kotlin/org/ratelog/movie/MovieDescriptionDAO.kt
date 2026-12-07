package org.ratelog.movie

import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import org.springframework.data.repository.CrudRepository
import org.springframework.stereotype.Repository

@Table("movie_descriptions")
data class MovieDescriptionEntity(
    @Id val id: Long? = null,
    @Column("tmdb_id") val tmdbId: Int,
    val lang: String,
    val title: String,
    val overview: String?,
)

/** Fork (2026-12-07): one movie's display title, from [MovieDescriptionDAO.findTitles]. */
data class MovieTitleRow(
    @Column("tmdb_id") val tmdbId: Int,
    val title: String,
)

@Repository
interface MovieDescriptionDAO : CrudRepository<MovieDescriptionEntity, Long> {

    @Query(
        """
        SELECT * FROM movie_descriptions
        WHERE tmdb_id = :tmdbId AND lang = :lang
        LIMIT 1
        """
    )
    fun findByTmdbIdAndLang(tmdbId: Int, lang: String): MovieDescriptionEntity?

    @Query("SELECT * FROM movie_descriptions WHERE tmdb_id IN (:tmdbIds) AND lang IN (:langs) ORDER BY id")
    fun findByTmdbIdsAndLangs(tmdbIds: Collection<Int>, langs: Collection<String>): List<MovieDescriptionEntity>

    @Query(
        """
        SELECT * FROM movie_descriptions
        WHERE tmdb_id = :tmdbId
        """
    )
    fun findAllByTmdbId(tmdbId: Int): List<MovieDescriptionEntity>

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM movie_descriptions WHERE tmdb_id = :tmdbId)
        """
    )
    fun existsAnyByTmdbId(tmdbId: Int): Boolean

    /** Fork (2026-12-07): the [lang] title of each movie, else its English one: one row per movie that has either. */
    @Query(
        """
        SELECT DISTINCT ON (tmdb_id) tmdb_id, title
        FROM movie_descriptions
        WHERE tmdb_id IN (:tmdbIds) AND lang IN (:lang, 'en')
        ORDER BY tmdb_id, CASE WHEN lang = :lang THEN 0 ELSE 1 END, id
        """
    )
    fun findTitles(tmdbIds: Collection<Int>, lang: String): List<MovieTitleRow>
}
