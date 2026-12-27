package org.ratelog.search.suggest

import org.ratelog.annotations.CurrentUser
import org.ratelog.tmdb.LazyTmdbRow
import org.ratelog.user.User
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody
import java.time.Duration

/** The dropdown's answer: `busy` = nothing new right now (TMDB busy or failing), keep what is shown. */
data class SearchSuggestionsResponse(
    val items: List<SearchSuggestion>,
    val busy: Boolean = false,
)

/**
 * `GET /search/suggest?q=`: live suggestions for the header search (`static/live-search.js`), JSON, signed-in session
 * only (like the header search itself). A [LazyTmdbRow]: its TMDB calls take a slot from the account's lazy-row pool, so
 * a burst of typing never leaves a page or the full search waiting. Never fails: TMDB busy or down answers
 * `{"items": [], "busy": true}` quickly (not cached by the browser), and the dropdown keeps its current rows.
 * Not the old `GET /api/search` (40 rows with overviews, no people, a busy TMDB waits 5 s and shows the error page).
 */
@Controller
class SearchSuggestionsController(
    private val handler: GetSearchSuggestionsHandler,
) {
    @LazyTmdbRow
    @GetMapping("/search/suggest", produces = [MediaType.APPLICATION_JSON_VALUE])
    @ResponseBody
    fun suggest(
        @CurrentUser user: User?,
        @RequestParam("q", required = false) query: String?,
    ): ResponseEntity<SearchSuggestionsResponse> {
        val userId = user?.id ?: return answer(SearchSuggestionsResponse(emptyList()))
        if (query.isNullOrBlank()) return answer(SearchSuggestionsResponse(emptyList()))
        return handler.handle(GetSearchSuggestions(query, userId, user.metadataLang)).fold(
            { busy(SearchSuggestionsResponse(emptyList(), busy = true)) },
            { answer(SearchSuggestionsResponse(it)) },
        )
    }

    private fun answer(body: SearchSuggestionsResponse): ResponseEntity<SearchSuggestionsResponse> =
        ResponseEntity.ok().cacheControl(CacheControl.maxAge(BROWSER_CACHE).cachePrivate()).body(body)

    private fun busy(body: SearchSuggestionsResponse): ResponseEntity<SearchSuggestionsResponse> =
        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body)

    companion object {
        /** The browser may reuse an answer this long (backspacing over letters already typed costs no request). */
        val BROWSER_CACHE: Duration = Duration.ofMinutes(5)
    }
}
