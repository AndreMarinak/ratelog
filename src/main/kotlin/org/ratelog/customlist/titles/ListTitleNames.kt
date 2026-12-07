package org.ratelog.customlist.titles

import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.TmdbId
import org.ratelog.movie.MovieDescriptionRepository
import org.ratelog.tvshow.TvDescriptionRepository
import org.springframework.stereotype.Component

/**
 * The name a list shows for each title (fork, 2026-12-07): the title in the viewer's metadata language, else English,
 * else the original title, as title pages, tiles and the Watchlist show it. List pages and share views used to show the
 * original title ("千と千尋の神隠し" for Spirited Away). Stored translations only, two queries per list (one per type):
 * no TMDB call, so the logged-out share views stay free.
 */
@Component
class ListTitleNames(
    private val movieDescriptions: MovieDescriptionRepository,
    private val tvDescriptions: TvDescriptionRepository,
) {
    fun lookup(movieTmdbIds: Collection<Int>, showTmdbIds: Collection<Int>, lang: Lang): Names {
        val movies = if (movieTmdbIds.isEmpty()) emptyMap()
        else movieDescriptions.findTitles(movieTmdbIds.distinct().map(::TmdbId), lang)
        val shows = if (showTmdbIds.isEmpty()) emptyMap()
        else tvDescriptions.findTitles(showTmdbIds.distinct().map(::TmdbId), lang)
        return Names(
            movies.entries.associate { it.key.value to it.value.value },
            shows.entries.associate { it.key.value to it.value.value },
        )
    }

    /** One title's name ([lookup] for a single title). */
    fun of(type: MediaType, tmdbId: Int, original: String?, lang: Lang): String? = when (type) {
        MediaType.movie -> lookup(listOf(tmdbId), emptyList(), lang)
        MediaType.tvshow -> lookup(emptyList(), listOf(tmdbId), lang)
    }.of(type, tmdbId, original)

    class Names(private val movies: Map<Int, String>, private val shows: Map<Int, String>) {
        /** The localized name, else [original] (the title as stored when no translation was saved). */
        fun of(type: MediaType, tmdbId: Int, original: String?): String? = when (type) {
            MediaType.movie -> movies[tmdbId]
            MediaType.tvshow -> shows[tmdbId]
        }?.takeIf { it.isNotBlank() } ?: original
    }
}
