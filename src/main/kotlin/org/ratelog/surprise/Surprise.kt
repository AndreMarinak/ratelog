package org.ratelog.surprise

import org.ratelog.MediaType
import kotlin.random.Random

/*
 * "Surprise me" (fork, user 2026-12-06: "I like the random thing, can be in the watchlist or within a list too. If I do
 * it within a list should match the filter of if I'm clicking on all, seen, unseen."). A button on the Watchlist and on
 * every list page picks one title at random from what the page shows right now (the list's All / Not seen / Seen tab,
 * the watchlist's status tab and Movies / TV), counted on the server so the whole filtered set is in the draw.
 */

/** One title in the draw: its type and local id (movies.id / tv.id). Sent back as `exclude=movie:12` by Pick again. */
data class SurpriseKey(val type: MediaType, val mediaId: Long) {
    val token: String get() = "${type.name}:$mediaId"

    companion object {
        /** `movie:12` / `tvshow:7` (also `tv:7`); anything else is null, so a bad `exclude` is simply ignored. */
        fun parse(value: String?): SurpriseKey? {
            val (type, id) = value?.trim()?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return null
            val mediaType = when (type.lowercase()) {
                "movie" -> MediaType.movie
                "tvshow", "tv" -> MediaType.tvshow
                else -> return null
            }
            return id.toLongOrNull()?.takeIf { it > 0 }?.let { SurpriseKey(mediaType, it) }
        }
    }
}

/** What the sheet shows about the pick: data already stored for the title (no TMDB call). */
data class SurpriseTitle(
    val key: SurpriseKey,
    val tmdbId: Int,
    val title: String,
    val year: Int?,
    val posterPath: String?,
    /** A movie's runtime, when its title page has cached it (`title_extras`). */
    val runtimeMinutes: Int? = null,
    /** A show's number of seasons. */
    val seasons: Int? = null,
) {
    val isMovie: Boolean get() = key.type == MediaType.movie
    val href: String get() = if (isMovie) "/movie/$tmdbId" else "/tv/$tmdbId"
}

/** The result: the title (null when there was nothing to pick from) and how many titles were in the draw. */
data class SurprisePick(val title: SurpriseTitle?, val count: Int) {
    companion object {
        val EMPTY = SurprisePick(null, 0)
    }
}

object SurprisePicker {
    /**
     * Picks one of [candidates] at random. Never [previous] again while there is anything else to pick, so Pick again
     * always shows a different title; with one candidate it is that one.
     */
    fun <T> pick(candidates: List<T>, previous: T?, random: Random): T? {
        if (candidates.isEmpty()) return null
        val pool = if (previous != null && candidates.size > 1) candidates.filter { it != previous }.ifEmpty { candidates } else candidates
        return pool[random.nextInt(pool.size)]
    }

    /**
     * Draws from [candidates] until [load] finds the title (a list item whose title row is gone is skipped, like the
     * pages skip it), so an unloadable entry never shows as an empty sheet. [SurprisePick.count] is the draw's size.
     */
    fun draw(candidates: List<SurpriseKey>, previous: SurpriseKey?, random: Random, load: (SurpriseKey) -> SurpriseTitle?): SurprisePick {
        val pool = candidates.distinct().toMutableList()
        val count = pool.size
        while (pool.isNotEmpty()) {
            val key = pick(pool, previous, random) ?: break
            load(key)?.let { return SurprisePick(it, count) }
            pool.remove(key)
        }
        return SurprisePick(null, count)
    }
}
