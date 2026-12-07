package org.ratelog.customlist.share

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.ListSummary
import org.ratelog.customlist.ListSummaryRepository
import org.ratelog.test.InMemorySharedListRepository
import org.ratelog.test.InMemorySharedListRepository.Companion.movie
import org.ratelog.user.User
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.imageio.ImageIO

/** The link preview images: who can get one, the PNG itself, and that unfurls don't refetch posters. */
class SharePreviewTest {

    private val messages = ResourceBundleMessageSource().apply {
        setBasenames("messages")
        setDefaultEncoding("UTF-8")
        setFallbackToSystemLocale(false)
    }
    private val lists = InMemorySharedListRepository()
    private var official: List<ListSummary> = emptyList()
    private val summaries = mock<ListSummaryRepository>().also { whenever(it.findOfficial()).thenAnswer { official } }

    /** Every batch of poster paths asked for (what would go to the image CDN). */
    private val requested = mutableListOf<List<String?>>()
    private var postersLoad = true
    private val posters = PosterImages { paths ->
        requested += paths
        paths.map { path -> if (path == null || !postersLoad) null else solid(Color(path.length * 20 % 255, 90, 60)) }
    }
    private val controller = SharePreviewController(lists, summaries, SharePreviewImages(posters), ShareMetaFactory(messages), messages)

    init {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun solid(color: Color) = BufferedImage(342, 513, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().run { this.color = color; fillRect(0, 0, 342, 513); dispose() }
    }

    private fun png(response: ResponseEntity<ByteArray>): BufferedImage = ImageIO.read(ByteArrayInputStream(response.body!!))

    private fun shareable(id: Long = 1, posters: Int = 7) =
        lists.put(id, "Star Wars Movies in Order", items = (1..posters).map { movie(it, "Movie $it", poster = "/poster$it.jpg") })

    @Test
    fun `a shareable list's preview is a 1200x630 PNG, public and cacheable, with an ETag`() {
        shareable()

        val response = controller.listPreview(1, null)

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(MediaType.IMAGE_PNG, response.headers.contentType)
        val image = png(response)
        assertEquals(1200, image.width)
        assertEquals(630, image.height)
        assertNotNull(response.headers.eTag)
        val cache = response.headers.cacheControl!!
        assertTrue(cache.contains("max-age=3600") && cache.contains("public"), cache)
    }

    @Test
    fun `it is drawn from the first five stored poster paths, once - repeated unfurls come from the cache`() {
        shareable()

        repeat(3) { controller.listPreview(1, null) }

        assertEquals(listOf((1..5).map { "/poster$it.jpg" }), requested, "one batch of five stored paths, for the image CDN")
    }

    @Test
    fun `a matching If-None-Match is a 304 without drawing anything`() {
        shareable()
        val etag = controller.listPreview(1, null).headers.eTag!!
        requested.clear()

        val again = controller.listPreview(1, etag)

        assertEquals(HttpStatus.NOT_MODIFIED, again.statusCode)
        assertTrue(requested.isEmpty())
    }

    @Test
    fun `a list that changes gets a new image`() {
        shareable(posters = 3)
        val before = controller.listPreview(1, null).headers.eTag
        shareable(posters = 4)

        val after = controller.listPreview(1, null).headers.eTag

        assertTrue(before != after)
        assertEquals(2, requested.size)
    }

    @Test
    fun `no preview for a list that isn't shareable, signed in or not`() {
        lists.put(1, isPublic = false)
        lists.put(2, isOfficial = false)

        listOf(1L, 2L, 3L).forEach { id ->
            assertEquals(HttpStatus.NOT_FOUND, controller.listPreview(id, null).statusCode, "list $id")
        }
        assertTrue(requested.isEmpty(), "nothing fetched")
    }

    @Test
    fun `a preview whose posters all failed isn't kept, so the next unfurl tries again`() {
        shareable()
        postersLoad = false
        controller.listPreview(1, null)
        postersLoad = true

        val response = controller.listPreview(1, null)

        assertEquals(2, requested.size)
        assertEquals(1200, png(response).width)
    }

    @Test
    fun `a list without posters still gets a plain card`() {
        lists.put(1, "Empty", items = listOf(movie(1, "A", poster = null)))

        val response = controller.listPreview(1, null)

        assertEquals(630, png(response).height)
    }

    @Test
    fun `the official page's preview shows the first cover of the public official lists`() {
        fun summary(id: Long, isPublic: Boolean = true) = ListSummary(
            CustomList.Id(id), User.Id(1), "admin", "List $id", isPublic, 3, listOf("/cover$id.jpg", "/second$id.jpg"), 0, isOfficial = true,
        )
        official = listOf(summary(1), summary(2, isPublic = false), summary(3))

        val response = controller.officialPreview(null)

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(listOf(listOf("/cover1.jpg", "/cover3.jpg")), requested)
        assertEquals(response.headers.eTag, "\"" + OfficialPreview.version(official.filter { it.isPublic }) + "\"")
    }

    @Test
    fun `the CDN loader only fetches stored poster paths of the usual shape`() {
        // These never reach the network: refused before any request.
        val loaded = TmdbPosterImages().load(listOf(null, "../../etc/passwd", "/a/b.jpg", "//evil.example/x.jpg", "/x.gif", "https://evil.example/p.jpg"))

        assertEquals(List(6) { null }, loaded)
    }
}
