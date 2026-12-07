package org.ratelog.customlist.official.web

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class OfficialListBackLinkTest {
    @Test
    fun `opened from the Official lists page, the back link goes back to that page and tab`() {
        val tab = OfficialListBackLinkInterceptor.fromOfficialPage("https://ratelog.example/lists/official?category=series")!!
        assertEquals("/lists/official?category=series", tab.href)
        assertEquals("list.back.official", tab.labelKey)
        assertEquals("/lists/official", OfficialListBackLinkInterceptor.fromOfficialPage("https://ratelog.example/lists/official")!!.href)
    }

    @Test
    fun `any other or foreign Referer keeps the usual link`() {
        assertNull(OfficialListBackLinkInterceptor.fromOfficialPage(null))
        assertNull(OfficialListBackLinkInterceptor.fromOfficialPage("https://ratelog.example/lists"))
        assertNull(OfficialListBackLinkInterceptor.fromOfficialPage("https://ratelog.example/lists/official-ish"))
        assertNull(OfficialListBackLinkInterceptor.fromOfficialPage("https://ratelog.example/discover"))
        // Only the path is ever kept, so even a foreign Referer can't send the link off the site.
        assertEquals("/lists/official", OfficialListBackLinkInterceptor.fromOfficialPage("https://evil.example/lists/official")!!.href)
    }
}

/** The origin kept in an official list's URL (fork, 2026-12-07): reloads and mode switches keep "← Official lists". */
class OfficialListOriginTest {
    private fun request(uri: String, query: Map<String, String> = emptyMap(), referer: String? = null) =
        org.springframework.mock.web.MockHttpServletRequest("GET", uri).apply {
            query.forEach { (k, v) -> addParameter(k, v) }
            referer?.let { addHeader("Referer", it) }
        }

    @Test
    fun `the card query names the tab and the Movies or TV subset`() {
        assertEquals("from=official", OfficialListOrigin().query)
        assertEquals("from=official&cat=series&ctype=tv",
            OfficialListOrigin(org.ratelog.customlist.official.OfficialCategory.SERIES, type = org.ratelog.MediaType.tvshow).query)
        assertEquals("from=official&cat=saved", OfficialListOrigin(saved = true).query)
        assertEquals("from=official&cat=grid", OfficialListOrigin(grid = true).query)
    }

    @Test
    fun `the list's own URL gives the back link to the same tab, on any reload or mode`() {
        val back = OfficialListBackLinkInterceptor.backLink(request("/list/7", mapOf("from" to "official", "cat" to "series", "mark" to "1")))!!
        assertEquals("/lists/official?category=series", back.href)
        assertEquals("list.back.official", back.labelKey)
        assertEquals("/lists/official?category=saved&type=tv",
            OfficialListBackLinkInterceptor.backLink(request("/list/7", mapOf("from" to "official", "cat" to "saved", "ctype" to "tv")))!!.href)
        assertEquals("/lists/official",
            OfficialListBackLinkInterceptor.backLink(request("/list/7", mapOf("from" to "official", "cat" to "<script>")))!!.href,
            "an unknown tab is dropped, never echoed")
        assertEquals("/lists/official?view=grid&type=movie",
            OfficialListBackLinkInterceptor.backLink(request("/list/7", mapOf("from" to "official", "cat" to "grid", "ctype" to "movie")))!!.href,
            "opened from the All grid: back to the grid (user, 2026-12-07)")
    }

    @Test
    fun `a link that lost the parameter still counts when the list's own page with the origin led here`() {
        val back = OfficialListBackLinkInterceptor.backLink(request("/list/7", mapOf("mark" to "1"),
            referer = "https://ratelog.example/list/7?from=official&cat=tv"))!!
        assertEquals("/lists/official?category=tv", back.href)
        assertNull(OfficialListBackLinkInterceptor.backLink(request("/list/7", referer = "https://ratelog.example/list/8?from=official")),
            "another list's page doesn't count")
        assertNull(OfficialListBackLinkInterceptor.backLink(request("/list/7", referer = "https://ratelog.example/lists")))
        assertNull(OfficialListBackLinkInterceptor.backLink(request("/list/7", mapOf("from" to "profile"))))
    }

    @Test
    fun `redirects back to the list keep the origin, before any fragment`() {
        val origin = OfficialListOrigin(org.ratelog.customlist.official.OfficialCategory.GENRES)
        assertEquals("/list/7?from=official&cat=genres", OfficialListOrigin.addTo("/list/7", origin))
        assertEquals("/list/7?reorder=1&from=official&cat=genres#order-item-3", OfficialListOrigin.addTo("/list/7?reorder=1#order-item-3", origin))
        assertEquals("/list/7?from=official&cat=tv", OfficialListOrigin.addTo("/list/7?from=official&cat=tv", origin), "already there: unchanged")
    }

    @Test
    fun `the redirect interceptor only touches redirects to the same list, from a page that had the origin`() {
        val interceptor = OfficialOriginRedirectInterceptor()
        fun post(uri: String, view: String, referer: String?, params: Map<String, String> = emptyMap()): String {
            val req = org.springframework.mock.web.MockHttpServletRequest("POST", uri).apply {
                referer?.let { addHeader("Referer", it) }
                params.forEach { (k, v) -> addParameter(k, v) }
            }
            val mav = org.springframework.web.servlet.ModelAndView(view)
            interceptor.postHandle(req, org.springframework.mock.web.MockHttpServletResponse(), Any(), mav)
            return mav.viewName!!
        }
        val fromOfficial = "https://ratelog.example/list/7?from=official&cat=series"
        assertEquals("redirect:/list/7?from=official&cat=series", post("/list/7/update", "redirect:/list/7", fromOfficial))
        assertEquals("redirect:/list/7?mark=1&from=official&cat=series", post("/list/7/progress/mark-all", "redirect:/list/7?mark=1", fromOfficial))
        assertEquals("redirect:/list/7?reorder=1&from=official&cat=series#order-item-3",
            post("/list/7/item/3/move", "redirect:/list/7?reorder=1#order-item-3", fromOfficial))
        assertEquals("redirect:/list/7?from=official", post("/list/7/official", "redirect:/list/7", null, mapOf("from" to "official")))
        assertEquals("redirect:/lists", post("/list/7/delete", "redirect:/lists", fromOfficial), "leaving the list: unchanged")
        assertEquals("redirect:/list/7", post("/list/7/update", "redirect:/list/7", "https://ratelog.example/list/7"), "opened elsewhere")
        assertEquals("redirect:/list/7", post("/list/7/update", "redirect:/list/7", "https://ratelog.example/list/9?from=official"))
        assertEquals("list-detail", post("/list/7/update", "list-detail", fromOfficial))
    }
}
