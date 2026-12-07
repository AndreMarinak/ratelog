package org.ratelog.customlist.share

import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.titles.ListTitleNames
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.repository.Repository
import org.springframework.stereotype.Repository as SpringRepository

/** A list as the logged-out page shows it: stored data only (no TMDB or MDBList call, user 2026-12-06). */
data class SharedListHeader(
    val facts: ListShareFacts,
    val name: String,
    val numbered: Boolean,
    /** The owner's metadata language: the titles' names for a signed-out visitor (fork, 2026-12-07). */
    val ownerLang: Lang = Lang.en,
)

/**
 * One title: what is stored locally when it was added (year, poster path, and its name in the language asked for, else
 * English, else the original title), in list order.
 */
data class SharedListItem(
    val mediaType: String,
    val tmdbId: Int,
    val title: String,
    val year: Int?,
    val posterPath: String?,
)

interface SharedListRepository {
    /** Null when there is no such list. */
    fun facts(listId: CustomList.Id): ListShareFacts?

    fun header(listId: CustomList.Id): SharedListHeader?

    /** The titles in list order (position, then id: the order ranks are counted in), named in [lang]. */
    fun items(listId: CustomList.Id, lang: Lang): List<SharedListItem>
}

data class SharedListHeaderRow(
    val id: Long,
    val name: String,
    @Column("is_public") val isPublic: Boolean,
    @Column("is_official") val isOfficial: Boolean,
    val numbered: Boolean,
    @Column("owner_lang") val ownerLang: String?,
)

data class SharedListItemRow(
    @Column("media_type") val mediaType: String,
    @Column("tmdb_id") val tmdbId: Int?,
    val title: String?,
    val year: Int?,
    @Column("poster_path") val posterPath: String?,
)

class SharedListMarker

@SpringRepository
interface SharedListDAO : Repository<SharedListMarker, Long> {

    @Query(
        """
        SELECT cl.id AS id, cl.name AS name, cl.is_public AS is_public,
               EXISTS (SELECT 1 FROM official_lists o WHERE o.list_id = cl.id) AS is_official,
               COALESCE((SELECT opt.numbered FROM custom_list_options opt WHERE opt.list_id = cl.id), true) AS numbered,
               (SELECT u.metadata_lang FROM users u WHERE u.id = cl.user_id) AS owner_lang
        FROM custom_lists cl
        WHERE cl.id = :listId
        """
    )
    fun findHeader(listId: Long): SharedListHeaderRow?

    @Query(
        """
        SELECT i.media_type AS media_type,
               COALESCE(m.tmdb_id, t.tmdb_id) AS tmdb_id,
               COALESCE(m.original_title, t.original_name) AS title,
               COALESCE(m.release_year, t.first_air_year) AS year,
               COALESCE(m.poster_path, t.poster_path) AS poster_path
        FROM custom_list_items i
        LEFT JOIN movies m ON i.media_type = 'movie' AND m.id = i.media_id
        LEFT JOIN tv t ON i.media_type = 'tvshow' AND t.id = i.media_id
        WHERE i.list_id = :listId
        ORDER BY i.position, i.id
        """
    )
    fun findItems(listId: Long): List<SharedListItemRow>
}

@SpringRepository
class SharedListRepositoryImpl(
    private val dao: SharedListDAO,
    private val titleNames: ListTitleNames,
) : SharedListRepository {

    override fun facts(listId: CustomList.Id): ListShareFacts? = header(listId)?.facts

    override fun header(listId: CustomList.Id): SharedListHeader? = dao.findHeader(listId.value)?.let {
        SharedListHeader(
            ListShareFacts(CustomList.Id(it.id), it.isPublic, it.isOfficial), it.name, it.numbered,
            it.ownerLang?.let(Lang::parse) ?: Lang.en,
        )
    }

    override fun items(listId: CustomList.Id, lang: Lang): List<SharedListItem> {
        val rows = dao.findItems(listId.value)
        val names = titleNames.lookup(
            rows.filter { it.mediaType == MediaType.movie.name }.mapNotNull { it.tmdbId },
            rows.filter { it.mediaType == MediaType.tvshow.name }.mapNotNull { it.tmdbId },
            lang,
        )
        return rows.map {
            val type = if (it.mediaType == MediaType.movie.name) MediaType.movie else MediaType.tvshow
            val title = it.tmdbId?.let { id -> names.of(type, id, it.title) } ?: it.title
            SharedListItem(it.mediaType, it.tmdbId ?: 0, title ?: "Unknown", it.year, it.posterPath)
        }
    }
}
