package org.ratelog.customlist.share

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListItem
import org.ratelog.customlist.getlistdetail.ListDetail
import org.ratelog.customlist.getlistdetail.ListDetailItem
import org.ratelog.customlist.official.web.ListOfficialView
import org.ratelog.test.InMemoryListShareLinkRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemorySharedListRepository.Companion.movie
import org.ratelog.test.InMemorySharedListRepository.Companion.show
import org.ratelog.user.User
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.ui.ExtendedModelMap
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.servlet.ModelAndView
import java.util.Locale

/** The share rule, the logged-out list page's model, the link preview meta and the signed-in Share button. */
class ShareLinksTest {

    private val messages = ResourceBundleMessageSource().apply {
        setBasenames("messages")
        setDefaultEncoding("UTF-8")
        setFallbackToSystemLocale(false)
    }
    private val meta = ShareMetaFactory(messages)
    private val lists = InMemorySharedListRepository()
    private val page = SharedListPage(lists, meta)

    @BeforeEach
    fun setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
        // Behind Railway's proxy the forwarded headers have already made the request the public https one.
        val request = MockHttpServletRequest("GET", "/list/1").apply { scheme = "https"; serverName = "ratelog.example"; serverPort = 443 }
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
    }

    @AfterEach
    fun tearDown() {
        RequestContextHolder.resetRequestAttributes()
        LocaleContextHolder.resetLocaleContext()
    }

    // --- The rule ---

    @Test
    fun `only official, public lists are shareable`() {
        fun facts(isPublic: Boolean, isOfficial: Boolean) = ListShareFacts(CustomList.Id(1), isPublic, isOfficial)

        assertTrue(ListSharePolicy.isShareable(facts(isPublic = true, isOfficial = true)))
        assertFalse(ListSharePolicy.isShareable(facts(isPublic = false, isOfficial = true)), "a hidden official list")
        assertFalse(ListSharePolicy.isShareable(facts(isPublic = true, isOfficial = false)), "an ordinary public list")
        assertFalse(ListSharePolicy.isShareable(facts(isPublic = false, isOfficial = false)), "a private list")
        assertFalse(ListSharePolicy.isShareable(null), "no such list")
    }

    @Test
    fun `the security rule reads the same facts and refuses odd ids`() {
        lists.put(1)
        lists.put(2, isPublic = false)
        val access = SharedListAccess(lists)

        assertTrue(access.isShareable("1"))
        assertFalse(access.isShareable("2"))
        assertFalse(access.isShareable("3"))
        assertFalse(access.isShareable("abc"))
        assertFalse(access.isShareable("-1"))
        assertFalse(access.isShareable(null))
    }

    // --- The logged-out list page ---

    @Test
    fun `shared views name titles in the owner's language for visitors and in the viewer's when signed in`() {
        // Fork (2026-12-07): list pages and share views showed original titles; stored translations only, no TMDB call.
        lists.put(8, "World cinema", items = listOf(movie(129, "Le Voyage de Chihiro")), ownerLang = org.ratelog.Lang.fr)
        val target = org.ratelog.customlist.share.link.ShareLinkTarget(CustomList.Id(8), "tok", User.Id(1), "andre")

        page.render(CustomList.Id(8), ExtendedModelMap())
        assertEquals(org.ratelog.Lang.fr, lists.lastLang, "official page, signed out: the owner's language")
        page.renderLink(target, signedIn = false, ExtendedModelMap())
        assertEquals(org.ratelog.Lang.fr, lists.lastLang, "secret link, signed out: the owner's language")
        page.renderLink(target, signedIn = true, ExtendedModelMap(), viewerLang = org.ratelog.Lang.de)
        assertEquals(org.ratelog.Lang.de, lists.lastLang, "secret link, signed in: the viewer's language")
    }

    @Test
    fun `a shareable list renders read-only from stored data, ranked, with every title going to the login page`() {
        lists.put(7, "Star Wars Movies in Order", items = listOf(movie(11, "Star Wars", 1977), movie(1891, "The Empire Strikes Back", 1980, poster = null)))
        val model = ExtendedModelMap()

        assertEquals("list-shared", page.render(CustomList.Id(7), model))

        val view = model["sharedList"] as SharedListView
        assertEquals("Star Wars Movies in Order", view.name)
        assertEquals("2 movies", view.countText)
        assertEquals("/login?next=%2Flist%2F7", view.loginHref)
        assertEquals(listOf(1, 2), view.items.map { it.rank })
        assertEquals("https://image.tmdb.org/t/p/w342/p11.jpg", view.items[0].posterUrl)
        assertEquals("https://image.tmdb.org/t/p/w500/p11.jpg", view.items[0].posterUrl2x)
        assertNull(view.items[1].posterUrl, "no poster: the initial instead")
        assertEquals("T", view.items[1].initial)
        // Nothing about anyone: the page's whole model is the list and its preview.
        assertEquals(setOf("sharedList", "shareMeta"), model.keys)
    }

    @Test
    fun `signed out, an official list goes back to Official lists, to the tab it was opened from`() {
        lists.put(7, items = listOf(movie(11, "Star Wars", 1977)))
        fun back(origin: org.ratelog.customlist.official.web.OfficialListOrigin?): String? =
            ExtendedModelMap().also { page.render(CustomList.Id(7), it, origin) }.let { (it["sharedList"] as SharedListView).back?.href }
        fun from(cat: String?, type: String? = null) = org.ratelog.customlist.official.web.OfficialListOrigin.of("official", cat, type)

        assertEquals("/lists/official", back(null), "opened from elsewhere: All")
        assertEquals("/lists/official?category=series", back(from("series")))
        assertEquals("/lists/official?view=grid", back(from("grid")))
        assertEquals("/lists/official?type=tv", back(from(null, "tv")))
        assertEquals("/lists/official", back(from("saved")), "no Saved tab signed out")
        assertEquals("/lists/official", back(from("<script>")), "unknown values are dropped")

        lists.put(8, isOfficial = false, items = listOf(movie(11, "Star Wars", 1977)))
        val notOfficial = ExtendedModelMap()
        page.render(CustomList.Id(8), notOfficial, from("series"))
        assertNull((notOfficial["sharedList"] as? SharedListView)?.back, "only official lists")
    }

    @Test
    fun `an unnumbered list has no ranks`() {
        lists.put(8, numbered = false, items = listOf(movie(1, "A"), show(2, "B")))
        val model = ExtendedModelMap()
        page.render(CustomList.Id(8), model)

        val view = model["sharedList"] as SharedListView
        assertEquals(listOf(null, null), view.items.map { it.rank })
        assertEquals("2 titles", view.countText)
    }

    @Test
    fun `a list that isn't shareable goes to the login page`() {
        lists.put(1, isPublic = false)
        lists.put(2, isOfficial = false)

        listOf(1L, 2L, 3L).forEach { id ->
            val model = ExtendedModelMap()
            assertEquals("redirect:/login", page.render(CustomList.Id(id), model), "list $id")
            assertTrue(model.isEmpty(), "nothing about list $id")
        }
    }

    // --- Link preview ---

    @Test
    fun `the preview meta has absolute URLs and a versioned image`() {
        lists.put(7, "IMDb Top 250", items = (1..30).map { movie(it, "M$it") })
        val model = ExtendedModelMap()
        page.render(CustomList.Id(7), model)

        val share = model["shareMeta"] as ShareMeta
        assertEquals("IMDb Top 250", share.title)
        assertEquals("30 movies · Ratelog", share.description)
        assertEquals("https://ratelog.example/list/7", share.url)
        assertTrue(share.imageUrl.startsWith("https://ratelog.example/list/7/preview.png?v="), share.imageUrl)
        assertEquals("Ratelog", share.siteName)
        assertEquals(1200, share.imageWidth)
        assertEquals(630, share.imageHeight)
    }

    @Test
    fun `the image version follows what the image shows`() {
        val items = listOf(movie(1, "A"), movie(2, "B"))
        val base = SharedListPage.previewVersion("List", items)

        assertEquals(base, SharedListPage.previewVersion("List", items.map { it.copy(title = "Renamed title") }), "titles aren't drawn")
        assertNotEquals(base, SharedListPage.previewVersion("List 2", items))
        assertNotEquals(base, SharedListPage.previewVersion("List", items + movie(3, "C")))
        assertNotEquals(base, SharedListPage.previewVersion("List", items.reversed()))
    }

    @Test
    fun `count texts`() {
        assertEquals("1 movie", meta.countText(1, 0))
        assertEquals("12 TV shows", meta.countText(0, 12))
        assertEquals("1 TV show", meta.countText(0, 1))
        assertEquals("40 titles", meta.countText(30, 10))
        assertEquals("No titles", meta.countText(0, 0))
    }

    @Test
    fun `the official page's preview`() {
        val share = meta.forOfficialPage(21, "abc")

        assertEquals("Official lists", share.title)
        assertEquals("21 curated lists · Ratelog", share.description)
        assertEquals("https://ratelog.example/lists/official", share.url)
        assertEquals("https://ratelog.example/lists/official/preview.png?v=abc", share.imageUrl)
    }

    // --- /lists/official logged out ---

    @Test
    fun `logged out, the official page is read-only, shareable, and Log in comes back to the tab`() {
        val f = org.ratelog.customlist.official.OfficialListsFixture()
        val afi = f.list(f.admin, "AFI 100", isPublic = true, titles = 3)
        val series = f.list(f.admin, "Star Wars Movies in Order", isPublic = true, titles = 2)
        val hidden = f.list(f.admin, "Hidden Gems", isPublic = false)
        listOf(afi, series, hidden).forEach { f.markOfficial(it) }
        f.saved.save(f.andre.id!!, afi.id!!, 1)
        val controller = org.ratelog.customlist.official.browse.OfficialListsPageController(f.getOfficial, meta)

        val model = ExtendedModelMap()
        assertEquals("lists-official", controller.officialLists(null, null, "series", model))

        val view = model["officialPage"] as org.ratelog.customlist.official.browse.OfficialListsPageView
        assertEquals(listOf("Star Wars Movies in Order"), view.cards.map { it.name })
        assertTrue(view.cards.all { it.seenCount == null && it.saved == null }, "nothing about anyone")
        assertEquals(true, model["signedOut"])
        assertEquals("/login?next=%2Flists%2Fofficial%3Fcategory%3Dseries", model["officialLoginHref"])
        val share = model["shareMeta"] as ShareMeta
        assertEquals("2 curated lists · Ratelog", share.description, "the hidden one isn't counted")
        assertEquals("https://ratelog.example/lists/official", share.url)

        val all = ExtendedModelMap()
        controller.officialLists(null, null, null, all)
        val allView = all["officialPage"] as org.ratelog.customlist.official.browse.OfficialListsPageView
        assertNull(allView.savedRow, "no Saved row logged out")
        assertTrue(allView.rows.flatMap { it.cards }.all { it.seenCount == null && it.saved == null })

        val signedIn = ExtendedModelMap()
        controller.officialLists(f.andre, null, null, signedIn)
        assertEquals(false, signedIn["signedOut"])
        assertNull(signedIn["officialLoginHref"])
        assertTrue(signedIn["shareMeta"] is ShareMeta, "Share is there signed in too")
        val signedInView = signedIn["officialPage"] as org.ratelog.customlist.official.browse.OfficialListsPageView
        assertEquals(listOf("AFI 100"), signedInView.savedRow!!.cards.map { it.name })
    }

    // --- Signed in: the Share button on the list page ---

    private fun detail(isPublic: Boolean) = ListDetail(
        CustomList.Id(5), User.Id(1), "AFI 100", isPublic, 0,
        listOf(
            ListDetailItem(CustomListItem.Id(2), 20, 20, "movie", 1, "Second", "/b.jpg", 2001, null, false),
            ListDetailItem(CustomListItem.Id(1), 10, 10, "movie", 0, "First", "/a.jpg", 2000, null, false),
        ),
    )

    private fun postHandle(list: ListDetail, official: Boolean, view: String = "list-detail"): ModelAndView {
        val mav = ModelAndView(view).apply {
            addObject("list", list)
            addObject("listOfficial", ListOfficialView(official = official, canToggle = false, toggleHref = "/list/5/official"))
        }
        ListShareInterceptor(meta, InMemoryListShareLinkRepository()).postHandle(MockHttpServletRequest(), MockHttpServletResponse(), Any(), mav)
        return mav
    }

    @Test
    fun `signed in, a shareable list gets the Share button and the preview tags, in list order`() {
        val mav = postHandle(detail(isPublic = true), official = true)

        val share = mav.model["listShare"] as ShareMeta
        assertEquals(share, mav.model["shareMeta"])
        assertEquals("https://ratelog.example/list/5", share.url)
        assertEquals("2 movies · Ratelog", share.description)
        val inOrder = listOf(movie(10, "First", 2000, "/a.jpg"), movie(20, "Second", 2001, "/b.jpg"))
        assertTrue(share.imageUrl.endsWith("?v=" + SharedListPage.previewVersion("AFI 100", inOrder)), "the version of the list's own order")
    }

    @Test
    fun `no Share button on a hidden official list, an ordinary list or another page`() {
        listOf(
            postHandle(detail(isPublic = false), official = true),
            postHandle(detail(isPublic = true), official = false),
            postHandle(detail(isPublic = true), official = true, view = "list-shared"),
        ).forEach { mav ->
            assertNull(mav.model["listShare"])
            assertNull(mav.model["shareMeta"])
        }
    }
}
