package org.ratelog.watchlist.tonight

import org.ratelog.MediaType
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.stereotype.Component
import org.springframework.data.repository.Repository as DataRepository
import org.springframework.stereotype.Repository as SpringRepository

/** A title's stored length: minutes (a movie's runtime, a show's episode length), and whether a TMDB lookup is due. */
data class StoredRuntime(
    val minutes: Int?,
    /** No length yet and a lookup may run (never tried, or a failed one may be retried); false once TMDB had none. */
    val pending: Boolean,
)

/**
 * "What fits tonight": the lengths of many titles in one query, from the title_extras cache (V1080; filled when a title
 * page is opened, by Stats' runtime filler, or by [TitleRuntimeFiller] from the watchlist). Never calls TMDB.
 */
fun interface TitleRuntimeRepository {
    /** Keyed by TMDB id; a title with no cache row is absent (its length was never looked up). */
    fun find(type: MediaType, tmdbIds: Collection<Int>, nowMs: Long): Map<Int, StoredRuntime>

    companion object {
        val NONE = TitleRuntimeRepository { _, _, _ -> emptyMap() }
    }
}

/** Looks up missing lengths in the background (the extras pool); never waits. Returns how many were queued. */
fun interface TitleRuntimeFiller {
    fun fill(type: MediaType, tmdbIds: List<Int>): Int

    companion object {
        val NONE = TitleRuntimeFiller { _, _ -> 0 }
    }
}

data class TitleRuntimeRow(
    @Column("tmdb_id") val tmdbId: Int,
    @Column("runtime_minutes") val runtimeMinutes: Int?,
    @Column("fetched") val fetched: Boolean,
    @Column("retry_at_ms") val retryAtMs: Long?,
)

class TitleRuntimeMarker

@SpringRepository
interface TitleRuntimeDAO : DataRepository<TitleRuntimeMarker, Long> {
    @Query(
        """
        SELECT tmdb_id, runtime_minutes, (tmdb_fetched_at_epoch_ms IS NOT NULL) AS fetched,
               tmdb_next_refresh_at_epoch_ms AS retry_at_ms
        FROM title_extras
        WHERE media_type = :mediaType AND tmdb_id IN (:tmdbIds)
        """
    )
    fun find(mediaType: String, tmdbIds: Collection<Int>): List<TitleRuntimeRow>
}

@Component
class TitleRuntimeRepositoryImpl(private val dao: TitleRuntimeDAO) : TitleRuntimeRepository {
    override fun find(type: MediaType, tmdbIds: Collection<Int>, nowMs: Long): Map<Int, StoredRuntime> {
        if (tmdbIds.isEmpty()) return emptyMap()
        return tmdbIds.distinct().chunked(CHUNK).flatMap { dao.find(type.name, it) }.associate { row ->
            val minutes = row.runtimeMinutes?.takeIf { it > 0 }
            row.tmdbId to StoredRuntime(
                minutes = minutes,
                pending = minutes == null && !row.fetched && (row.retryAtMs == null || row.retryAtMs <= nowMs),
            )
        }
    }

    private companion object {
        /** Keeps one `IN (...)` list well under PostgreSQL's bind-parameter limit. */
        const val CHUNK = 1000
    }
}
