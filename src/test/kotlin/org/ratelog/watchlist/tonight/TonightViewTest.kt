package org.ratelog.watchlist.tonight

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Genre
import org.ratelog.MediaType
import org.ratelog.browse.BrowseDecade
import org.ratelog.search.SearchYearFilter
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.getwatchlist.WatchlistItem
import java.time.LocalDate

/** "What fits tonight" (user, 2026-12-06): each filter, each sort, titles without a length, and the URL round trip. */
class TonightViewTest {

    private val today = LocalDate.parse("2026-12-07")
    private var nextId = 1L

    private fun item(
        title: String,
        minutes: Int? = null,
        genres: List<Genre> = emptyList(),
        year: Int? = null,
        score: Double? = null,
        released: LocalDate? = null,
        type: MediaType = MediaType.movie,
    ): WatchlistItem {
        val id = nextId++
        return WatchlistItem(
            mediaType = type, mediaId = id, tmdbId = id.toInt(), title = title, year = year ?: released?.year,
            posterPath = null, status = WatchStatus.WANT_TO_WATCH, score = null, updatedAtEpochMs = 100 - id,
            releaseDate = released, genres = genres, tmdbScore = score, runtimeMinutes = minutes,
        )
    }

    // Newest first, the tab's own order.
    private val shortComedy = item("Paddington", 89, listOf(Genre.COMEDY, Genre.FAMILY), score = 7.2, released = LocalDate.parse("2014-11-28"))
    private val ninety = item("Run Lola Run", 90, listOf(Genre.THRILLER), score = 7.6, released = LocalDate.parse("1998-08-20"))
    private val twoHours = item("Groundhog Day", 120, listOf(Genre.COMEDY, Genre.ROMANCE), score = 7.6, released = LocalDate.parse("1993-02-11"))
    private val epic = item("Heat", 170, listOf(Genre.CRIME, Genre.THRILLER), score = 7.9, released = LocalDate.parse("1995-12-15"))
    private val unknown = item("Mystery Film", null, listOf(Genre.COMEDY), score = null, year = 1994)
    private val all = listOf(shortComedy, ninety, twoHours, epic, unknown)

    private fun titles(filters: TonightFilters, items: List<WatchlistItem> = all) =
        TonightView.apply(items, filters).items.map { it.title }

    @Test
    fun `lengths include their bound and never overlap`() {
        assertEquals(listOf("Paddington", "Run Lola Run"), titles(TonightFilters(length = TonightLength.UNDER_90)))
        assertEquals(listOf("Paddington", "Run Lola Run", "Groundhog Day"), titles(TonightFilters(length = TonightLength.UNDER_120)))
        assertEquals(listOf("Heat"), titles(TonightFilters(length = TonightLength.OVER_120)))
        assertTrue(TonightLength.EPISODE_UNDER_30.matches(30) && !TonightLength.EPISODE_UNDER_30.matches(31))
        assertTrue(TonightLength.EPISODE_UNDER_60.matches(60) && TonightLength.EPISODE_OVER_60.matches(61) && !TonightLength.EPISODE_OVER_60.matches(60))
        assertFalse(TonightLength.UNDER_90.matches(0), "TMDB's 0 means unknown")
    }

    @Test
    fun `a title without a length is only under Any, sorts last for Shortest first, and is counted for the note`() {
        val filtered = TonightView.apply(all, TonightFilters(length = TonightLength.UNDER_120))
        assertFalse(filtered.items.any { it.title == "Mystery Film" })
        assertEquals(1, filtered.missingLength)
        assertEquals(5, filtered.total)

        val shortest = TonightView.apply(all, TonightFilters(sort = TonightSort.SHORTEST))
        assertEquals(listOf("Paddington", "Run Lola Run", "Groundhog Day", "Heat", "Mystery Film"), shortest.items.map { it.title })
        assertEquals(1, shortest.missingLength)

        assertEquals(0, TonightView.apply(all, TonightFilters(genre = Genre.COMEDY)).missingLength, "no note when the length doesn't matter")
        assertEquals(5, titles(TonightFilters.NONE).size)
    }

    @Test
    fun `the note only counts titles the other filters keep`() {
        val result = TonightView.apply(all, TonightFilters(length = TonightLength.UNDER_90, genre = Genre.THRILLER))
        assertEquals(listOf("Run Lola Run"), result.items.map { it.title })
        assertEquals(0, result.missingLength, "the unknown-length film is a comedy")
    }

    @Test
    fun `genre and year filter, alone and together`() {
        assertEquals(listOf("Paddington", "Groundhog Day", "Mystery Film"), titles(TonightFilters(genre = Genre.COMEDY)))
        assertEquals(listOf("Run Lola Run", "Groundhog Day", "Heat", "Mystery Film"), titles(TonightFilters(year = SearchYearFilter.Decade(BrowseDecade.Of(1990)))))
        assertEquals(listOf("Heat"), titles(TonightFilters(year = SearchYearFilter.Exact(1995))))
        assertEquals(listOf("Groundhog Day", "Mystery Film"), titles(TonightFilters(genre = Genre.COMEDY, year = SearchYearFilter.Decade(BrowseDecade.Of(1990)))))
        assertEquals(emptyList<String>(), titles(TonightFilters(year = SearchYearFilter.Decade(BrowseDecade.Earlier))))
        assertEquals(listOf("Groundhog Day"), titles(TonightFilters(length = TonightLength.UNDER_120, genre = Genre.COMEDY, year = SearchYearFilter.Exact(1993))))
    }

    @Test
    fun `each sort, with missing values last and the tab's order kept for ties`() {
        assertEquals(all.map { it.title }, titles(TonightFilters(sort = TonightSort.ADDED)))
        assertEquals(listOf("Heat", "Run Lola Run", "Groundhog Day", "Paddington", "Mystery Film"), titles(TonightFilters(sort = TonightSort.RATING)),
            "7.6 ties keep the newest-added first; no score last")
        assertEquals(listOf("Paddington", "Run Lola Run", "Heat", "Mystery Film", "Groundhog Day"), titles(TonightFilters(sort = TonightSort.NEWEST)),
            "a title with only a year counts from January 1st")
        assertEquals(listOf("Groundhog Day", "Mystery Film", "Heat", "Run Lola Run", "Paddington"), titles(TonightFilters(sort = TonightSort.OLDEST)))
        assertEquals(listOf("Groundhog Day", "Heat", "Mystery Film", "Paddington", "Run Lola Run"), titles(TonightFilters(sort = TonightSort.TITLE)))

        val noScore = item("Zero Votes", score = 0.0)
        assertEquals(listOf("Heat", "Zero Votes"), titles(TonightFilters(sort = TonightSort.RATING), listOf(noScore, epic)), "0 = no votes, last")
        val accent = item("Amélie", 122)
        assertEquals(listOf("Amélie", "Groundhog Day"), titles(TonightFilters(sort = TonightSort.TITLE), listOf(twoHours, accent)))
    }

    @Test
    fun `parameters parse leniently and a length only applies to its own type`() {
        val f = TonightFilters.parse(TonightParams(len = "under90", genre = "comedy", decade = "1990s", sort = "shortest"), MediaType.movie, today)
        assertEquals(TonightFilters(TonightLength.UNDER_90, Genre.COMEDY, SearchYearFilter.Decade(BrowseDecade.Of(1990)), TonightSort.SHORTEST), f)
        assertEquals(null, TonightFilters.parse(TonightParams(len = "under90"), MediaType.tvshow, today).length, "a movie length on TV is ignored")
        assertEquals(TonightLength.EPISODE_UNDER_30, TonightFilters.parse(TonightParams(len = "UNDER30"), MediaType.tvshow, today).length)
        assertEquals(Genre.ACTION_ADVENTURE, TonightFilters.parse(TonightParams(genre = "action"), MediaType.tvshow, today).genre)
        assertEquals(SearchYearFilter.Exact(1995), TonightFilters.parse(TonightParams(decade = "1990s", year = "1995"), MediaType.movie, today).year)
        assertEquals(TonightFilters.NONE, TonightFilters.parse(TonightParams(len = "forever", genre = "nope", year = "abc", sort = "weird"), MediaType.movie, today))
        assertEquals(TonightFilters.NONE, TonightFilters.parse(null, MediaType.movie, today))
    }

    @Test
    fun `the URL round-trips every filter and sort, and the default view writes nothing`() {
        assertEquals(emptyList<Pair<String, String>>(), TonightFilters.NONE.toParams())
        val types = MediaType.entries
        for (type in types) for (length in listOf(null) + TonightLength.forType(type)) for (sort in TonightSort.entries) {
            val f = TonightFilters(length, if (type == MediaType.movie) Genre.SCIENCE_FICTION else Genre.SCI_FI_FANTASY, SearchYearFilter.Exact(2001), sort)
            val p = f.toParams().toMap()
            val back = TonightFilters.parse(TonightParams(p["len"], p["genre"], p["decade"], p["year"], p["sort"]), type, today)
            assertEquals(f, back, "$type $p")
        }
        val decade = TonightFilters(year = SearchYearFilter.Decade(BrowseDecade.Earlier), sort = TonightSort.TITLE)
        assertEquals(listOf("decade" to "earlier", "sort" to "title"), decade.toParams())
        assertEquals(listOf("decade" to "earlier"), decade.filterParams(), "Surprise me gets the filters, not the sort")
    }

    @Test
    fun `switching Movies and TV keeps the year, the sort and a shared genre, and drops the length`() {
        val movieView = TonightFilters(TonightLength.UNDER_90, Genre.ACTION, SearchYearFilter.Exact(1999), TonightSort.RATING)
        assertEquals(TonightFilters(null, Genre.ACTION_ADVENTURE, SearchYearFilter.Exact(1999), TonightSort.RATING), movieView.forType(MediaType.tvshow))
        assertEquals(null, TonightFilters(genre = Genre.HORROR).forType(MediaType.tvshow).genre, "TV has no Horror")
        assertEquals(movieView, movieView.forType(MediaType.movie))
        assertTrue(movieView.active && movieView.filtering)
        assertTrue(TonightFilters(sort = TonightSort.TITLE).active)
        assertFalse(TonightFilters(sort = TonightSort.TITLE).filtering)
    }
}
