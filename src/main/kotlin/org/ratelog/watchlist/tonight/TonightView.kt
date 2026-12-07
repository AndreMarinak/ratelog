package org.ratelog.watchlist.tonight

import org.ratelog.search.SearchYearFilter
import org.ratelog.watchlist.getwatchlist.WatchlistItem
import java.text.Collator
import java.time.LocalDate
import java.util.Locale

/** A tab after "What fits tonight": the titles left, in order, and what the count line and the note say. */
data class TonightResult(
    val items: List<WatchlistItem>,
    /** Titles on the tab before any filter. */
    val total: Int,
    /**
     * Titles that pass the genre and year filters but have no stored length, counted only while the length matters
     * ([TonightFilters.usesLength]): left out by a length filter, listed last by Shortest first.
     */
    val missingLength: Int,
)

object TonightView {

    /** Filters [items] (one tab, in its own order: newest first) and sorts them. A sort keeps that order for ties. */
    fun apply(items: List<WatchlistItem>, filters: TonightFilters, locale: Locale = Locale.ENGLISH): TonightResult {
        val byGenreAndYear = items.filter { item ->
            (filters.genre == null || filters.genre in item.genres) && yearMatches(filters.year, item.year)
        }
        val missing = if (filters.usesLength) byGenreAndYear.count { it.runtimeMinutes == null } else 0
        val kept = filters.length?.let { length -> byGenreAndYear.filter { length.matches(it.runtimeMinutes) } } ?: byGenreAndYear
        return TonightResult(sort(kept, filters.sort, locale), items.size, missing)
    }

    fun yearMatches(filter: SearchYearFilter, year: Int?): Boolean = when (filter) {
        SearchYearFilter.AnyYear -> true
        is SearchYearFilter.Exact -> year == filter.year
        is SearchYearFilter.Decade -> filter.contains(year)
    }

    /** Titles missing the sort's value (no length, no TMDB score, no date) always go last, in the tab's order. */
    fun sort(items: List<WatchlistItem>, sort: TonightSort, locale: Locale = Locale.ENGLISH): List<WatchlistItem> = when (sort) {
        TonightSort.ADDED -> items
        TonightSort.SHORTEST -> items.sortedWith(compareBy(nullsLast()) { it.runtimeMinutes })
        TonightSort.RATING -> items.sortedWith(compareBy(nullsLast(reverseOrder())) { score(it) })
        TonightSort.NEWEST -> items.sortedWith(compareBy(nullsLast(reverseOrder())) { released(it) })
        TonightSort.OLDEST -> items.sortedWith(compareBy(nullsLast()) { released(it) })
        TonightSort.TITLE -> {
            val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
            items.sortedWith { a, b -> collator.compare(a.title, b.title) }
        }
    }

    /** TMDB's average; 0 means "no votes yet", not a bad score. */
    private fun score(item: WatchlistItem): Double? = item.tmdbScore?.takeIf { it > 0.0 }

    /** The release date (a show's first air date), else January 1st of its year. */
    private fun released(item: WatchlistItem): LocalDate? = item.releaseDate ?: item.year?.let { LocalDate.of(it, 1, 1) }
}
