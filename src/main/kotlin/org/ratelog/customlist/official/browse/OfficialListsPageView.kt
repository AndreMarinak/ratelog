package org.ratelog.customlist.official.browse

import org.ratelog.MediaType
import org.ratelog.customlist.browse.ListCardView
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.web.OfficialListsRowView
import org.ratelog.customlist.official.web.OfficialListsType
import org.ratelog.customlist.official.web.toOfficialCard

/** One tab of `/lists/official`: All (no [category]) or a category. Only tabs with lists are shown. */
data class OfficialTab(
    val category: OfficialCategory?,
    val href: String,
    val count: Int,
    val active: Boolean,
) {
    val labelKey: String get() = category?.tabKey ?: "official.category.tab.all"

    /** For tests and the browser suite (`data-tab="series"`). */
    val key: String get() = category?.key ?: "all"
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
) {
    val isAll: Boolean get() = active == null
    val isEmpty: Boolean get() = total == 0

    companion object {
        const val PATH = OfficialListsRowView.SEE_ALL_HREF

        /** A tab's URL; [type] (Discover's Movies / TV "See all") is kept on every tab. */
        fun href(category: OfficialCategory?, type: MediaType?): String {
            val params = listOfNotNull(
                category?.let { "category=${it.key}" },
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
        ): OfficialListsPageView =
            build(lists, requested, type).let { if (readOnly) it.readOnly() else it }

        private fun build(lists: List<OfficialListProgress>, requested: OfficialCategory?, type: MediaType?): OfficialListsPageView {
            val byCategory = lists.groupBy { it.list.category ?: OfficialCategory.BEST }
            val active = requested?.takeIf { byCategory[it].orEmpty().isNotEmpty() }
            val tabs = listOf(OfficialTab(null, href(null, type), lists.size, active == null)) +
                OfficialCategory.entries.mapNotNull { category ->
                    val count = byCategory[category]?.size ?: 0
                    if (count == 0) null else OfficialTab(category, href(category, type), count, category == active)
                }
            if (active != null) {
                return OfficialListsPageView(
                    tabs = tabs,
                    active = active,
                    savedRow = null,
                    rows = emptyList(),
                    cards = byCategory[active].orEmpty().map { it.toCard() },
                    total = lists.size,
                )
            }
            val saved = lists.filter { it.saved }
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
                    seeAllHref = null,
                    titleKey = "official.category.title.saved",
                    // Refreshed from the server after a save (official-lists.js), not reordered in place.
                    savedFirst = false,
                ),
                rows = rows,
                cards = emptyList(),
                total = lists.size,
            )
        }

        const val SAVED_ROW_ID = "official-saved"

        /** Logged out (share links, 2026-12-06): plain cards, no "N/M seen", no Save toggles, no Saved row. */
        private fun OfficialListsPageView.readOnly(): OfficialListsPageView {
            fun ListCardView.plain() = copy(seenCount = null, saved = null)
            return copy(
                savedRow = null,
                rows = rows.map { row -> row.copy(cards = row.cards.map { it.plain() }) },
                cards = cards.map { it.plain() },
            )
        }

        private fun OfficialListProgress.toCard(): ListCardView = list.toOfficialCard(seen, saved = saved, baseOrder = baseOrder)
    }
}
