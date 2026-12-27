package org.ratelog.search.suggest

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import org.ratelog.Lang
import org.ratelog.browse.TtlCache
import org.ratelog.person.PersonParsing
import org.ratelog.person.PersonSummary
import org.ratelog.person.TmdbPersonClient
import org.ratelog.search.SearchHandler
import org.ratelog.search.SearchQuery
import org.ratelog.search.SearchResultItem
import org.ratelog.tmdb.TmdbBusyException
import org.ratelog.tmdb.TmdbRateLimiter
import org.ratelog.user.User
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One row of the header search's live dropdown. `type` is `movie`, `tv` or `person`. */
data class SearchSuggestion(
    val type: String,
    val id: Int,
    val title: String,
    val year: Int?,
    /** A small poster (w92) or photo (w185) on image.tmdb.org, or null. */
    val image: String?,
    /** People: up to two best-known titles. */
    val detail: String?,
    val href: String,
)

data class GetSearchSuggestions(val query: String, val userId: User.Id, val lang: Lang)

sealed interface SearchSuggestionsError {
    /** TMDB's budget (or this account's share) is in use right now: try again on the next keystroke. */
    data object Busy : SearchSuggestionsError

    /** TMDB failed (down, key missing): the dropdown keeps what it shows. */
    data object Unavailable : SearchSuggestionsError
}

/**
 * Fork (2026-12-27, user: "I'd imagine we can't have a thing that shows search results as I type letters right?" ...
 * "wouldn't we hit our limits?"): the header search's live suggestions, the top [LIMIT] titles and people of the full
 * search (the same [SearchHandler] and [TmdbPersonClient.search] the results page uses).
 *
 * Kept cheap on purpose (docs/decisions/home-and-discover.md "Live search while typing"):
 * - queries under [MIN_LENGTH] characters never reach TMDB; longer ones are cut to [MAX_LENGTH];
 * - a finished answer is cached for [CACHE_TTL] by its normalized text and language, so the same letters typed again (by
 *   anyone) make no TMDB call; partial answers (people search failed) are not cached;
 * - every TMDB call runs inside [TmdbRateLimiter.quickly]: a busy budget answers [SearchSuggestionsError.Busy] within
 *   ~250 ms instead of the usual 5 s wait, and the dropdown keeps its current rows.
 * The browser side (300 ms pause, cancelled stale requests) is in `static/live-search.js`.
 */
@Service
class GetSearchSuggestionsHandler(
    private val searchHandler: SearchHandler,
    private val personClient: TmdbPersonClient,
    private val clock: Clock,
    private val executor: Executor,
) {
    @Autowired
    constructor(searchHandler: SearchHandler, personClient: TmdbPersonClient) :
        this(searchHandler, personClient, Clock.systemUTC(), Executors.newVirtualThreadPerTaskExecutor())

    private val logger = LoggerFactory.getLogger(GetSearchSuggestionsHandler::class.java)
    private val cache = TtlCache<String, List<SearchSuggestion>>(CACHE_TTL, CACHE_ENTRIES, clock)

    fun handle(query: GetSearchSuggestions): Either<SearchSuggestionsError, List<SearchSuggestion>> {
        val text = clean(query.query) ?: return emptyList<SearchSuggestion>().right()
        val key = "${PersonParsing.normalize(text)}|${query.lang.name}"
        if (key.startsWith("|")) return emptyList<SearchSuggestion>().right()
        cache.get(key)?.let { return it.right() }

        // People run beside the titles on a worker thread (no account slot, like the results page's People row), with the
        // results page's limit so pressing Enter afterwards finds them in TmdbPersonClient's cache.
        val people = CompletableFuture.supplyAsync({
            TmdbRateLimiter.quickly { personClient.search(text, query.lang) }
        }, executor)
        val searched = try {
            TmdbRateLimiter.quickly {
                searchHandler.handle(SearchQuery(query = text, userId = query.userId, lang = query.lang, mediaType = null))
            }
        } catch (e: TmdbBusyException) {
            people.cancel(true)
            return SearchSuggestionsError.Busy.left()
        } catch (e: Exception) {
            // Never log e.message: TMDB errors can carry the request URL (and its api_key).
            people.cancel(true)
            logger.warn("Search suggestions failed: {}", e.javaClass.simpleName)
            return SearchSuggestionsError.Unavailable.left()
        }
        val titles = searched.getOrNull() ?: run {
            people.cancel(true)
            return SearchSuggestionsError.Unavailable.left()
        }

        val found = try {
            people.get(PEOPLE_WAIT_MS, TimeUnit.MILLISECONDS).getOrNull()
        } catch (e: Exception) {
            people.cancel(true)
            null
        }
        val result = merge(text, titles.items, found.orEmpty())
        if (found != null) cache.put(key, result)
        return result.right()
    }

    /** The trimmed query with its spaces collapsed, at most [MAX_LENGTH] long; null when shorter than [MIN_LENGTH]. */
    private fun clean(raw: String): String? {
        val text = raw.trim().replace(Regex("\\s+"), " ").take(MAX_LENGTH).trim()
        return text.takeIf { it.length >= MIN_LENGTH }
    }

    /**
     * Titles in the search's own order, with up to [PEOPLE_LIMIT] people: first when the best one's name is what was
     * typed (or starts with it, for two words or more: "tom han"), else after the titles. [LIMIT] rows in all.
     */
    private fun merge(text: String, titles: List<SearchResultItem>, people: List<PersonSummary>): List<SearchSuggestion> {
        val wanted = PersonParsing.normalize(text)
        val peopleRows = people.take(PEOPLE_LIMIT).map(::person)
        val titleRows = titles.distinctBy { it.type to it.tmdbId }.take(LIMIT - peopleRows.size).map(::title)
        val top = people.firstOrNull()?.let { PersonParsing.normalize(it.name) }
        val peopleFirst = top != null && (top == wanted || (wanted.contains(' ') && top.startsWith(wanted)))
        return if (peopleFirst) peopleRows + titleRows else titleRows + peopleRows
    }

    private fun title(item: SearchResultItem): SearchSuggestion {
        val tv = item.type != "movie"
        return SearchSuggestion(
            type = if (tv) "tv" else "movie",
            id = item.tmdbId,
            title = item.title,
            year = item.year,
            image = item.posterPath?.takeIf { it.isNotBlank() }?.let { "$IMAGE_BASE/w92$it" },
            detail = null,
            href = if (tv) "/tv/${item.tmdbId}" else "/movie/${item.tmdbId}",
        )
    }

    private fun person(person: PersonSummary) = SearchSuggestion(
        type = "person",
        id = person.id,
        title = person.name,
        year = null,
        image = person.profilePath?.let { "$IMAGE_BASE/w185$it" },
        detail = person.knownFor.take(2).takeIf { it.isNotEmpty() }?.joinToString(", "),
        href = "/person/${person.id}",
    )

    companion object {
        const val MIN_LENGTH = 2
        const val MAX_LENGTH = 100
        const val LIMIT = 8
        const val PEOPLE_LIMIT = 2
        const val CACHE_ENTRIES = 1000
        val CACHE_TTL: Duration = Duration.ofMinutes(30)

        /** How long the titles' answer waits for the people search that started beside it. */
        private const val PEOPLE_WAIT_MS = 1500L
        private const val IMAGE_BASE = "https://image.tmdb.org/t/p"
    }
}
