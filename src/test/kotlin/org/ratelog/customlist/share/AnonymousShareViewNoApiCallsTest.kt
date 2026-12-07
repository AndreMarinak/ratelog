package org.ratelog.customlist.share

import jakarta.servlet.Filter
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.ratelog.MediaType
import org.ratelog.SecurityConfig
import org.ratelog.TmdbId
import org.ratelog.WebConfig
import org.ratelog.backnav.BackNavNames
import org.ratelog.backnav.web.BackNavWebConfig
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.ListSummary
import org.ratelog.customlist.ListSummaryRepository
import org.ratelog.customlist.getlistdetail.GetListDetailController
import org.ratelog.customlist.getlistdetail.GetListDetailHandler
import org.ratelog.customlist.official.browse.GetOfficialListsHandler
import org.ratelog.customlist.official.browse.OfficialListsPageController
import org.ratelog.customlist.official.web.ListOfficialModelAdvice
import org.ratelog.customlist.official.web.OfficialListsWebConfig
import org.ratelog.customlist.order.ListOptionsRepository
import org.ratelog.customlist.order.web.ListOrderWebConfig
import org.ratelog.customlist.progress.GetListProgressHandler
import org.ratelog.customlist.progress.ListProgressRepository
import org.ratelog.customlist.progress.web.ListProgressModelAdvice
import org.ratelog.customlist.saved.web.ListSavedModelAdvice
import org.ratelog.extras.mdblist.MdbListClient
import org.ratelog.security.RateLimitConfig
import org.ratelog.system.FeatureFlagsAdvice
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.test.InMemoryGeneralConfigRepository
import org.ratelog.test.InMemoryOfficialListRepository
import org.ratelog.test.InMemorySavedListRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemorySharedListRepository.Companion.movie
import org.ratelog.test.InMemorySharedListRepository.Companion.show
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.tile.TileMarksAdvice
import org.ratelog.tile.TileMarksRepository
import org.ratelog.tmdb.TmdbClient
import org.ratelog.user.User
import org.ratelog.user.UserDetailsService
import org.ratelog.user.UserRepository
import org.ratelog.watchlist.seen.TitleReleaseRepository
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.MessageSource
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect
import org.thymeleaf.spring6.SpringTemplateEngine
import org.thymeleaf.spring6.view.ThymeleafViewResolver
import org.thymeleaf.templatemode.TemplateMode
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver
import java.util.Locale

/**
 * User, 2026-12-06: a logged-out visitor's list view must not use API quota ("picture/title stuff can load like I'm
 * scrolling the list"; tapping a movie asks for a login). A visitor opens an official list, its preview image and
 * /lists/official, then taps titles, through the real security chain, controllers, model advices, interceptors and
 * templates of those pages, with TmdbClient and MdbListClient as mocks: neither is ever called, nor the signed-in
 * handlers (list detail, progress), and the preview's posters come from stored paths, once.
 */
@SpringJUnitWebConfig(AnonymousShareViewNoApiCallsTest.Config::class)
class AnonymousShareViewNoApiCallsTest {

    @Configuration
    @EnableWebMvc
    @Import(
        WebConfig::class, SecurityConfig::class, RateLimitConfig::class,
        ListShareWebConfig::class, OfficialListsWebConfig::class, ListOrderWebConfig::class, BackNavWebConfig::class,
        FeatureFlagsAdvice::class,
    )
    class Config {
        // --- The API clients: mocks that must stay untouched ---
        @Bean fun tmdbClient(): TmdbClient = mock()
        @Bean fun mdbListClient(): MdbListClient = mock()

        // --- What a signed-in view would use: mocks that must stay untouched too ---
        @Bean fun listDetailHandler(): GetListDetailHandler = mock()
        @Bean fun listProgressHandler(): GetListProgressHandler = mock()

        // --- Security ---
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun generalConfigRepository(): GeneralConfigRepository = InMemoryGeneralConfigRepository()
        @Bean fun rememberMeKeyProvider(repository: GeneralConfigRepository) = RememberMeKeyProvider(repository)
        @Bean fun userDetailsService(repository: UserRepository) = UserDetailsService(repository)

        // --- Stored data ---
        @Bean fun shareLinks() = org.ratelog.test.InMemoryListShareLinkRepository()
        @Bean fun sharedLists() = InMemorySharedListRepository().apply {
            put(LIST, "Star Wars Movies in Order", items = listOf(movie(11, "Star Wars", 1977), movie(1891, "The Empire Strikes Back", 1980), show(1399, "Game of Thrones", 2011, poster = null)))
        }
        @Bean fun listSummaries(): ListSummaryRepository = mock<ListSummaryRepository>().also {
            whenever(it.findOfficial()).thenReturn(
                listOf(ListSummary(CustomList.Id(LIST), User.Id(1), "admin", "Star Wars Movies in Order", true, 3, listOf("/p11.jpg", "/p1891.jpg"), 0, isOfficial = true)),
            )
        }
        @Bean fun posterImages() = RecordingPosterImages()

        // --- The pages under test (real) ---
        @Bean fun shareMetaFactory(messages: MessageSource) = ShareMetaFactory(messages)
        @Bean fun sharedListPage(lists: InMemorySharedListRepository, meta: ShareMetaFactory) = SharedListPage(lists, meta)
        @Bean fun sharedListAccess(lists: InMemorySharedListRepository) = SharedListAccess(lists)
        @Bean fun listDetailController(handler: GetListDetailHandler, page: SharedListPage) = GetListDetailController(handler, page)
        @Bean fun officialListsHandler(summaries: ListSummaryRepository, progress: GetListProgressHandler) =
            GetOfficialListsHandler(summaries, progress, InMemorySavedListRepository())
        @Bean fun officialListsController(handler: GetOfficialListsHandler, meta: ShareMetaFactory) = OfficialListsPageController(handler, meta)
        @Bean fun previewController(lists: InMemorySharedListRepository, summaries: ListSummaryRepository, posters: RecordingPosterImages, meta: ShareMetaFactory, messages: MessageSource) =
            SharePreviewController(lists, summaries, SharePreviewImages(posters), meta, messages)

        // --- The list page's model advices and interceptors' dependencies (they run for every /list/{id}) ---
        @Bean fun listOfficialAdvice() = ListOfficialModelAdvice(InMemoryOfficialListRepository())
        @Bean fun listProgressAdvice(handler: GetListProgressHandler, users: UserRepository) =
            ListProgressModelAdvice(handler, users, mock<TitleReleaseRepository>())
        @Bean fun listSavedAdvice() = ListSavedModelAdvice(InMemorySavedListRepository())
        @Bean fun tileMarksAdvice() = TileMarksAdvice(mock<TileMarksRepository>())
        @Bean fun listOptions(): ListOptionsRepository = mock()
        @Bean fun listProgressRepository(): ListProgressRepository = mock()
        @Bean fun backNavNames(): BackNavNames = mock()

        // --- Pages that do call the APIs (title pages, list suggestions): reached only if security let a tap through ---
        @Bean fun apiPages(tmdb: TmdbClient, mdbList: MdbListClient) = ApiBackedPages(tmdb, mdbList)

        // --- The real templates ---
        @Bean fun viewResolver(messages: MessageSource) = ThymeleafViewResolver().apply {
            templateEngine = SpringTemplateEngine().apply {
                setTemplateResolver(ClassLoaderTemplateResolver().apply {
                    prefix = "templates/"
                    suffix = ".html"
                    templateMode = TemplateMode.HTML
                    characterEncoding = "UTF-8"
                })
                setTemplateEngineMessageSource(messages)
                addDialect(SpringSecurityDialect())
            }
            characterEncoding = "UTF-8"
        }
    }

    class RecordingPosterImages : PosterImages {
        val requested = mutableListOf<List<String?>>()
        override fun load(posterPaths: List<String?>): List<java.awt.image.BufferedImage?> =
            posterPaths.also { requested += it }.map { path -> path?.let { java.awt.image.BufferedImage(20, 30, java.awt.image.BufferedImage.TYPE_INT_RGB) } }
    }

    @RestController
    class ApiBackedPages(private val tmdb: TmdbClient, private val mdbList: MdbListClient) {
        /** What a title page does: TMDB details, then MDBList scores. */
        private fun load(id: Int): String {
            val details: Any? = tmdb.movieDetails(TmdbId(id))
            val scores: Any? = mdbList.fetch(MediaType.movie, TmdbId(id))
            return "$details $scores"
        }

        @GetMapping("/movie/{id}") fun movie(@PathVariable id: Int) = load(id)
        @GetMapping("/tv/{id}") fun tv(@PathVariable id: Int) = load(id)
        @GetMapping("/list/{id}/suggestions") fun suggestions(@PathVariable id: Int) = load(id)
    }

    companion object {
        const val LIST = 7L
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var tmdb: TmdbClient
    @Autowired lateinit var mdbList: MdbListClient
    @Autowired lateinit var listDetailHandler: GetListDetailHandler
    @Autowired lateinit var listProgressHandler: GetListProgressHandler
    @Autowired lateinit var posters: RecordingPosterImages
    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun anonymous(path: String): MockHttpServletResponse =
        mvc.perform(get(path).header("X-Real-IP", "192.0.2.77").locale(Locale.ENGLISH)).andReturn().response

    @Test
    fun `a logged-out visitor's whole visit makes no TMDB or MDBList call`() {
        // The list: titles, years, ranks and posters from stored data; posters straight from the image CDN, lazily.
        val page = anonymous("/list/$LIST")
        assertEquals(200, page.status)
        val html = page.contentAsString
        assertTrue(html.contains("Star Wars Movies in Order"))
        assertTrue(html.contains("The Empire Strikes Back") && html.contains("1980"))
        assertTrue(html.contains("""src="https://image.tmdb.org/t/p/w342/p11.jpg""""))
        assertTrue(html.contains("""loading="lazy""""))
        assertTrue(html.contains("""href="/login?next=%2Flist%2F7""""), "titles go to the login page")
        assertFalse(html.contains("/movie/11") || html.contains("/tv/1399"), "no title links")
        assertTrue(html.contains("""property="og:image""""))

        // Its link preview, unfurled three times: stored poster paths only, fetched once.
        repeat(3) { assertEquals(200, anonymous("/list/$LIST/preview.png").status) }
        assertEquals(listOf(listOf("/p11.jpg", "/p1891.jpg", null)), posters.requested)

        // The official lists page.
        assertEquals(200, anonymous("/lists/official").status)

        // Tapping a title (or anything that would load from the APIs) asks for a login first.
        listOf("/movie/11", "/tv/1399", "/list/$LIST/suggestions").forEach { path ->
            val tap = anonymous(path)
            assertEquals(302, tap.status, path)
            assertEquals("/login", tap.redirectedUrl, path)
        }

        verifyNoInteractions(tmdb, mdbList, listDetailHandler, listProgressHandler)
    }
}
