package org.ratelog.search.suggest

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.ratelog.test.UserFactory
import org.ratelog.tmdb.LazyTmdbRow

class SearchSuggestionsControllerTest {

    private val handler: GetSearchSuggestionsHandler = mock()
    private val controller = SearchSuggestionsController(handler)
    private val user = UserFactory.aUser(id = 5)
    private val row = SearchSuggestion("movie", 1, "Heat", 1995, null, null, "/movie/1")

    @Test
    fun `signed out gets no suggestions and no search`() {
        val response = controller.suggest(null, "heat")

        assertEquals(emptyList<SearchSuggestion>(), response.body!!.items)
        verify(handler, never()).handle(any())
    }

    @Test
    fun `a blank query gets no suggestions and no search`() {
        assertEquals(emptyList<SearchSuggestion>(), controller.suggest(user, "  ").body!!.items)
        verify(handler, never()).handle(any())
    }

    @Test
    fun `suggestions come back as JSON the browser may reuse for a while`() {
        whenever(handler.handle(any())).thenReturn(listOf(row).right())

        val response = controller.suggest(user, "heat")

        assertEquals(listOf(row), response.body!!.items)
        assertFalse(response.body!!.busy)
        assertTrue(response.headers.cacheControl!!.contains("max-age"))
    }

    @Test
    fun `busy answers at once with busy, never cached`() {
        whenever(handler.handle(any())).thenReturn(SearchSuggestionsError.Busy.left())

        val response = controller.suggest(user, "heat")

        assertTrue(response.body!!.busy)
        assertEquals(emptyList<SearchSuggestion>(), response.body!!.items)
        assertEquals("no-store", response.headers.cacheControl)
    }

    @Test
    fun `its TMDB calls use the lazy-row slots, never a page's`() {
        val method = SearchSuggestionsController::class.java.methods.first { it.name == "suggest" }
        assertTrue(method.isAnnotationPresent(LazyTmdbRow::class.java))
    }
}
