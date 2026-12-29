package org.ratelog.customlist.progress.tick

import org.ratelog.MediaType
import org.ratelog.customlist.progress.ListProgress
import org.ratelog.customlist.progress.ListProgressEntry
import org.ratelog.watchlist.seen.TitleReleaseRepository
import org.springframework.stereotype.Component

/** The titles of a list by their poster key (`movie:603`): one TMDB id lookup per media type. */
@Component
class TickTitles(
    private val titleReleaseRepository: TitleReleaseRepository,
) {
    fun byKey(progress: ListProgress): Map<String, ListProgressEntry> {
        val releases = progress.entries.groupBy({ it.mediaType }, { it.mediaId })
            .mapValues { (type, ids) -> titleReleaseRepository.find(type, ids) }
        return progress.entries.mapNotNull { entry ->
            val release = releases[entry.mediaType]?.get(entry.mediaId) ?: return@mapNotNull null
            val type = if (entry.mediaType == MediaType.movie) "movie" else "tv"
            "$type:${release.tmdbId}" to entry
        }.toMap()
    }
}
