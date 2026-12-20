package org.ratelog.ratings.privacy

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.ratelog.MediaType
import org.ratelog.RatingInput
import org.ratelog.Score
import org.ratelog.api.media.LocalMedia
import org.ratelog.api.media.MediaImporter
import org.ratelog.browse.web.BrowseBarViewsTest
import org.ratelog.movie.Movie
import org.ratelog.movie.rating.Rating
import org.ratelog.test.InMemoryRatingRepository
import org.ratelog.test.InMemoryTvRatingRepository
import org.ratelog.test.UserFactory
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap
import java.time.Instant
import java.util.Locale

/** The ★ picker's Private box on a rated title (POST /rating/privacy), fetch and plain post. */
class RatingPrivacyControllerTest {

    private val ratings = InMemoryRatingRepository()
    private val importer: MediaImporter = mock()
    private val controller = RatingPrivacyController(importer, SetRatingPrivacyHandler(ratings, InMemoryTvRatingRepository()), BrowseBarViewsTest.testMessageSource())
    private val user = UserFactory.aUser(id = 1)
    private val other = UserFactory.aUser(id = 2)
    private val heat = Movie.Id(5)

    init {
        LocaleContextHolder.setLocale(Locale.ENGLISH)
        whenever(importer.findLocal(eq(949), eq(MediaType.movie), any())).thenReturn(LocalMedia(5, 949, MediaType.movie, "Heat", 1995, null))
        ratings.save(Rating.create(heat, user.id!!, RatingInput.Quick(Score(8.0)), review = null, now = Instant.EPOCH))
    }

    @AfterEach
    fun tearDown() = LocaleContextHolder.resetLocaleContext()

    private fun rating() = ratings.findByMovieIdAndUserId(heat, user.id!!)!!

    @Test
    fun `fetch - ticking makes the rating private, unticking makes it visible, with a toast`() {
        val on = controller.setJson(user, 949, "movie", "true")
        assertEquals(HttpStatus.OK, on.statusCode)
        assertTrue(on.body!!.ok && on.body!!.isPrivate)
        assertEquals("Your rating of Heat is private now", on.body!!.message)
        assertTrue(rating().isPrivate)
        assertEquals(8.0, rating().score!!.value, "the score stays")

        val off = controller.setJson(user, 949, null, "false").body!!
        assertTrue(off.ok)
        assertFalse(off.isPrivate)
        assertFalse(rating().isPrivate)
    }

    @Test
    fun `fetch - a title you have not rated is 404, a bad request 400, and nothing changes`() {
        val notYours = controller.setJson(other, 949, "movie", "true")
        assertEquals(HttpStatus.NOT_FOUND, notYours.statusCode)
        assertFalse(notYours.body!!.ok)

        assertEquals(HttpStatus.NOT_FOUND, controller.setJson(user, 12345, "movie", "true").statusCode, "never saved locally")
        assertEquals(HttpStatus.BAD_REQUEST, controller.setJson(user, 949, "book", "true").statusCode)
        assertEquals(HttpStatus.BAD_REQUEST, controller.setJson(user, 949, "movie", null).statusCode)
        assertFalse(rating().isPrivate)
    }

    @Test
    fun `without JS it is a plain post back to the page with a message`() {
        val flash = RedirectAttributesModelMap()
        val view = controller.set(user, 949, "movie", "false,true", "/ratings", MockHttpServletRequest(), flash)

        assertEquals("redirect:/ratings", view)
        assertEquals("rating.private.done.on.plain", flash.flashAttributes["success"])
        assertTrue(rating().isPrivate)
    }
}
