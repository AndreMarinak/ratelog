package org.ratelog.watchlist.tonight

import org.ratelog.Genre
import org.ratelog.MediaType
import org.ratelog.browse.BrowseGenres
import org.ratelog.search.SearchYearFilter
import java.time.LocalDate

/*
 * "What fits tonight" (fork, user 2026-12-06: filter and sort the Watchlist so it answers "what can I watch tonight?").
 * Length, Genre and Year filter the tab shown; Sort orders it. Everything comes from what is stored (runtime from the
 * title_extras cache, genres / year / TMDB score from the title rows): a filter change never calls TMDB.
 * docs/decisions/watchlist-and-seen.md "What fits tonight".
 */

/**
 * How long a title is. Movies by runtime, shows by episode length (TMDB's episode runtime, cached with the title).
 * "Under" includes the bound (a 90-minute film is "Under 90 min": runtimes are rounded), so the buckets never overlap:
 * Under 90 min ⊂ Under 2 hours, and 2 hours+ is everything longer than 120.
 */
enum class TonightLength(val param: String, val type: MediaType, val maxMinutes: Int?, val overMinutes: Int?) {
    UNDER_90("under90", MediaType.movie, 90, null),
    UNDER_120("under2h", MediaType.movie, 120, null),
    OVER_120("2h", MediaType.movie, null, 120),
    EPISODE_UNDER_30("under30", MediaType.tvshow, 30, null),
    EPISODE_UNDER_60("under1h", MediaType.tvshow, 60, null),
    EPISODE_OVER_60("1h", MediaType.tvshow, null, 60);

    val messageKey: String get() = "tonight.length.$param"

    /** A title without a stored length matches no length (it only shows under Any). */
    fun matches(minutes: Int?): Boolean {
        if (minutes == null || minutes <= 0) return false
        return (maxMinutes == null || minutes <= maxMinutes) && (overMinutes == null || minutes > overMinutes)
    }

    companion object {
        fun forType(type: MediaType): List<TonightLength> = entries.filter { it.type == type }

        /** The length for [type]; another type's length (a movie bucket on TV) is ignored. */
        fun parse(value: String?, type: MediaType): TonightLength? {
            val key = value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            return forType(type).find { it.param == key }
        }
    }
}

enum class TonightSort(val param: String) {
    /** The tab's own order, newest first: when it was added (To watch) or last changed (the other tabs). */
    ADDED("added"),
    SHORTEST("shortest"),
    RATING("rating"),
    NEWEST("newest"),
    OLDEST("oldest"),
    TITLE("title");

    companion object {
        val DEFAULT = ADDED

        fun parse(value: String?): TonightSort = when (value?.trim()?.lowercase()?.replace('-', '_')) {
            "shortest", "length", "runtime" -> SHORTEST
            "rating", "rated", "top" -> RATING
            "newest", "release_desc" -> NEWEST
            "oldest", "release_asc" -> OLDEST
            "title", "a_z", "az", "name" -> TITLE
            else -> ADDED
        }
    }
}

/** The raw URL parameters (`/watchlist?...&len=under90&genre=comedy&decade=1990s&sort=shortest`), bound by Spring. */
data class TonightParams(
    val len: String? = null,
    val genre: String? = null,
    val decade: String? = null,
    val year: String? = null,
    val sort: String? = null,
)

data class TonightFilters(
    val length: TonightLength? = null,
    val genre: Genre? = null,
    val year: SearchYearFilter = SearchYearFilter.AnyYear,
    val sort: TonightSort = TonightSort.DEFAULT,
) {
    /** A filter narrows the tab (the sort only orders it). */
    val filtering: Boolean get() = length != null || genre != null || year != SearchYearFilter.AnyYear

    /** Anything but the default view: shows the count line and Reset. */
    val active: Boolean get() = filtering || sort != TonightSort.DEFAULT

    /** The lengths matter here: they filter or order the view (and the "no length yet" note shows). */
    val usesLength: Boolean get() = length != null || sort == TonightSort.SHORTEST

    /** Canonical URL parameters, in a stable order; empty for the default view. */
    fun toParams(): List<Pair<String, String>> = buildList {
        length?.let { add("len" to it.param) }
        genre?.let { add("genre" to BrowseGenres.slug(it)) }
        year.param?.let { add(it) }
        if (sort != TonightSort.DEFAULT) add("sort" to sort.param)
    }

    /** Only the filters (no sort): what Surprise me draws from. */
    fun filterParams(): List<Pair<String, String>> = copy(sort = TonightSort.DEFAULT).toParams()

    /**
     * Switching Movies / TV keeps the year, the sort and a genre the other type has (Comedy, Drama; Action becomes
     * Action & Adventure, as on Discover), and drops the length: a movie's runtime and a show's episode length are
     * different scales.
     */
    fun forType(type: MediaType): TonightFilters =
        copy(length = length?.takeIf { it.type == type }, genre = genre?.let { BrowseGenres.equivalent(it, type) })

    companion object {
        val NONE = TonightFilters()

        fun parse(params: TonightParams?, type: MediaType, today: LocalDate): TonightFilters {
            if (params == null) return NONE
            return TonightFilters(
                length = TonightLength.parse(params.len, type),
                genre = params.genre?.takeIf { it.isNotBlank() }?.let { BrowseGenres.parse(it, type) },
                year = SearchYearFilter.parse(params.year, params.decade, today),
                sort = TonightSort.parse(params.sort),
            )
        }
    }
}
