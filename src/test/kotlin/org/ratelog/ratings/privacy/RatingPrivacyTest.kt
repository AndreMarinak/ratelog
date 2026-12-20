package org.ratelog.ratings.privacy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.MediaType
import org.ratelog.Score
import org.ratelog.SeasonNumber
import org.ratelog.movie.rating.add.AddRating
import org.ratelog.movie.rating.add.AddRatingHandler
import org.ratelog.movie.rating.tile.TileRate
import org.ratelog.movie.rating.tile.TileRateHandler
import org.ratelog.movie.rating.update.UpdateRating
import org.ratelog.movie.rating.update.UpdateRatingHandler
import org.ratelog.test.InMemoryMediaStatusRepository
import org.ratelog.test.InMemoryMovieRepository
import org.ratelog.test.InMemoryRatingRepository
import org.ratelog.test.InMemoryTvRatingRepository
import org.ratelog.test.InMemoryTvShowRepository
import org.ratelog.test.MovieFactory
import org.ratelog.test.MutableClock
import org.ratelog.test.TvShowFactory
import org.ratelog.test.UserFactory
import org.ratelog.tvshow.rating.TvRatingChanges
import org.ratelog.tvshow.rating.addseason.AddSeasonRating
import org.ratelog.tvshow.rating.addseason.AddSeasonRatingHandler
import org.ratelog.tvshow.rating.deleteseason.DeleteSeasonRating
import org.ratelog.tvshow.rating.deleteseason.DeleteSeasonRatingHandler
import org.ratelog.tvshow.rating.show.DeleteShowRatingHandler
import org.ratelog.tvshow.rating.show.RateShow
import org.ratelog.tvshow.rating.show.RateShowHandler
import org.ratelog.tvshow.rating.show.TvTileRateHandler
import org.ratelog.tvshow.rating.updateseason.UpdateSeasonRating
import org.ratelog.tvshow.rating.updateseason.UpdateSeasonRatingHandler
import org.ratelog.watchlist.seen.SeenStateReader
import java.time.LocalDate

/**
 * Private ratings (user, 2026-12-19: "Allow checkbox for rating to be private"): every way of saving a rating takes the
 * Private box (true / false; left out keeps it, a new rating is public), a show has one flag for its whole-show score and
 * all its seasons, and the box on a rated title flips it without touching the scores ([SetRatingPrivacyHandler]).
 */
class RatingPrivacyTest {

    private val clock = MutableClock()
    private val movies = InMemoryMovieRepository()
    private val shows = InMemoryTvShowRepository()
    private val ratings = InMemoryRatingRepository()
    private val tvRatings = InMemoryTvRatingRepository()
    private val statuses = InMemoryMediaStatusRepository()
    private val reader = SeenStateReader(statuses, ratings, tvRatings)

    private val addRating = AddRatingHandler(ratings)
    private val updateRating = UpdateRatingHandler(ratings)
    private val tileRate = TileRateHandler(movies, ratings, addRating, updateRating, reader, clock)
    private val addSeason = AddSeasonRatingHandler(tvRatings)
    private val updateSeason = UpdateSeasonRatingHandler(tvRatings)
    private val deleteSeason = DeleteSeasonRatingHandler(shows, tvRatings)
    private val rateShow = RateShowHandler(shows, tvRatings, clock)
    private val tvTile = TvTileRateHandler(shows, tvRatings, rateShow, DeleteShowRatingHandler(tvRatings), reader, clock)
    private val privacy = SetRatingPrivacyHandler(ratings, tvRatings)

    private val user = UserFactory.aUser(id = 1).id!!
    private val other = UserFactory.aUser(id = 2).id!!
    private val heat = movies.save(MovieFactory.aMovie(tmdbId = 949, originalTitle = "Heat", releaseDate = LocalDate.parse("1995-12-15"))).id!!
    private val show = shows.save(TvShowFactory.aTvShow(tmdbId = 1396, originalName = "Breaking Bad", lastSeasonNumber = 5)).id!!

    private fun movieRating(by: org.ratelog.user.User.Id = user) = ratings.findByMovieIdAndUserId(heat, by)
    private fun showRating() = tvRatings.findByTvShowIdAndUserId(show, user)

    private fun quick(score: Double, priv: Boolean?) =
        AddRating(heat, user, null, null, null, null, null, null, null, score, isPrivate = priv)

    private fun season(n: Int, score: Double, priv: Boolean? = null) =
        addSeason.handle(AddSeasonRating(show, SeasonNumber(n), user, null, null, null, null, null, null, null, Score(score), isPrivate = priv))

    // --- The form field ---

    @Test
    fun `the form field - the hidden false plus a ticked box is private, the hidden false alone is public, nothing keeps it`() {
        assertEquals(true, RatingPrivacyParam.parse("false,true"))
        assertEquals(true, RatingPrivacyParam.parse("true"))
        assertEquals(false, RatingPrivacyParam.parse("false"))
        assertNull(RatingPrivacyParam.parse(null))
        assertNull(RatingPrivacyParam.parse("maybe"))
    }

    // --- Movies ---

    @Test
    fun `a new rating is public unless the box is ticked`() {
        addRating.handle(quick(7.0, null))
        assertFalse(movieRating()!!.isPrivate)

        ratings.deleteById(movieRating()!!.id!!)
        addRating.handle(quick(7.0, true))
        assertTrue(movieRating()!!.isPrivate)
    }

    @Test
    fun `editing a rating keeps its privacy when the field is left out and changes it when sent`() {
        addRating.handle(quick(7.0, true))

        updateRating.handle(UpdateRating(heat, user, null, null, null, null, null, "Title", null, 8.0))
        assertTrue(movieRating()!!.isPrivate, "left out: still private")
        assertEquals(8.0, movieRating()!!.score!!.value)

        updateRating.handle(UpdateRating(heat, user, null, null, null, null, null, "Title", null, 8.0, isPrivate = false))
        assertFalse(movieRating()!!.isPrivate)
    }

    @Test
    fun `the poster picker sends the box with the score, new or changed`() {
        tileRate.handle(TileRate(user, heat, 6.0, isPrivate = true))
        assertTrue(movieRating()!!.isPrivate)

        tileRate.handle(TileRate(user, heat, 9.0, isPrivate = false))
        assertFalse(movieRating()!!.isPrivate)
        assertEquals(9.0, movieRating()!!.score!!.value)

        tileRate.handle(TileRate(user, heat, 5.0))
        assertFalse(movieRating()!!.isPrivate, "no field: kept")
    }

    @Test
    fun `the box on a rated movie flips only its privacy, and only for its owner`() {
        addRating.handle(AddRating(heat, user, 8.0, 7.0, 9.0, 6.0, 8.0, "Great", "A heist", null))
        val before = movieRating()!!

        assertTrue(privacy.handle(SetRatingPrivacy(user, MediaType.movie, heat.value, true)).isRight())
        val after = movieRating()!!
        assertTrue(after.isPrivate)
        assertEquals(before.copy(isPrivate = true), after, "scores, review and date are untouched")

        assertTrue(privacy.handle(SetRatingPrivacy(user, MediaType.movie, heat.value, false)).isRight())
        assertFalse(movieRating()!!.isPrivate)

        // Someone else can't flip it: they have no rating of this title.
        assertEquals(SetRatingPrivacyError.NotRated, privacy.handle(SetRatingPrivacy(other, MediaType.movie, heat.value, true)).leftOrNull())
        assertFalse(movieRating()!!.isPrivate)
        assertNull(movieRating(other))
    }

    // --- Shows: one flag for the whole show and every season ---

    @Test
    fun `a season rated privately makes the show's rating private, and later seasons keep it`() {
        season(1, 8.0, priv = true)
        assertTrue(showRating()!!.isPrivate)

        season(2, 6.0)
        assertTrue(showRating()!!.isPrivate, "the second season, box left out, keeps the show private")
        assertEquals(2, showRating()!!.seasonRatings.size)

        updateSeason.handle(UpdateSeasonRating(show, SeasonNumber(1), user, null, null, null, null, null, null, null, 9.0, isPrivate = false))
        assertFalse(showRating()!!.isPrivate, "unticked while editing a season: the whole show is visible again")
        assertEquals(9.0, showRating()!!.seasonRatings.single { it.seasonNumber.value == 1 }.score.value)
    }

    @Test
    fun `the whole-show score and the poster picker take the box too`() {
        rateShow.handle(RateShow(show, user, 7.0, isPrivate = true))
        assertTrue(showRating()!!.isPrivate)

        tvTile.rate(user, show, 8.0, isPrivate = false)
        assertFalse(showRating()!!.isPrivate)
        assertEquals(8.0, showRating()!!.showScore!!.value)

        tvTile.rate(user, show, 6.0)
        assertFalse(showRating()!!.isPrivate, "no field: kept")
    }

    @Test
    fun `the box on a show rated by season flips the show's one flag and keeps every season`() {
        season(1, 8.0)
        season(2, 6.0)

        assertTrue(privacy.handle(SetRatingPrivacy(user, MediaType.tvshow, show.value, true)).isRight())
        val rating = showRating()!!
        assertTrue(rating.isPrivate)
        assertEquals(listOf(8.0, 6.0), rating.seasonRatings.sortedBy { it.seasonNumber.value }.map { it.score.value })
        assertEquals(7.0, rating.score!!.value)

        assertEquals(SetRatingPrivacyError.NotRated, privacy.handle(SetRatingPrivacy(other, MediaType.tvshow, show.value, true)).leftOrNull())
    }

    @Test
    fun `deleting every rating of a show ends it, so rating it again starts public`() {
        season(1, 8.0, priv = true)
        deleteSeason.handle(DeleteSeasonRating(show, SeasonNumber(1), user))
        assertNull(showRating())
        assertEquals(SetRatingPrivacyError.NotRated, privacy.handle(SetRatingPrivacy(user, MediaType.tvshow, show.value, true)).leftOrNull())

        season(1, 8.0)
        assertFalse(showRating()!!.isPrivate)
    }

    @Test
    fun `a save writes a privacy change on its own (TvRatingChanges)`() {
        season(1, 8.0)
        val read = showRating()!!
        assertTrue(TvRatingChanges.of(read).isEmpty)
        val changes = TvRatingChanges.of(read.withPrivacy(true))
        assertTrue(changes.privacyChanged)
        assertFalse(changes.isEmpty)
        assertFalse(TvRatingChanges.of(read.withPrivacy(null)).privacyChanged, "null keeps it")
    }
}
