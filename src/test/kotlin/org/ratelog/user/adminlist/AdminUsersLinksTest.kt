package org.ratelog.user.adminlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Admin > Users' URLs keep the search and page, encoded so any typed text survives the trip. */
class AdminUsersLinksTest {

    @Test
    fun `the plain page has no query string`() {
        assertEquals("", AdminUsersLinks.query(null, null))
        assertEquals("", AdminUsersLinks.query("   ", 1))
        assertEquals("redirect:/admin/users", AdminUsersLinks.redirect(null, null))
    }

    @Test
    fun `search text is form-encoded and page 1 is left out`() {
        assertEquals("?q=ana+b%2Bc%26d%7B%7D", AdminUsersLinks.query(" ana b+c&d{} ", 1))
        assertEquals("/admin/users?q=ana&page=3", AdminUsersLinks.href("ana", 3))
        assertEquals("/admin/users?page=2", AdminUsersLinks.href("", 2))
    }

    @Test
    fun `an action returns to the same search and page, and junk pages mean page 1`() {
        assertEquals("redirect:/admin/users?q=teo&page=4", AdminUsersLinks.redirect("teo", "4"))
        assertEquals("redirect:/admin/users?q=teo", AdminUsersLinks.redirect("teo", "abc"))
        assertEquals("redirect:/admin/users", AdminUsersLinks.redirect(null, "-2"))
    }

    @Test
    fun `the page row shows first, last and neighbours with gaps`() {
        fun row(page: Int, count: Int) = AdminUsersLinks.pager("", page, count)
            .joinToString(" ") { item -> item.number?.let { if (item.current) "[$it]" else "$it" } ?: "…" }

        assertEquals("", row(1, 1))
        assertEquals("[1] 2 3", row(1, 3))
        assertEquals("1 … 4 [5] 6 … 12", row(5, 12))
        assertEquals("1 2 [3] 4 … 12", row(3, 12), "a gap of one page shows the page instead")
        assertEquals("1 … 11 [12]", row(12, 12))
        assertEquals("/admin/users?q=x&page=2", AdminUsersLinks.pager("x", 1, 2)[1].href)
        assertEquals("/admin/users?q=x", AdminUsersLinks.pager("x", 2, 2)[0].href)
    }
}
