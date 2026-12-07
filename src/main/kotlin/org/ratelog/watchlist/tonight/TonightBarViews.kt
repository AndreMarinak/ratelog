package org.ratelog.watchlist.tonight

import org.ratelog.Genre
import org.ratelog.MediaType
import org.ratelog.browse.BrowseGenres
import org.ratelog.browse.BrowseYear
import org.ratelog.browse.web.BarLink
import org.ratelog.browse.web.BarMenu
import org.ratelog.browse.web.BarSection
import org.ratelog.browse.web.BrowseBarViews
import org.ratelog.search.SearchYearFilter
import org.ratelog.watchlist.WatchStatus
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.stereotype.Component
import java.util.Locale

/** The Watchlist's filter bar (templates/watchlist.html, `fragments/browse-bar :: browseMenu` for each menu). */
data class TonightBarView(
    val menus: List<BarMenu>,
    /** "12 titles", or null in the default view (the tab's count already says it). */
    val countText: String?,
    /** Singular / plural patterns for watchlist.js, which updates the count when a tile leaves the tab. */
    val countOne: String,
    val countOther: String,
    /** Back to the tab and type with no filter and the default sort; null in the default view. */
    val resetHref: String?,
    /** "3 titles have no length stored yet, so they're left out." while the length matters; else null. */
    val note: String?,
)

/**
 * Builds the Length / Genre / Year / Sort menus of "What fits tonight" with Discover's menu model, so they look and
 * behave like Discover's bar (plain links that apply in place through view-swap.js, the same Year menu: decades, then
 * a decade's years). [href] writes a watchlist link for a filter state (it keeps the tab and type).
 */
@Component
class TonightBarViews(
    private val messages: MessageSource,
    private val browseBar: BrowseBarViews,
) {
    fun build(
        filters: TonightFilters,
        type: MediaType,
        status: WatchStatus,
        shown: Int,
        missingLength: Int,
        lookingUp: Int,
        locale: Locale = LocaleContextHolder.getLocale(),
        href: (TonightFilters) -> String,
    ): TonightBarView {
        val m = { key: String, args: Array<Any>? -> messages.getMessage(key, args, key, locale) ?: key }
        val menus = listOf(
            lengthMenu(filters, type, href) { m(it, null) },
            genreMenu(filters, type, href) { m(it, null) },
            yearMenu(filters, locale, href),
            sortMenu(filters, status, href) { m(it, null) },
        )
        val note = if (missingLength > 0 && filters.usesLength) {
            val key = (if (filters.length != null) "tonight.note.left.out" else "tonight.note.last") + (if (missingLength == 1) ".one" else "")
            m(key, arrayOf(missingLength.toString())) + (if (lookingUp > 0) " " + m("tonight.note.looking", null) else "")
        } else null
        return TonightBarView(
            menus = menus,
            countText = if (filters.active) countText(shown, m) else null,
            countOne = m("tonight.count.one", null),
            countOther = m("tonight.count", arrayOf("{0}")),
            resetHref = if (filters.active) href(TonightFilters.NONE) else null,
            note = note,
        )
    }

    private fun countText(shown: Int, m: (String, Array<Any>?) -> String) =
        if (shown == 1) m("tonight.count.one", null) else m("tonight.count", arrayOf(shown.toString()))

    private fun lengthMenu(f: TonightFilters, type: MediaType, href: (TonightFilters) -> String, m: (String) -> String) = BarMenu(
        id = "length",
        label = m("tonight.menu.length"),
        icon = "clock",
        value = f.length?.let { m(it.messageKey + ".short") },
        sections = listOf(
            BarSection(
                heading = m(if (type == MediaType.movie) "tonight.length.heading.movie" else "tonight.length.heading.tv"),
                links = listOf(BarLink(m("tonight.length.any"), href(f.copy(length = null)), active = f.length == null)) +
                    TonightLength.forType(type).map { l -> BarLink(m(l.messageKey), href(f.copy(length = l)), active = f.length == l) },
            ),
        ),
    )

    private fun genreMenu(f: TonightFilters, type: MediaType, href: (TonightFilters) -> String, m: (String) -> String): BarMenu {
        val genres = BrowseGenres.forType(type).sortedBy { m(genreKey(it)).lowercase() }
        return BarMenu(
            id = "genre",
            label = m("browse.menu.genre"),
            icon = "clapperboard",
            value = f.genre?.let { m(genreKey(it)) },
            sections = listOf(
                BarSection(
                    heading = null,
                    links = listOf(BarLink(m("browse.genre.any"), href(f.copy(genre = null)), active = f.genre == null)) +
                        genres.map { g -> BarLink(m(genreKey(g)), href(f.copy(genre = g)), active = f.genre == g) },
                    layout = "grid",
                ),
            ),
        )
    }

    /** Discover's and search's Year menu (This year, Last year, decades, then a decade's years), without Upcoming. */
    private fun yearMenu(f: TonightFilters, locale: Locale, href: (TonightFilters) -> String): BarMenu {
        val (decade, year) = when (val y = f.year) {
            SearchYearFilter.AnyYear -> null to null
            is SearchYearFilter.Exact -> null to BrowseYear.Of(y.year)
            is SearchYearFilter.Decade -> y.decade to null
        }
        return browseBar.yearMenu(decade, year, withUpcoming = false, locale = locale) { d, y ->
            href(f.copy(year = when (y) {
                is BrowseYear.Of -> SearchYearFilter.Exact(y.year)
                else -> d?.let { SearchYearFilter.Decade(it) } ?: SearchYearFilter.AnyYear
            }))
        }
    }

    private fun sortMenu(f: TonightFilters, status: WatchStatus, href: (TonightFilters) -> String, m: (String) -> String): BarMenu {
        fun label(s: TonightSort) = m(sortKey(s, status))
        return BarMenu(
            id = "sort",
            label = m("browse.menu.sort"),
            icon = "arrow-down-up",
            // The default order shows no value, like the other menus at their default (and keeps phones' pills short).
            value = if (f.sort == TonightSort.DEFAULT) null else m(sortKey(f.sort, status) + ".short"),
            sections = listOf(
                BarSection(
                    heading = null,
                    links = TonightSort.entries.map { s -> BarLink(label(s), href(f.copy(sort = s)), active = f.sort == s) },
                ),
            ),
        )
    }

    private fun genreKey(genre: Genre) = "genre.${genre.tmdbId}"

    /** To watch is ordered by when a title was added; the other tabs by when its status last changed. */
    private fun sortKey(sort: TonightSort, status: WatchStatus) =
        if (sort == TonightSort.ADDED && status != WatchStatus.WANT_TO_WATCH) "tonight.sort.recent" else "tonight.sort.${sort.param}"
}
