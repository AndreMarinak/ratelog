package org.ratelog.customlist.official.browse

import org.ratelog.MediaType
import org.ratelog.customlist.browse.ListCardView
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.web.OfficialListOrigin
import org.ratelog.customlist.official.web.OfficialListsRowView
import org.ratelog.customlist.official.web.OfficialListsType
import org.ratelog.customlist.official.web.toOfficialCard

/** One tab of `/lists/official`: All (no [category]) or a category. Only tabs with lists are shown. */
data class OfficialTab(
    val category: OfficialCategory?,
    val href: String,
    val count: Int,
    val active: Boolean,
    /** The Saved tab (fork, 2026-12-07): the viewer's saved lists; [category] is null. */
    val saved: Boolean = false,
) {
    val labelKey: String get() = if (saved) "official.category.tab.saved" else category?.tabKey ?: "official.category.tab.all"

    /** For tests and the browser suite (`data-tab="series"`). */
    val key: String get() = if (saved) SAVED_KEY else category?.key ?: "all"

    companion object {
        /** `?category=saved`: not an [OfficialCategory] (nothing is stored), just the viewer's saved lists. */
        const val SAVED_KEY = "saved"
    }
}

/**
 * `/lists/official` (fork, categories 2026-12-06): tabs at the top (All · Best of all time · Genres · People · Series in
 * order · TV, empty ones hidden). **All** is one row per category like Home's rows, with the viewer's saved lists first
 * in their own "Saved" row; a **tab** is that category as a grid, saved lists first (as before the tabs).
 */
data class OfficialListsPageView(
    val tabs: List<OfficialTab>,
    /** Null = the All view. */
    val active: OfficialCategory?,
    /** All view: the viewer's saved lists (newest save first); null when there are none or on a tab. */
    val savedRow: OfficialListsRowView?,
    /** All view: one row per category with lists, in tab order. */
    val rows: List<OfficialListsRowView>,
    /** A tab: its lists as a grid (saved first). Empty on the All view. */
    val cards: List<ListCardView>,
    /** Every official list shown on the page (after the Movies / TV filter). */
    val total: Int,
    /** The Saved tab is open (user, 2026-12-07: the Saved row had no "More" like the category rows). */
    val savedActive: Boolean = false,
    /** All view as one grid (`?view=grid`, user 2026-12-07): [cards] holds every list, saved first; no rows. */
    val allGrid: Boolean = false,
    val type: MediaType? = null,
) {
    /** The All tab is open (rows or the grid): the Sections | Grid switch shows only here. */
    val isAll: Boolean get() = active == null && !savedActive

    /** All as one row per category (the default). */
    val showRows: Boolean get() = isAll && !allGrid

    val sectionsHref: String get() = href(null, type)
    val gridHref: String get() = href(null, type, grid = true)

    /** `data-active-tab`: all, saved or a category key. */
    val activeKey: String get() = if (savedActive) OfficialTab.SAVED_KEY else active?.key ?: "all"
    val isEmpty: Boolean get() = total == 0

    companion object {
        const val PATH = OfficialListsRowView.SEE_ALL_HREF

        /** A tab's URL; [type] (Discover's Movies / TV "See all") is kept on every tab. */
        fun href(category: OfficialCategory?, type: MediaType?, grid: Boolean = false): String {
            val params = listOfNotNull(
                category?.let { "category=${it.key}" },
                if (grid && category == null) "view=grid" else null,
                type?.let { "type=${OfficialListsType.param(it)}" },
            )
            return if (params.isEmpty()) PATH else PATH + "?" + params.joinToString("&")
        }

        /**
         * [lists] come from [GetOfficialListsHandler] (saved first, then most recently active). An unknown or empty
         * [requested] category shows All, since its tab isn't there.
         */
        fun of(
            lists: List<OfficialListProgress>,
            requested: OfficialCategory?,
            type: MediaType?,
            readOnly: Boolean = false,
            savedRequested: Boolean = false,
            gridRequested: Boolean = false,
        ): OfficialListsPageView =
            build(lists, requested, type, savedRequested && !readOnly, gridRequested).let { if (readOnly) it.readOnly().withOrigin(type) else it.withOrigin(type) }

        private fun build(
            lists: List<OfficialListProgress>,
            requested: OfficialCategory?,
            type: MediaType?,
            savedRequested: Boolean,
            gridRequested: Boolean = false,
        ): OfficialListsPageView {
            val byCategory = lists.groupBy { it.list.category ?: OfficialCategory.BEST }
            val saved = lists.filter { it.saved }
            val savedActive = savedRequested && saved.isNotEmpty()
            val active = requested?.takeIf { !savedActive && byCategory[it].orEmpty().isNotEmpty() }
            val tabs = listOf(OfficialTab(null, href(null, type), lists.size, active == null && !savedActive)) +
                listOfNotNull(
                    if (saved.isEmpty()) null else OfficialTab(null, savedHref(type), saved.size, savedActive, saved = true),
                ) +
                OfficialCategory.entries.mapNotNull { category ->
                    val count = byCategory[category]?.size ?: 0
                    if (count == 0) null else OfficialTab(category, href(category, type), count, category == active)
                }
            if (savedActive) {
                return OfficialListsPageView(
                    tabs = tabs,
                    active = null,
                    savedRow = null,
                    rows = emptyList(),
                    cards = saved.map { it.toCard() },
                    total = lists.size,
                    savedActive = true,
                    type = type,
                )
            }
            if (active != null) {
                return OfficialListsPageView(
                    tabs = tabs,
                    active = active,
                    savedRow = null,
                    rows = emptyList(),
                    cards = byCategory[active].orEmpty().map { it.toCard() },
                    total = lists.size,
                    type = type,
                )
            }
            if (gridRequested) {
                // One grid of every list, saved first (the handler's order), like a category tab.
                return OfficialListsPageView(
                    tabs = tabs,
                    active = null,
                    savedRow = null,
                    rows = emptyList(),
                    cards = lists.map { it.toCard() },
                    total = lists.size,
                    allGrid = true,
                    type = type,
                )
            }
            val rows = OfficialCategory.entries.mapNotNull { category ->
                // Saved lists have their own row above, so each category row keeps its usual order (most recently active).
                val inCategory = byCategory[category].orEmpty().sortedBy { it.baseOrder }
                OfficialListsRowView.of(
                    inCategory,
                    id = "official-${category.key}",
                    seeAllHref = href(category, type),
                    titleKey = category.titleKey,
                    seeAllInPlace = true,
                    savedFirst = false,
                )
            }
            return OfficialListsPageView(
                tabs = tabs,
                active = null,
                savedRow = OfficialListsRowView.of(
                    saved,
                    id = SAVED_ROW_ID,
                    seeAllHref = savedHref(type),
                    seeAllInPlace = true,
                    titleKey = "official.category.title.saved",
                    // Refreshed from the server after a save (official-lists.js), not reordered in place.
                    savedFirst = false,
                ),
                rows = rows,
                cards = emptyList(),
                total = lists.size,
                type = type,
            )
        }

        const val SAVED_ROW_ID = "official-saved"

        /** The Saved tab's URL; [type] is kept like on every tab. */
        fun savedHref(type: MediaType?): String =
            PATH + "?category=" + OfficialTab.SAVED_KEY + (type?.let { "&type=${OfficialListsType.param(it)}" } ?: "")

        /** Logged out (share links, 2026-12-06): plain cards, no "N/M seen", no Save toggles, no Saved row. */
        private fun OfficialListsPageView.readOnly(): OfficialListsPageView {
            fun ListCardView.plain() = copy(seenCount = null, saved = null)
            return copy(
                savedRow = null,
                rows = rows.map { row -> row.copy(cards = row.cards.map { it.plain() }) },
                cards = cards.map { it.plain() },
            )
        }

        /**
         * Signed in (fork, 2026-12-07): every card's link says it was opened from this page and tab
         * (`/list/7?from=official&cat=series`), so the list's "← Official lists" survives reloads and mode switches.
         * Signed out too (user, 2026-12-22: "on an official list if not logged in u can click the back button to all
         * official lists"): the read-only list page's back link goes to the same tab or grid.
         */
        private fun OfficialListsPageView.withOrigin(type: MediaType?): OfficialListsPageView {
            val query = OfficialListOrigin(category = active, saved = savedActive, grid = allGrid, type = type).query
            fun ListCardView.marked() = copy(openQuery = query)
            return copy(
                savedRow = savedRow?.let { row -> row.copy(cards = row.cards.map { it.marked() }) },
                rows = rows.map { row -> row.copy(cards = row.cards.map { it.marked() }) },
                cards = cards.map { it.marked() },
            )
        }

        private fun OfficialListProgress.toCard(): ListCardView = list.toOfficialCard(seen, saved = saved, baseOrder = baseOrder)
    }
}
