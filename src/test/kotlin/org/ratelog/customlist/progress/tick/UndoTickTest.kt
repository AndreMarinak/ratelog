package org.ratelog.customlist.progress.tick

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.ratelog.MediaType
import org.ratelog.customlist.progress.GetListProgressError
import org.ratelog.customlist.progress.ListProgressFixture
import org.ratelog.test.InMemoryTitleReleaseRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.MovieFactory
import org.ratelog.test.MutableClock
import org.ratelog.test.UserFactory
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.WatchlistEntry
import org.ratelog.watchlist.seen.SeenStateReader
import org.ratelog.watchlist.seen.ToggleSeen
import org.ratelog.watchlist.seen.ToggleSeenHandler
import org.springframework.ui.ExtendedModelMap
import java.time.LocalDate

/** Tick-off Cancel: the snapshot the page carries, and putting the changed titles back. */
class UndoTickTest {

    private val f = ListProgressFixture()
    private val users = InMemoryUserRepository()
    private val alice = users.save(UserFactory.aUser(username = "alice"))
    private val bob = users.save(UserFactory.aUser(username = "bob"))
    private val clock = MutableClock()
    private val reader = SeenStateReader(f.statuses, f.ratings, f.tvRatings)
    private val titles = TickTitles(InMemoryTitleReleaseRepository(f.movies, f.shows))
    private val advice = TickSnapshotModelAdvice(f.handler, titles, f.statuses)
    private val undo = UndoTickHandler(f.handler, titles, f.statuses, reader, clock)
    private val toggle = ToggleSeenHandler(f.statuses, f.movies, f.shows, reader, clock)

    private val list = f.list(alice.id!!)
    private val coco = f.movies.save(MovieFactory.aMovie(tmdbId = 354912, originalTitle = "Coco", releaseDate = LocalDate.parse("2017-10-27")))
    private val toyStory = f.movies.save(MovieFactory.aMovie(tmdbId = 862, originalTitle = "Toy Story", releaseDate = LocalDate.parse("1995-11-22")))

    init {
        f.add(list, coco, toyStory)
    }

    private fun snapshot(mark: String? = "1"): List<String> {
        val model = ExtendedModelMap()
        advice.addTickSnapshot(alice, list.id!!.value, mark, model)
        return (model["tickSnapshot"] as String?)?.split(" ").orEmpty()
    }

    private fun states() = snapshot().map { TickState.parse(it)!! }

    private fun tap(mediaId: Long) = toggle.handle(ToggleSeen(alice.id!!, MediaType.movie, mediaId))

    private fun status(mediaId: Long) = f.statuses.find(alice.id!!, MediaType.movie, mediaId)
    private fun watchlist(mediaId: Long) = f.statuses.findWatchlistEntry(alice.id!!, MediaType.movie, mediaId)

    @Test
    fun `the snapshot is only there in tick-off mode, with what is seen now last`() {
        f.status(alice.id!!, toyStory, WatchStatus.WATCHED, at = 7)

        assertEquals(emptyList<String>(), snapshot(mark = null))
        assertEquals(listOf("movie:354912|-|0|-|0|0", "movie:862|WATCHED|7|-|0|1"), snapshot().sorted())
    }

    @Test
    fun `undo restores status, its date and the watchlist entry that marking seen took away`() {
        val cocoId = coco.id!!.value
        val toyId = toyStory.id!!.value
        f.statuses.addToWatchlist(WatchlistEntry(alice.id!!, MediaType.movie, cocoId, 11))
        f.status(alice.id!!, toyStory, WatchStatus.WATCHED, at = 7)
        val before = states()

        tap(cocoId) // marked: off the watchlist
        tap(toyId) // unmarked

        assertEquals(2.right(), undo.handle(UndoTick(list.id!!, alice.id!!, before)))
        assertNull(status(cocoId))
        assertEquals(11, watchlist(cocoId)!!.addedAtEpochMs)
        assertEquals(WatchStatus.WATCHED, status(toyId)!!.status)
        assertEquals(7, status(toyId)!!.updatedAtEpochMs)
    }

    @Test
    fun `only the titles sent are touched, and unchanged ones are not written`() {
        val before = states()
        tap(coco.id!!.value)
        tap(toyStory.id!!.value)

        assertEquals(1.right(), undo.handle(UndoTick(list.id!!, alice.id!!, before.filter { it.key == "movie:862" })))
        assertEquals(WatchStatus.WATCHED, status(coco.id!!.value)!!.status)
        assertNull(status(toyStory.id!!.value))
        assertEquals(0.right(), undo.handle(UndoTick(list.id!!, alice.id!!, before.filter { it.key == "movie:862" })))
    }

    @Test
    fun `a rated title is left alone, and so is a title not in the list`() {
        val before = states()
        f.rate(alice.id!!, coco, 8.0)
        f.status(alice.id!!, coco, WatchStatus.WATCHED, at = 3)

        val other = TickState("movie:999999", WatchStatus.WATCHED, 1, null, false)
        assertEquals(0.right(), undo.handle(UndoTick(list.id!!, alice.id!!, before + other)))
        assertEquals(WatchStatus.WATCHED, status(coco.id!!.value)!!.status)
    }

    @Test
    fun `someone else's private list is refused`() {
        val private = f.list(bob.id!!, isPublic = false, name = "Secret")

        assertEquals(GetListProgressError.NotAuthorized.left(), undo.handle(UndoTick(private.id!!, alice.id!!, emptyList())))
    }

    @Test
    fun `tokens that are not ours are refused`() {
        assertNull(TickState.parse("movie:1|WANT_TO_WATCH|0|-|0"))
        assertNull(TickState.parse("movie:1|SEEN|0|-|0"))
        assertNull(TickState.parse("movie:1|-|x|-|0"))
        assertNull(TickState.parse("movie:1|-|0"))
    }
}
