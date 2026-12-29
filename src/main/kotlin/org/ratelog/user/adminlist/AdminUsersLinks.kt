package org.ratelog.user.adminlist

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** One link in the page row; `number == null` is a gap ("..."). */
data class PagerItem(val number: Int?, val href: String?, val current: Boolean = false)

/**
 * Fork (2026-12-28): Admin > Users' URLs. The search text and page live in the query string (`?q=&page=`), so a reload,
 * the Back button and every form on the page (edit, delete, revoke tokens, picture) come back to the same place.
 * Page 1 and an empty search are left out, so the plain page is just `/admin/users`.
 */
object AdminUsersLinks {
    const val PATH = "/admin/users"

    /** `""`, or `?q=...&page=N` (form-encoded, so `+`, `&` and `{` survive the trip). */
    fun query(text: String?, page: Int?): String {
        val q = AdminUsersHandler.normalize(text)
        val parts = buildList {
            if (q.isNotEmpty()) add("q=" + URLEncoder.encode(q, StandardCharsets.UTF_8))
            if (page != null && page > 1) add("page=$page")
        }
        return if (parts.isEmpty()) "" else parts.joinToString("&", prefix = "?")
    }

    fun href(text: String?, page: Int?): String = PATH + query(text, page)

    /** Where a user action returns to; `page` is the raw request parameter (junk means page 1). */
    fun redirect(text: String?, page: String?): String = "redirect:" + href(text, page?.trim()?.toIntOrNull())

    /** First, last, and the pages next to [page], with gaps between: `1 ... 4 5 6 ... 12`. */
    fun pager(text: String, page: Int, pageCount: Int): List<PagerItem> {
        if (pageCount <= 1) return emptyList()
        val shown = (listOf(1, pageCount) + (page - 1..page + 1)).filter { it in 1..pageCount }.toSortedSet()
        val items = mutableListOf<PagerItem>()
        var previous = 0
        for (n in shown) {
            if (n - previous == 2) items += PagerItem(n - 1, href(text, n - 1))
            else if (n - previous > 2) items += PagerItem(null, null)
            items += PagerItem(n, href(text, n), current = n == page)
            previous = n
        }
        return items
    }
}
