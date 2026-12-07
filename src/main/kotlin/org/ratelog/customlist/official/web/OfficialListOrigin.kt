package org.ratelog.customlist.official.web

import org.ratelog.MediaType
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.browse.OfficialListsPageView
import org.ratelog.customlist.official.browse.OfficialTab
import org.ratelog.customlist.progress.web.ListBackLink
import org.ratelog.watchlist.seen.BackPath
import org.springframework.web.util.UriComponentsBuilder

/**
 * Where an official list was opened from, kept in its URL (fork, 2026-12-07): `/list/7?from=official&cat=series&ctype=tv`.
 * The Official lists page puts it on its cards; the list page keeps it on its own links (`static/list-origin.js`) and
 * redirects ([OfficialOriginRedirectInterceptor]), so "← Official lists" survives tick-off mode, Done, Edit order, an
 * admin's rename and a reload, and goes back to the same tab. Before, only the `Referer` said so, and it was gone after
 * the first reload or mode switch. Names of their own (`cat`, `ctype`) so they never meet the list page's `show`,
 * `mark`, `sort` or a form's `category` / `type`.
 */
data class OfficialListOrigin(
    /** The tab: a category, or null for All. */
    val category: OfficialCategory? = null,
    /** The Saved tab. */
    val saved: Boolean = false,
    /** The All tab as one grid (`?view=grid`): `cat=grid`. */
    val grid: Boolean = false,
    /** Discover's Movies / TV subset (`/lists/official?type=tv`). */
    val type: MediaType? = null,
) {
    /** `from=official&cat=series&ctype=tv`: what a card on the Official lists page adds to the list's URL. */
    val query: String
        get() = listOfNotNull(
            "$FROM=$OFFICIAL",
            when {
                saved -> "$CAT=${OfficialTab.SAVED_KEY}"
                category != null -> "$CAT=${category.key}"
                grid -> "$CAT=$GRID"
                else -> null
            },
            type?.let { "$TYPE=${OfficialListsType.param(it)}" },
        ).joinToString("&")

    /** The Official lists page and tab this list was opened from. */
    val pageHref: String
        get() = if (saved) OfficialListsPageView.savedHref(type) else OfficialListsPageView.href(category, type, grid = grid)

    val backLink: ListBackLink get() = ListBackLink(pageHref, "list.back.official", null)

    companion object {
        const val FROM = "from"
        const val OFFICIAL = "official"
        const val CAT = "cat"
        const val TYPE = "ctype"
        const val GRID = "grid"
        val PARAMS = listOf(FROM, CAT, TYPE)

        /** From the list page's own parameters; null unless `from=official`. Unknown values are dropped, never echoed. */
        fun of(from: String?, cat: String?, type: String?): OfficialListOrigin? {
            if (from?.trim() != OFFICIAL) return null
            val key = cat?.trim()?.lowercase()
            val saved = key == OfficialTab.SAVED_KEY
            val grid = key == GRID
            return OfficialListOrigin(
                category = if (saved || grid) null else OfficialCategory.parse(cat),
                saved = saved,
                grid = grid,
                type = OfficialListsType.parse(type),
            )
        }

        /** From a same-app URL (a `Referer`, a redirect target): its `from` / `cat` / `ctype`, else null. */
        fun ofUrl(url: String?): OfficialListOrigin? {
            val params = runCatching { UriComponentsBuilder.fromUriString(url ?: return null).build().queryParams }.getOrNull() ?: return null
            return of(params.getFirst(FROM), params.getFirst(CAT), params.getFirst(TYPE))
        }

        /** The same-app path of [referer] when it is `/list/{listId}` (any query), else null. */
        fun sameListPath(referer: String?, listId: String): String? {
            val path = BackPath.local(referer, keepFragment = false) ?: return null
            return path.takeIf { it.substringBefore('?') == "/list/$listId" }
        }

        /** [target] (`/list/7?reorder=1#order-item-3`) with the origin's parameters added before the fragment. */
        fun addTo(target: String, origin: OfficialListOrigin): String {
            val hash = target.indexOf('#').takeIf { it >= 0 }
            val base = if (hash == null) target else target.substring(0, hash)
            val fragment = if (hash == null) "" else target.substring(hash)
            if (ofUrl(base) != null) return target
            val sep = if (base.contains('?')) (if (base.endsWith('?') || base.endsWith('&')) "" else "&") else "?"
            return base + sep + origin.query + fragment
        }
    }
}
