package org.ratelog.search.suggest

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.ratelog.Lang
import org.ratelog.person.PersonLookupError
import org.ratelog.person.PersonSummary
import org.ratelog.person.TmdbPersonClient
import org.ratelog.search.SearchHandler
import org.ratelog.tmdb.TmdbBusyException
import org.ratelog.tmdb.TmdbClient
import org.ratelog.tmdb.TmdbMovieResponse
import org.ratelog.tmdb.TmdbTvShowResponse
import org.ratelog.user.User
import java.util.concurrent.Executor

class GetSearchSuggestionsHandlerTest {

    private val tmdbClient: TmdbClient = mock()
    private val personClient: TmdbPersonClient = mock()
    private val handler = GetSearchSuggestionsHandler(SearchHandler(tmdbClient), personClient, Executor { it.run() })

    private fun movies(vararg titles: String) = titles.mapIndexed { i, t ->
        TmdbMovieResponse(100 + i, t, originalTitle = t, releaseDate = "199${i}-01-01", posterPath = "/m$i.jpg")
    }

    private fun shows(vararg titles: String) = titles.mapIndexed { i, t ->
        TmdbTvShowResponse(200 + i, t, originalName = t, firstAirDate = "200${i}-01-01", posterPath = null)
    }

    private fun person(id: Int, name: String) = PersonSummary(id, name, "/p$id.jpg", "Acting", listOf("Big", "Cast Away", "Splash"), 50.0)

    private fun stub(movies: List<TmdbMovieResponse>, shows: List<TmdbTvShowResponse>, people: List<PersonSummary> = emptyList()) {
        whenever(tmdbClient.searchMovies(any(), any(), any<Int>())).thenReturn((movies to 1).right())
        whenever(tmdbClient.searchTvShows(any(), any(), any<Int>())).thenReturn((shows to 1).right())
        whenever(personClient.search(any(), any(), any())).thenReturn(people.right())
    }

    private fun ask(q: String) = handler.handle(GetSearchSuggestions(q, User.Id(1), Lang.en))

    @Test
    fun `under two characters never reaches TMDB`() {
        stub(movies("Alien"), shows())

        assertEquals(emptyList<SearchSuggestion>(), ask(" a ").getOrNull())
        assertEquals(emptyList<SearchSuggestion>(), ask("").getOrNull())

        verify(tmdbClient, never()).searchMovies(any(), any(), any<Int>())
        verify(personClient, never()).search(any(), any(), any())
    }

    @Test
    fun `titles in the search's order, with posters, years and title page links, at most eight`() {
        stub(movies("Alien", "Aliens", "Alien 3", "Alien Resurrection", "Alien Romulus"), shows("Alien Nation", "Alien Worlds", "Resident Alien", "Alien Earth"))

        val rows = ask("alien").getOrNull()!!

        assertEquals(GetSearchSuggestionsHandler.LIMIT, rows.size)
        assertEquals(listOf("Alien", "Alien Nation", "Aliens"), rows.take(3).map { it.title })
        assertEquals("/movie/100", rows[0].href)
        assertEquals("https://image.tmdb.org/t/p/w92/m0.jpg", rows[0].image)
        assertEquals(1990, rows[0].year)
        assertEquals("tv", rows[1].type)
        assertEquals("/tv/200", rows[1].href)
        assertEquals(null, rows[1].image)
    }

    @Test
    fun `titles named what was typed come before unrelated ones, otherwise the search's order stays`() {
        stub(movies("Inception", "Bikini Inception", "Inception: The Cobol Job"), shows("The Cruise", "Inception"))

        val rows = ask("inception").getOrNull()!!

        assertEquals(
            listOf("Inception" to "movie", "Inception" to "tv", "Inception: The Cobol Job" to "movie", "Bikini Inception" to "movie", "The Cruise" to "tv"),
            rows.map { it.title to it.type },
        )
    }

    @Test
    fun `no server-side cache - the same query again asks again (the browser remembers answers instead)`() {
        stub(movies("Heat"), shows("Heat Wave"), listOf(person(1, "Heather Graham")))

        val first = ask("heat").getOrNull()
        val second = ask("  HEAT ").getOrNull()

        assertEquals(first, second)
        verify(tmdbClient, times(2)).searchMovies(any(), any(), any<Int>())
    }

    @Test
    fun `a busy TMDB budget answers Busy at once, and the next try asks again`() {
        whenever(tmdbClient.searchMovies(any(), any(), any<Int>())).thenThrow(TmdbBusyException())
        whenever(personClient.search(any(), any(), any())).thenReturn(emptyList<PersonSummary>().right())

        val started = System.nanoTime()
        assertEquals(SearchSuggestionsError.Busy, ask("dune").leftOrNull())
        assertTrue((System.nanoTime() - started) / 1_000_000 < 1000)

        stub(movies("Dune"), shows())
        assertEquals(listOf("Dune"), ask("dune").getOrNull()!!.map { it.title })
    }

    @Test
    fun `a failed people search still shows the titles`() {
        stub(movies("Big"), shows())
        whenever(personClient.search(any(), any(), any())).thenReturn(PersonLookupError.Failed("TmdbBusyException").left())

        assertEquals(listOf("Big"), ask("big").getOrNull()!!.map { it.title })
    }

    @Test
    fun `people go first when the best one's name is what was typed, else after the titles`() {
        stub(movies("Tom Hanks: The Documentary"), shows(), listOf(person(31, "Tom Hanks"), person(32, "Tom Hardy")))

        val named = ask("tom han").getOrNull()!!
        assertEquals(listOf("Tom Hanks", "Tom Hardy", "Tom Hanks: The Documentary"), named.map { it.title })
        assertEquals("person", named[0].type)
        assertEquals("/person/31", named[0].href)
        assertEquals("https://image.tmdb.org/t/p/w185/p31.jpg", named[0].image)
        assertEquals("Big, Cast Away", named[0].detail)

        val other = ask("tom").getOrNull()!!
        assertEquals("Tom Hanks: The Documentary", other[0].title)
    }
}
