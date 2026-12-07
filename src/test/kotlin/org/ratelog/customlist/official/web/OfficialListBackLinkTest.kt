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
