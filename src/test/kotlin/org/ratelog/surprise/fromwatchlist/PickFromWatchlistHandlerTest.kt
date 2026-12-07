package org.ratelog.surprise.fromwatchlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.ratelog.MediaType
import org.ratelog.surprise.SurpriseKey
import org.ratelog.surprise.SurpriseTitleLoader
import org.ratelog.test.InMemoryMediaStatusRepository
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryMovieRepository
import org.ratelog.test.InMemoryTitleExtrasRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.test.InMemoryTvShowRepository
import org.ratelog.test.MovieFactory
import org.ratelog.test.TvShowFactory
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.WatchlistEntry
import kotlin.random.Random

class PickFromWatchlistHandlerTest {

    private val statuses = InMemoryMediaStatusRepository()
    private val movies = InMemoryMovieRepository()
    private val shows = InMemoryTvShowRepository()
    private val handler = PickFromWatchlistHandler(
        statuses,
        SurpriseTitleLoader(movies, InMemoryMovieDescriptionRepository(), shows, InMemoryTvDescriptionRepository(), InMemoryTitleExtrasRepository()),
        Random(3),
    )
    private val me = User.Id(1)
    private val someoneElse = User.Id(2)

    private fun movie(title: String) = movies.save(MovieFactory.aMovie(originalTitle = title))
    private fun show(name: String) = shows.save(TvShowFactory.aTvShow(originalName = name))
    private fun listMovie(user: User.Id, id: Long) = statuses.addToWatchlist(WatchlistEntry(user, MediaType.movie, id, 1L))
    private fun listShow(user: User.Id, id: Long) = statuses.addToWatchlist(WatchlistEntry(user, MediaType.tvshow, id, 1L))

    private fun titles(status: WatchStatus, type: MediaType, times: Int = 60): Set<String?> =
        (1..times).map { handler.handle(PickFromWatchlist(me, status, type)).title?.title }.toSet()

    @Test
    fun `To watch picks from the watchlist of the selected type, rewatches included, only the viewer's`() {
        val dune = movie("Dune")
        val up = movie("Up")
        val heat = movie("Heat")
        val bear = show("The Bear")
        listMovie(me, dune.id!!.value)
        listMovie(me, up.id!!.value)
        statuses.save(MediaStatus(me, MediaType.movie, up.id!!.value, WatchStatus.WATCHED, 2L)) // seen: a rewatch, still listed
        listShow(me, bear.id!!.value)
        listMovie(someoneElse, heat.id!!.value)

        assertEquals(setOf("Dune", "Up"), titles(WatchStatus.WANT_TO_WATCH, MediaType.movie))
        assertEquals(setOf("The Bear"), titles(WatchStatus.WANT_TO_WATCH, MediaType.tvshow))
        assertEquals(2, handler.handle(PickFromWatchlist(me, WatchStatus.WANT_TO_WATCH, MediaType.movie)).count)
    }

    @Test
    fun `the other tabs pick from their status`() {
        val bear = show("The Bear")
        val severance = show("Severance")
        val lost = show("Lost")
        statuses.save(MediaStatus(me, MediaType.tvshow, bear.id!!.value, WatchStatus.WATCHING, 1L))
        statuses.save(MediaStatus(me, MediaType.tvshow, severance.id!!.value, WatchStatus.WATCHING, 2L))
        statuses.save(MediaStatus(me, MediaType.tvshow, lost.id!!.value, WatchStatus.DROPPED, 3L))

        assertEquals(setOf("The Bear", "Severance"), titles(WatchStatus.WATCHING, MediaType.tvshow))
        assertEquals(setOf("Lost"), titles(WatchStatus.DROPPED, MediaType.tvshow))
        assertEquals(setOf<String?>(null), titles(WatchStatus.WATCHING, MediaType.movie, times = 3))
    }

    @Test
    fun `an empty tab gives nothing, and pick again never repeats`() {
        val pick = handler.handle(PickFromWatchlist(me, WatchStatus.WATCHED, MediaType.movie))
        assertNull(pick.title)
        assertEquals(0, pick.count)

        listOf("A", "B", "C").map(::movie).forEach { listMovie(me, it.id!!.value) }
        var previous: SurpriseKey? = null
        repeat(30) {
            val next = handler.handle(PickFromWatchlist(me, WatchStatus.WANT_TO_WATCH, MediaType.movie, previous)).title!!.key
            assertNotEquals(previous, next)
            previous = next
        }
    }
}
