package org.ratelog.tile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.MediaType
import org.ratelog.customlist.saved.web.ListSavedView
import org.ratelog.test.UserFactory
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.seen.TileActionsView
import java.time.LocalDate
import java.util.Locale

/** The poster ladder (2026-12-07): ★ score › eye › ☰ (watchlist or your lists) › nothing, in one badge spot. */
class TileLadderTest {

    private val today = LocalDate.parse("2026-12-07")
    private val user = UserFactory.aUser(id = 7)

    private fun tile(
        tmdbId: Int = 603,
        type: MediaType = MediaType.movie,
        status: WatchStatus? = null,
        score: Double? = null,
        onWatchlist: Boolean = false,
        date: LocalDate = LocalDate.parse("1999-03-31"),
    ) = TileActionsView.of(tmdbId, type, status, score != null, date, today, Locale.ENGLISH, score = score, onWatchlist = onWatchlist)

    @Test
    fun `rated beats seen beats saved beats nothing`() {
        assertEquals(TileRung.RATED, TileLadder.rung(tile(status = WatchStatus.WATCHED, score = 8.0, onWatchlist = true), lists = 3))
        assertEquals(TileRung.SEEN, TileLadder.rung(tile(status = WatchStatus.WATCHED, onWatchlist = true), lists = 3))
        assertEquals(TileRung.SAVED, TileLadder.rung(tile(onWatchlist = true), lists = 0))
        assertEquals(TileRung.SAVED, TileLadder.rung(tile(), lists = 1))
        assertEquals(TileRung.NONE, TileLadder.rung(tile(), lists = 0))
        // A show rated as a whole (or by season) shows its ★ like a movie.
        assertEquals(TileRung.RATED, TileLadder.rung(tile(type = MediaType.tvshow, score = 7.5), lists = 2))
    }

    @Test
    fun `upcoming titles have no star or eye, so they show the saved mark or nothing`() {
        val upcoming = tile(onWatchlist = true, date = LocalDate.parse("2026-12-18"))
        assertTrue(upcoming.upcoming)
        assertEquals(TileRung.SAVED, TileLadder.rung(upcoming, lists = 0))
        assertEquals(TileRung.NONE, TileLadder.rung(tile(date = LocalDate.parse("2026-12-18")), lists = 0))
    }

    @Test
    fun `the saved mark is visible only on its own rung`() {
        assertTrue(TileSavedMark.of(tile(onWatchlist = true), 0).visible)
        assertFalse(TileSavedMark.of(tile(status = WatchStatus.WATCHED, onWatchlist = true), 2).visible)
        assertFalse(TileSavedMark.of(tile(status = WatchStatus.WATCHED, score = 9.0), 2).visible)
        assertFalse(TileSavedMark.of(tile(), 0).visible)
        assertEquals(TileSavedMark(onWatchlist = true, lists = 2, visible = true), TileSavedMark.of(tile(onWatchlist = true), 2))
    }

    @Test
    fun `the label says where it is`() {
        assertEquals("tile.saved.watchlist", TileSavedMark(true, 0, true).labelKey)
        assertEquals("tile.saved.list.one", TileSavedMark(false, 1, true).labelKey)
        assertEquals("tile.saved.list.many", TileSavedMark(false, 2, true).labelKey)
        assertEquals("tile.saved.both.one", TileSavedMark(true, 1, true).labelKey)
        assertEquals("tile.saved.both.many", TileSavedMark(true, 4, true).labelKey)
    }

    @Test
    fun `list counts for a whole page come from one query, per type, and none without a user`() {
        val repo = FakeTileMarksRepository(listCounts = mapOf(TileKey(MediaType.movie, 603) to 2, TileKey(MediaType.tvshow, 1396) to 1))
        val marks = TileMarks(repo) { user }
        assertEquals(0, repo.listQueries)

        // Two hundred tiles, both types: still one query.
        (1..200).forEach { marks.saved(tile(tmdbId = 10_000 + it, type = if (it % 2 == 0) MediaType.movie else MediaType.tvshow)) }
        assertEquals(TileSavedMark(false, 2, true), marks.saved(tile(603)))
        assertEquals(TileSavedMark(false, 1, true), marks.saved(tile(1396, MediaType.tvshow)))
        assertEquals(0, marks.listCount(MediaType.tvshow, 603), "movie and TV ids are separate namespaces")
        assertTrue(marks.inList(tile(603)))
        assertEquals(1, repo.listQueries)

        val anonymous = FakeTileMarksRepository(listCounts = mapOf(TileKey(MediaType.movie, 603) to 2))
        assertNull(TileMarks(anonymous) { null }.saved(tile(603, onWatchlist = true)))
        assertEquals(0, anonymous.listQueries)
    }

    @Test
    fun `a failing list query still shows the watchlist half`() {
        val marks = TileMarks(FakeTileMarksRepository(failure = IllegalStateException("db down"))) { user }
        assertEquals(TileSavedMark(true, 0, true), marks.saved(tile(onWatchlist = true)))
    }

    @Test
    fun `the saved mark is left out on the watchlist page and your own list's page only`() {
        assertTrue(TileSavedMarkInterceptor.hides("watchlist", emptyMap()))
        assertTrue(TileSavedMarkInterceptor.hides("list-detail", mapOf("isOwner" to true)))
        assertFalse(TileSavedMarkInterceptor.hides("list-detail", mapOf("isOwner" to false)), "someone else's list")
        assertFalse(TileSavedMarkInterceptor.hides("list-detail", emptyMap()))
        assertTrue(
            TileSavedMarkInterceptor.hides("list-detail", mapOf("isOwner" to false, "listSaved" to ListSavedView(5, true))),
            "an official list you saved counts as yours",
        )
        assertFalse(
            TileSavedMarkInterceptor.hides("list-detail", mapOf("isOwner" to false, "listSaved" to ListSavedView(5, false))),
            "an official list you haven't saved (or unsaved)",
        )
        assertFalse(TileSavedMarkInterceptor.hides("search", mapOf("isOwner" to true)))
        assertFalse(TileSavedMarkInterceptor.hides(null, emptyMap()))
    }

    @Test
    fun `the interceptor sets the flag the tile fragment reads`() {
        val own = org.springframework.web.servlet.ModelAndView("list-detail", mapOf("isOwner" to true))
        TileSavedMarkInterceptor().postHandle(
            org.springframework.mock.web.MockHttpServletRequest(), org.springframework.mock.web.MockHttpServletResponse(), Any(), own,
        )
        assertEquals(true, own.model[TileSavedMarkInterceptor.HIDDEN])

        val other = org.springframework.web.servlet.ModelAndView("discover")
        TileSavedMarkInterceptor().postHandle(
            org.springframework.mock.web.MockHttpServletRequest(), org.springframework.mock.web.MockHttpServletResponse(), Any(), other,
        )
        assertFalse(other.model.containsKey(TileSavedMarkInterceptor.HIDDEN))
    }

    private fun res(path: String) = javaClass.getResource(path)!!.readText()

    @Test
    fun `in place - the scripts keep the saved mark in step with the watchlist, seen, ratings and the list sheet`() {
        val js = res("/static/tile-actions.js")
        // Watchlist and Seen toggles, and a rating (tile-rate.js hands its state to ratelogTileActions.apply).
        assertTrue(Regex("""function apply\(stack, state\) \{[\s\S]*?syncSaved\(stack\);\s*\}""").containsMatchIn(js), "apply() re-ranks the ladder")
        assertTrue(js.contains("mark.hidden = outranked || !(onWatchlist || count > 0)"))
        assertTrue(js.contains("syncSaved(key, lists)") && js.contains("listCount(key)"))
        val rate = res("/static/tile-rate.js")
        assertTrue(rate.contains("applyLists(sheet.dataset.key, event.detail.count > 0, event.detail.count)"), "the sheet's new count")
        assertTrue(rate.contains("window.ratelogTileActions.syncSaved(key, count)"))
        assertTrue(rate.contains("before == null ? null : before + 1"), "New list adds one")
        val css = res("/static/tile-actions.css")
        assertTrue(css.contains(".tile-actions:has(a.tile-rate.is-on, .tile-seen.is-on) .tile-saved"))
        // The bottom group is positioned (the ☰ overlays the ★'s slot); tick-off mode's check is absolute against the whole
        // poster, so there the group must not be its containing block.
        assertTrue(Regex("""\.list-grid\.is-ticking \.tile-acts-bottom \{\s*position: static;""").containsMatchIn(css), "tick-off check stays top right")
    }

    @Test
    fun `list counts are one batched query over your lists plus the official lists you saved`() {
        val sql = TileMarksDAO::class.java.getMethod("findListCounts", Long::class.javaPrimitiveType)
            .getAnnotation(org.springframework.data.jdbc.repository.query.Query::class.java).value
        assertTrue("saved_lists s" in sql && "official_lists o" in sql && "s.user_id = :userId" in sql, "saved official lists count")
        assertTrue("UNION" in sql, "a list both yours and saved is counted once (UNION, then COUNT DISTINCT)")
        assertTrue("COUNT(DISTINCT i.list_id)" in sql)
        val repo = FakeTileMarksRepository(listCounts = mapOf(TileKey(MediaType.movie, 1) to 2))
        val marks = TileMarks(repo) { user }
        marks.saved(tile(tmdbId = 1)); marks.saved(tile(tmdbId = 2)); marks.saved(tile(tmdbId = 3))
        assertEquals(1, repo.listQueries, "one query for all tiles")
    }
}
