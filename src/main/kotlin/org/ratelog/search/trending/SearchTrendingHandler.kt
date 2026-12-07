package org.ratelog.search.trending

import arrow.core.Either
import arrow.core.raise.either
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.browse.TtlCache
import org.ratelog.tmdb.TmdbClient
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

data class SearchTrendingQuery(val lang: Lang)

data class SearchTrending(val items: List<SearchTrendingItem>)

@Service
class SearchTrendingHandler(
    private val tmdbClient: TmdbClient,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Fork (2026-12-06): the same for everyone, so kept for half an hour per language (2 TMDB calls saved per search page). */
    private val cache = TtlCache<Lang, SearchTrending>(CACHE_TTL, maxEntries = 16, clock)

    // Fork (2026-12-06): no @Transactional: no database work, and a transaction held a connection during the TMDB calls.
    fun handle(query: SearchTrendingQuery): Either<SearchTrendingHandlerError, SearchTrending> = cache.getOrLoad(query.lang) { load(query) }

    private fun load(query: SearchTrendingQuery): Either<SearchTrendingHandlerError, SearchTrending> = either {
        val movies = tmdbClient.trendingMovies(query.lang).bind().take(LIMIT).map {
            SearchTrendingItem(
                tmdbId = it.id,
                title = it.title,
                posterPath = it.posterPath,
                year = it.releaseDate?.takeIf { d -> d.isNotBlank() }?.take(4)?.toIntOrNull(),
                type = MediaType.movie,
            )
        }
        val tvShows = tmdbClient.trendingTvShows(query.lang).bind().take(LIMIT).map {
            SearchTrendingItem(
                tmdbId = it.id,
                title = it.name,
                posterPath = it.posterPath,
                year = it.firstAirDate?.takeIf { d -> d.isNotBlank() }?.take(4)?.toIntOrNull(),
                type = MediaType.tvshow,
            )
        }
        SearchTrending(items = interleave(movies, tvShows))
    }

    companion object {
        private const val LIMIT = 5
        private val CACHE_TTL: Duration = Duration.ofMinutes(30)

        private fun interleave(movies: List<SearchTrendingItem>, tvShows: List<SearchTrendingItem>): List<SearchTrendingItem> {
            val result = mutableListOf<SearchTrendingItem>()
            val maxSize = maxOf(movies.size, tvShows.size)
            for (i in 0 until maxSize) {
                if (i < movies.size) result.add(movies[i])
                if (i < tvShows.size) result.add(tvShows[i])
            }
            return result
        }
    }
}
