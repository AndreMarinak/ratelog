package org.ratelog.watchlist.getwatchlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.Overview
import org.ratelog.Title
import org.ratelog.TmdbId
import org.ratelog.movie.MovieDescription
import org.ratelog.movie.MovieDescriptionRepository
import org.ratelog.movie.MovieRepository
import org.ratelog.movie.rating.RatingRepository
import org.ratelog.test.InMemoryMediaStatusRepository
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryMovieRepository
import org.ratelog.test.InMemoryRatingRepository
import org.ratelog.test.InMemoryTitleRuntimeRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.test.InMemoryTvRatingRepository
import org.ratelog.test.InMemoryTvShowRepository
import org.ratelog.test.MovieFactory
import org.ratelog.test.RatingFactory
import org.ratelog.test.TvRatingFactory
import org.ratelog.test.TvShowFactory
import org.ratelog.tvshow.TvDescription
import org.ratelog.tvshow.TvDescriptionRepository
import org.ratelog.tvshow.TvShowRepository
import org.ratelog.tvshow.rating.TvRatingRepository
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.MediaStatusRepository
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.WatchlistEntry
import org.ratelog.watchlist.tonight.TitleRuntimeRepository
import org.ratelog.watchlist.tonight.TonightFilters
import org.ratelog.watchlist.tonight.TonightSort
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * Fork (2026-12-07, Watchlist speed): the Watchlist used to make about nine SQL statements per title (a status, the title,
 * the rating and one or two descriptions each), 1,100 for 120 titles. It now reads each kind of data once per media
 * type. Every repository call here is one SQL statement in the real implementations (the TV ratings batch is two: the
 * ratings and their seasons), so counting calls through the fakes bounds the page's queries, whatever the tab's size.
 */
class GetWatchlistQueryCountTest {

    private val user = User.Id(1)

    /** Calls per repository method name, through a counting proxy around each fake. */
    private val calls = mutableMapOf<String, Int>()

    private inline fun <reified T : Any> counted(target: T): T = Proxy.newProxyInstance(
        T::class.java.classLoader, arrayOf(T::class.java),
    ) { _, method, args ->
        if (method.declaringClass != Any::class.java) calls.merge("${T::class.simpleName}.${method.name}", 1, Int::plus)
        try {
            method.invoke(target, *(args ?: emptyArray()))
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    } as T

    private inner class Fixture(movieCount: Int, showCount: Int) {
        val statuses = InMemoryMediaStatusRepository()
        val movies = InMemoryMovieRepository()
        val movieDescriptions = InMemoryMovieDescriptionRepository()
        val ratings = InMemoryRatingRepository()
        val shows = InMemoryTvShowRepository()
        val showDescriptions = InMemoryTvDescriptionRepository()
        val tvRatings = InMemoryTvRatingRepository()
        val runtimes = InMemoryTitleRuntimeRepository()

        init {
            repeat(movieCount) { i ->
                val movie = movies.save(MovieFactory.aMovie(tmdbId = 1000 + i, originalTitle = "Movie $i", releaseYear = 1990 + i % 30))
                statuses.addToWatchlist(WatchlistEntry(user, MediaType.movie, movie.id!!.value, 10_000L + i))
                if (i % 3 == 0) ratings.save(RatingFactory.aQuickRating(movieId = movie.id!!, userId = user, score = 7.0))
                if (i % 4 == 0) statuses.save(MediaStatus(user, MediaType.movie, movie.id!!.value, WatchStatus.WATCHED, updatedAtEpochMs = 20_000L + i))
                if (i % 2 == 0) movieDescriptions.saveAll(listOf(MovieDescription(null, TmdbId(1000 + i), Lang.es, Title("Película $i"), Overview("o"))))
                movieDescriptions.saveAll(listOf(MovieDescription(null, TmdbId(1000 + i), Lang.en, Title("Film $i"), Overview("o"))))
                runtimes.put(MediaType.movie, 1000 + i, 90 + i)
            }
            repeat(showCount) { i ->
                val show = shows.save(TvShowFactory.aTvShow(tmdbId = 5000 + i, originalName = "Show $i", firstAirYear = 2000 + i % 20))
                statuses.addToWatchlist(WatchlistEntry(user, MediaType.tvshow, show.id!!.value, 30_000L + i))
                if (i % 2 == 0) statuses.save(MediaStatus(user, MediaType.tvshow, show.id!!.value, WatchStatus.WATCHING, updatedAtEpochMs = 40_000L + i))
                if (i % 3 == 0) tvRatings.save(TvRatingFactory.aTvRating(tvShowId = show.id!!, userId = user, seasonRatings = listOf(
                    TvRatingFactory.aSeasonRating(tvShowId = show.id!!, seasonNumber = 1, userId = user, directing = 8.0, cinematography = 8.0, acting = 8.0, soundtrack = 8.0, screenplay = 8.0),
                )))
                showDescriptions.saveAll(listOf(TvDescription(null, TmdbId(5000 + i), Lang.en, Title("Series $i"), Overview("o"))))
                runtimes.put(MediaType.tvshow, 5000 + i, 30)
            }
        }

        val handler = GetWatchlistHandler(
            counted<MediaStatusRepository>(statuses),
            counted<MovieRepository>(movies),
            counted<MovieDescriptionRepository>(movieDescriptions),
            counted<RatingRepository>(ratings),
            counted<TvShowRepository>(shows),
            counted<TvDescriptionRepository>(showDescriptions),
            counted<TvRatingRepository>(tvRatings),
            counted<LegacySeenRepository>(LegacySeenRepository.NONE),
            counted<TitleRuntimeRepository>(runtimes),
        )
    }

    /** Repository calls for one view of [status] / [type] (with the page's filters when [filters] is set). */
    private fun callsFor(fixture: Fixture, status: WatchStatus?, type: MediaType?, filters: TonightFilters? = null, lang: Lang = Lang.es): Int {
        calls.clear()
        fixture.handler.handle(GetWatchlist(user, status, type, lang, filters))
        return calls.values.sum()
    }

    @Test
    fun `the number of queries does not grow with the number of titles`() {
        val small = Fixture(movieCount = 3, showCount = 2)
        val large = Fixture(movieCount = 150, showCount = 40)
        val views = listOf<Triple<WatchStatus?, MediaType?, TonightFilters?>>(
            Triple(WatchStatus.WANT_TO_WATCH, MediaType.movie, TonightFilters.NONE),
            Triple(WatchStatus.WANT_TO_WATCH, MediaType.tvshow, TonightFilters(sort = TonightSort.SHORTEST)),
            Triple(WatchStatus.WATCHED, MediaType.movie, TonightFilters(sort = TonightSort.RATING)),
            Triple(WatchStatus.WATCHING, MediaType.tvshow, TonightFilters.NONE),
            Triple(null, null, null), // the API: every status, both types
        )
        for ((status, type, filters) in views) {
            val few = callsFor(small, status, type, filters)
            val many = callsFor(large, status, type, filters)
            assertEquals(few, many, "$status/$type: $calls")
            // findWatchlist, legacy seen, statuses, counts, runtimes + titles, ratings, descriptions per shown type.
            assertTrue(many <= 11, "$status/$type made $many repository calls: $calls")
        }
    }

    @Test
    fun `a movie tab makes eight queries, with no per-title lookups`() {
        val fixture = Fixture(movieCount = 120, showCount = 0)
        val total = callsFor(fixture, WatchStatus.WANT_TO_WATCH, MediaType.movie, TonightFilters.NONE)

        assertEquals(8, total, calls.toString())
        val perTitle = setOf(
            "MediaStatusRepository.find", "MovieRepository.findById", "RatingRepository.findByMovieIdAndUserId",
            "MovieDescriptionRepository.findByTmdbIdAndLang",
        )
        assertTrue(calls.keys.none { it in perTitle }, calls.toString())
    }

    @Test
    fun `items keep their titles in the metadata language, else English, and their scores and statuses`() {
        val fixture = Fixture(movieCount = 4, showCount = 3)
        val toWatch = fixture.handler.handle(GetWatchlist(user, WatchStatus.WANT_TO_WATCH, MediaType.movie, Lang.es)).items

        assertEquals(listOf("Film 3", "Película 2", "Film 1", "Película 0"), toWatch.map { it.title }, "newest first; Spanish where stored")
        assertEquals(listOf(7.0, null, null, 7.0), toWatch.map { it.score })
        assertEquals(listOf(true, false, false, true), toWatch.map { it.rewatch }, "rated or watched = seen = a rewatch")
        assertEquals(WatchStatus.WATCHED, toWatch.last().status, "a watched title on the watchlist keeps its progress status")

        val shows = fixture.handler.handle(GetWatchlist(user, WatchStatus.WANT_TO_WATCH, MediaType.tvshow, Lang.en)).items
        assertEquals(listOf("Series 2", "Series 1", "Series 0"), shows.map { it.title })
        assertEquals(listOf(false, false, true), shows.map { it.rated }, "a rated season makes the show rated")
        assertEquals(listOf(WatchStatus.WATCHING, WatchStatus.WANT_TO_WATCH, WatchStatus.WATCHING), shows.map { it.status })
    }
}
