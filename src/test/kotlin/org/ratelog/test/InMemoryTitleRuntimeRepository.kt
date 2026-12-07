package org.ratelog.test

import org.ratelog.MediaType
import org.ratelog.watchlist.tonight.StoredRuntime
import org.ratelog.watchlist.tonight.TitleRuntimeFiller
import org.ratelog.watchlist.tonight.TitleRuntimeRepository

/** The title_extras lengths "What fits tonight" reads, keyed by type and TMDB id. A title never stored is absent. */
class InMemoryTitleRuntimeRepository : TitleRuntimeRepository {
    private val store = mutableMapOf<Pair<MediaType, Int>, StoredRuntime>()
    var queries = 0
        private set

    fun put(type: MediaType, tmdbId: Int, minutes: Int?, pending: Boolean = false) {
        store[type to tmdbId] = StoredRuntime(minutes, pending)
    }

    override fun find(type: MediaType, tmdbIds: Collection<Int>, nowMs: Long): Map<Int, StoredRuntime> {
        queries++
        return tmdbIds.mapNotNull { id -> store[type to id]?.let { id to it } }.toMap()
    }
}

/** Records what would be looked up in the background. */
class RecordingRuntimeFiller : TitleRuntimeFiller {
    val calls = mutableListOf<Pair<MediaType, List<Int>>>()

    override fun fill(type: MediaType, tmdbIds: List<Int>): Int {
        calls += type to tmdbIds
        return tmdbIds.size
    }
}
