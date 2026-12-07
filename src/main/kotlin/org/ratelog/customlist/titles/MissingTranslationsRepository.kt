package org.ratelog.customlist.titles

import org.ratelog.TmdbId
import org.ratelog.Title
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Repository as SpringRepository

/** A title that sits in a list with no stored translation at all: its TMDB id and original title. */
data class UntranslatedTitle(val tmdbId: TmdbId, val originalTitle: Title)

/** Titles in lists whose translations were never stored (fork, 2026-12-07; read by [ListTitleTranslationsBackfill]). */
interface MissingTranslationsRepository {
    fun movies(limit: Int): List<UntranslatedTitle>
    fun shows(limit: Int): List<UntranslatedTitle>
}

data class UntranslatedRow(
    @Column("tmdb_id") val tmdbId: Int,
    val title: String,
)

class MissingTranslationsMarker

@SpringRepository
interface MissingTranslationsDAO : Repository<MissingTranslationsMarker, Long> {

    @Query(
        """
        SELECT m.tmdb_id AS tmdb_id, m.original_title AS title
        FROM movies m
        WHERE EXISTS (SELECT 1 FROM custom_list_items i WHERE i.media_type = 'movie' AND i.media_id = m.id)
          AND NOT EXISTS (SELECT 1 FROM movie_descriptions d WHERE d.tmdb_id = m.tmdb_id)
        ORDER BY m.id
        LIMIT :limit
        """
    )
    fun movies(limit: Int): List<UntranslatedRow>

    @Query(
        """
        SELECT t.tmdb_id AS tmdb_id, t.original_name AS title
        FROM tv t
        WHERE EXISTS (SELECT 1 FROM custom_list_items i WHERE i.media_type = 'tvshow' AND i.media_id = t.id)
          AND NOT EXISTS (SELECT 1 FROM tv_descriptions d WHERE d.tmdb_id = t.tmdb_id)
        ORDER BY t.id
        LIMIT :limit
        """
    )
    fun shows(limit: Int): List<UntranslatedRow>
}

@SpringRepository
class MissingTranslationsRepositoryImpl(private val dao: MissingTranslationsDAO) : MissingTranslationsRepository {
    override fun movies(limit: Int): List<UntranslatedTitle> = dao.movies(limit).map { it.toTitle() }
    override fun shows(limit: Int): List<UntranslatedTitle> = dao.shows(limit).map { it.toTitle() }

    private fun UntranslatedRow.toTitle() = UntranslatedTitle(TmdbId(tmdbId), Title(title))
}
