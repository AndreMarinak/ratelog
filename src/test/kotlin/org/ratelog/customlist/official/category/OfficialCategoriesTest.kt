package org.ratelog.customlist.official.category

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.MediaType
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.browse.ListsPageController
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.OfficialListsFixture
import org.ratelog.customlist.official.browse.OfficialListsPageController
import org.ratelog.customlist.official.browse.OfficialListsPageView
import org.ratelog.customlist.official.mark.SetListOfficial
import org.ratelog.customlist.official.mark.SetListOfficialController
import org.ratelog.customlist.official.web.DiscoverOfficialListsAdvice
import org.ratelog.customlist.official.web.OfficialListsRowView
import org.ratelog.customlist.saved.set.SetListSaved
import org.ratelog.customlist.saved.set.SetListSavedHandler
import org.ratelog.user.User
import org.springframework.ui.ExtendedModelMap
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import org.thymeleaf.context.ILazyContextVariable

/** Official list categories (2026-12-06): stored or derived, the /lists/official tabs, the Lists tab and Discover rows. */
class OfficialCategoriesTest {

    private val f = OfficialListsFixture()
    private var clock = 10_000L

    private fun official(name: String, titles: Int = 2): CustomList =
        f.list(f.admin, name, isPublic = true, titles = titles, createdAt = clock++).also { f.markOfficial(it) }

    private fun save(user: User, list: CustomList) =
        SetListSavedHandler(f.lists, f.official, f.saved, f.clock).handle(SetListSaved(list.id!!, user.id!!, saved = true))

    private fun seed(): Map<String, CustomList> = listOf(
        "AFI 100", "IMDb Top 250", "Top 30 Horror Movies", "Best Christmas Movies - Top 30", "Best Tom Hanks Movies - Top 25",
        "Star Wars Movies in Order", "Harry Potter & Wizarding World Movies in Order", "Best TV Shows of All Time",
    ).associateWith { official(it) }

    // --- Stored and derived ---

    @Test
    fun `a newly marked list lands in the category its name suggests, an admin can move it, and un-marking forgets it`() {
        val list = official("Star Wars Movies in Order")
        assertEquals(OfficialCategory.SERIES, f.summaries.findOfficial().single().category)
        assertNull(f.official.storedCategory(list.id!!), "derived, not stored")

        val change = f.setCategory.handle(SetOfficialCategory(list.id!!, f.admin.id!!, OfficialCategory.BEST)).getOrNull()!!
        assertEquals(OfficialCategory.BEST, change.category)
        assertTrue(change.picked)
        assertEquals(OfficialCategory.BEST, f.summaries.findOfficial().single().category)

        f.setCategory.handle(SetOfficialCategory(list.id!!, f.admin.id!!, null))
        assertEquals(OfficialCategory.SERIES, f.summaries.findOfficial().single().category, "auto: the name decides again")

        f.setCategory.handle(SetOfficialCategory(list.id!!, f.admin.id!!, OfficialCategory.TV))
        f.setOfficial.handle(SetListOfficial(list.id!!, f.admin.id!!, official = false))
        f.setOfficial.handle(SetListOfficial(list.id!!, f.admin.id!!, official = true))
        assertNull(f.official.storedCategory(list.id!!), "a re-marked list starts from its name")
    }

    @Test
    fun `marking with a category stores it, and marking again doesn't change it`() {
        val list = f.list(f.admin, "AFI 100", isPublic = true)
        f.setOfficial.handle(SetListOfficial(list.id!!, f.admin.id!!, official = true, category = OfficialCategory.GENRES))
        assertEquals(OfficialCategory.GENRES, f.official.storedCategory(list.id!!))

        f.setOfficial.handle(SetListOfficial(list.id!!, f.admin.id!!, official = true, category = OfficialCategory.TV))
        assertEquals(OfficialCategory.GENRES, f.official.storedCategory(list.id!!))
    }

    @Test
    fun `only admins pick categories, and only for official lists`() {
        val list = f.list(f.admin, "AFI 100", isPublic = true)
        assertEquals(SetOfficialCategoryError.NotOfficial, f.setCategory.handle(SetOfficialCategory(list.id!!, f.admin.id!!, OfficialCategory.BEST)).leftOrNull())
        f.markOfficial(list)
        assertEquals(SetOfficialCategoryError.NotAdmin, f.setCategory.handle(SetOfficialCategory(list.id!!, f.andre.id!!, OfficialCategory.TV)).leftOrNull())
        assertEquals(SetOfficialCategoryError.ListNotFound, f.setCategory.handle(SetOfficialCategory(CustomList.Id(9999), f.admin.id!!, OfficialCategory.TV)).leftOrNull())
        assertNull(f.official.storedCategory(list.id!!))
    }

    // --- Web: the mark form and the Category… dialog ---

    @Test
    fun `the Make official dialog's category and the Category dialog save, with a flash naming the tab`() {
        val list = f.list(f.admin, "Best Disney Movies", isPublic = true)
        val redirect = RedirectAttributesModelMap()
        assertEquals("redirect:/list/${list.id!!.value}", SetListOfficialController(f.setOfficial).setOfficial(list.id!!.value, true, "people", f.admin, redirect))
        assertEquals(OfficialCategory.PEOPLE, f.official.storedCategory(list.id!!))

        val controller = SetOfficialCategoryController(f.setCategory)
        val saved = RedirectAttributesModelMap()
        controller.setCategory(list.id!!.value, "series", f.admin, saved)
        assertEquals("list.official.category.saved.series", saved.flashAttributes["success"])
        assertEquals(OfficialCategory.SERIES, f.official.storedCategory(list.id!!))

        val refused = RedirectAttributesModelMap()
        controller.setCategory(list.id!!.value, "tv", f.andre, refused)
        assertEquals("list.official.error.forbidden", refused.flashAttributes["error"])
        val unknown = RedirectAttributesModelMap()
        controller.setCategory(list.id!!.value, "westerns", f.admin, unknown)
        assertEquals("list.official.category.error.unknown", unknown.flashAttributes["error"])
        assertEquals(OfficialCategory.SERIES, f.official.storedCategory(list.id!!))
    }

    // --- /lists/official ---

    private fun page(user: User = f.andre, category: String? = null, type: String? = null): OfficialListsPageView {
        val model = ExtendedModelMap()
        assertEquals("lists-official", OfficialListsPageController(f.getOfficial).officialLists(user, type, category, model))
        return model["officialPage"] as OfficialListsPageView
    }

    @Test
    fun `All shows one row per category in tab order, empty categories have no tab`() {
        seed()
        val all = page()

        assertTrue(all.isAll)
        assertEquals(listOf("all", "best", "genres", "people", "series", "tv"), all.tabs.map { it.key })
        assertEquals(listOf(8, 2, 2, 1, 2, 1), all.tabs.map { it.count })
        assertEquals(listOf("/lists/official", "/lists/official?category=best"), all.tabs.take(2).map { it.href })
        assertTrue(all.tabs.first().active)
        assertEquals(listOf("official-best", "official-genres", "official-people", "official-series", "official-tv"), all.rows.map { it.id })
        assertEquals(listOf("official.category.title.best", "official.category.title.genres"), all.rows.take(2).map { it.titleKey })
        assertEquals("/lists/official?category=series", all.rows[3].seeAllHref)
        assertTrue(all.rows.all { it.seeAllInPlace && !it.savedFirst })
        assertEquals(setOf("Star Wars Movies in Order", "Harry Potter & Wizarding World Movies in Order"), all.rows[3].cards.map { it.name }.toSet())
        assertNull(all.savedRow, "nothing saved, no Saved row")

        f.official.unmark(f.summaries.findOfficial().first { it.name == "Best Tom Hanks Movies - Top 25" }.id)
        assertEquals(listOf("all", "best", "genres", "series", "tv"), page().tabs.map { it.key }, "People has no lists left")
    }

    @Test
    fun `saved lists lead All in their own row, category rows keep their usual order`() {
        val lists = seed()
        save(f.andre, lists.getValue("Star Wars Movies in Order"))
        f.clock.advance(java.time.Duration.ofSeconds(1))
        save(f.andre, lists.getValue("AFI 100"))

        val all = page()

        val saved = all.savedRow!!
        assertEquals("official-saved", saved.id)
        assertEquals("official.category.title.saved", saved.titleKey)
        assertEquals("/lists/official?category=saved", saved.seeAllHref, "the Saved row has More like the others (2026-12-07)")
        assertEquals(listOf("AFI 100", "Star Wars Movies in Order"), saved.cards.map { it.name }, "newest save first")
        assertEquals(listOf("IMDb Top 250", "AFI 100"), all.rows.first().cards.map { it.name }, "most recently active first")
        assertEquals(true, all.rows.first().cards.last().saved, "the toggle still reads Saved")
    }

    @Test
    fun `a tab is its category as a grid, saved first, and keeps the Movies or TV filter`() {
        val lists = seed()
        save(f.andre, lists.getValue("Star Wars Movies in Order"))

        val series = page(category = "series")
        assertEquals(OfficialCategory.SERIES, series.active)
        assertFalse(series.isAll)
        assertTrue(series.rows.isEmpty())
        assertEquals(listOf("Star Wars Movies in Order", "Harry Potter & Wizarding World Movies in Order"), series.cards.map { it.name })
        assertTrue(series.tabs.single { it.key == "series" }.active)

        val movies = page(category = "series", type = "movie")
        assertEquals("/lists/official?category=tv&type=movie", movies.tabs.single { it.key == "tv" }.href)
        assertEquals("/lists/official?type=movie", movies.tabs.first().href)

        assertTrue(page(category = "westerns").isAll, "an unknown category shows All")
    }

    @Test
    fun `an empty category's link falls back to All`() {
        official("AFI 100")
        val view = page(category = "people")
        assertTrue(view.isAll)
        assertEquals(listOf("all", "best"), view.tabs.map { it.key })
    }

    // --- Lists tab and Discover ---

    @Test
    fun `the Lists tab row leaves out series and links to their tab`() {
        seed()
        val model = ExtendedModelMap()
        ListsPageController(f.listsPage, f.p.handler).listsPage(f.andre, null, model)

        val row = model["officialLists"] as OfficialListsRowView
        assertFalse(row.cards.any { it.name.endsWith("in Order") })
        assertEquals(6, row.cards.size)
        assertEquals(8, row.total, "See all opens every official list")
        assertEquals("/lists/official?category=series", row.seriesLink!!.href)
        assertEquals(2, row.seriesLink!!.count)
    }

    @Test
    fun `with only series lists the Lists tab row shows them under the series heading`() {
        official("Star Wars Movies in Order")
        val model = ExtendedModelMap()
        ListsPageController(f.listsPage, f.p.handler).listsPage(f.andre, null, model)

        val row = model["officialLists"] as OfficialListsRowView
        assertEquals(OfficialCategory.SERIES.titleKey, row.titleKey)
        assertNull(row.seriesLink)
    }

    private fun discover(type: String?): Pair<OfficialListsRowView?, OfficialListsRowView?> {
        val model = ExtendedModelMap()
        DiscoverOfficialListsAdvice(f.getOfficial).addOfficialListsRow(f.andre, type, model)
        val official = (model[DiscoverOfficialListsAdvice.MODEL_KEY] as ILazyContextVariable<*>).value as OfficialListsRowView?
        val series = (model[DiscoverOfficialListsAdvice.SERIES_MODEL_KEY] as ILazyContextVariable<*>).value as OfficialListsRowView?
        return official to series
    }

    @Test
    fun `Discover's Official row leaves out series, which get their own row with the same Movies or TV filter`() {
        val lists = seed()
        val tvSeries = official("MCU Chronological Order - Films + Series", titles = 0)
        f.p.add(tvSeries, f.p.show("Loki"))
        save(f.andre, lists.getValue("Harry Potter & Wizarding World Movies in Order"))

        val (official, series) = discover(null)
        assertFalse(official!!.cards.any { it.name.contains("Order") })
        assertEquals(8, official.total, "See all opens every official movie list")
        assertEquals("discover-series-lists", series!!.id)
        assertEquals("discover.series.lists.movie", series.titleKey)
        assertEquals("/lists/official?category=series&type=movie", series.seeAllHref)
        assertEquals(listOf("Harry Potter & Wizarding World Movies in Order", "Star Wars Movies in Order"), series.cards.map { it.name }, "saved first")

        val (tvOfficial, tvSeriesRow) = discover("tv")
        assertNull(tvOfficial, "no headline list has a show")
        assertEquals(listOf("MCU Chronological Order - Films + Series"), tvSeriesRow!!.cards.map { it.name })
        assertEquals("discover.series.lists.tv", tvSeriesRow.titleKey)
        assertEquals(MediaType.tvshow, org.ratelog.customlist.official.web.OfficialListsType.discoverMode("tv"))
    }

    @Test
    fun `the Saved tab shows every saved list as a grid, and only appears when something is saved`() {
        val lists = seed()
        assertEquals(listOf("all", "best", "genres", "people", "series", "tv").filter { k -> page().tabs.any { it.key == k } },
            page().tabs.map { it.key }, "no Saved tab with nothing saved")
        save(f.andre, lists.getValue("Star Wars Movies in Order"))
        f.clock.advance(java.time.Duration.ofSeconds(1))
        save(f.andre, lists.getValue("AFI 100"))

        val tab = page(category = "saved")
        assertEquals("saved", tab.activeKey)
        assertEquals(false, tab.isAll)
        assertEquals(listOf("AFI 100", "Star Wars Movies in Order"), tab.cards.map { it.name }, "newest save first")
        assertEquals("saved", tab.tabs[1].key)
        assertEquals(true, tab.tabs[1].active)
        assertEquals(2, tab.tabs[1].count)
        assertEquals("all", page().activeKey)
    }
}
