package org.ratelog.tvshow.rating

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.RatingInput
import org.ratelog.Score
import org.ratelog.SeasonNumber
import org.ratelog.test.InMemoryTvRatingRepository
import org.ratelog.test.TvRatingFactory
import org.ratelog.tvshow.TvShow
import org.ratelog.user.User
import java.time.Instant

/** Fork (2026-12-06): a TV rating save writes only what changed, so two quick saves never undo each other. */
class TvRatingChangesTest {

    private val user = User.Id(1)
    private val show = TvShow.Id(7)
    private val at = Instant.parse("2026-12-06T12:00:00Z")
    private val repo = InMemoryTvRatingRepository()

    private fun season(n: Int, score: Double) = TvRatingFactory.aQuickSeasonRating(tvShowId = show, seasonNumber = n, userId = user, score = score, createdAt = at)
    private fun TvRating.add(n: Int, score: Double) = addSeasonRating(SeasonNumber(n), RatingInput.Quick(Score(score)), at, null)
    private fun read() = repo.findByTvShowIdAndUserId(show, user)!!
    private fun seasons() = read().seasonRatings.map { it.seasonNumber.value to it.score.value }

    @Test
    fun `a new rating saves its seasons and its whole-show score`() {
        val rating = TvRating.create(show, user, at).add(1, 8.0).add(2, 6.0)

        val changes = TvRatingChanges.of(rating)

        assertEquals(listOf(1, 2), changes.savedSeasons.map { it.seasonNumber.value })
        assertTrue(changes.deletedSeasons.isEmpty())
        assertFalse(changes.showScoreChanged)
        assertTrue(TvRatingChanges.of(TvRating.create(show, user, at).withShowScore(Score(7.0), at)).showScoreChanged)
    }

    @Test
    fun `only the season that changed is written, untouched seasons are left alone`() {
        val stored = TvRatingFactory.aTvRating(tvShowId = show, userId = user, seasonRatings = listOf(season(1, 8.0), season(2, 6.0)))
        val read = stored.copy(stored = TvRating.Stored(stored.seasonRatings, null, null))

        val updated = TvRatingChanges.of(read.updateSeasonRating(SeasonNumber(2), RatingInput.Quick(Score(9.0)), null))
        assertEquals(listOf(2 to 9.0), updated.savedSeasons.map { it.seasonNumber.value to it.score.value })
        assertTrue(updated.deletedSeasons.isEmpty())

        val deleted = TvRatingChanges.of(read.deleteSeasonRating(SeasonNumber(1)))
        assertEquals(setOf(SeasonNumber(1)), deleted.deletedSeasons)
        assertTrue(deleted.savedSeasons.isEmpty())

        val showOnly = TvRatingChanges.of(read.withShowScore(Score(7.5), at))
        assertTrue(showOnly.showScoreChanged)
        assertTrue(showOnly.savedSeasons.isEmpty(), "a whole-show score never rewrites the seasons")
        assertTrue(TvRatingChanges.of(read).isEmpty)
    }

    @Test
    fun `two saves of different seasons from the same stale read keep both`() {
        repo.save(TvRating.create(show, user, at).add(1, 8.0))
        val tabA = read()
        val tabB = read()

        repo.save(tabA.add(2, 7.0))
        repo.save(tabB.add(3, 9.0))

        assertEquals(listOf(1 to 8.0, 2 to 7.0, 3 to 9.0), seasons(), "season 2 used to be dropped by the second save")
        assertEquals(8.0, read().score?.value)
    }

    @Test
    fun `a season and a whole-show score saved at the same moment are both kept`() {
        repo.save(TvRating.create(show, user, at).add(1, 8.0))
        val seasonTab = read()
        val showTab = read()

        repo.save(seasonTab.add(2, 6.0))
        repo.save(showTab.withShowScore(Score(9.0), at))

        assertEquals(listOf(1 to 8.0, 2 to 6.0), seasons())
        assertEquals(9.0, read().showScore?.value)
        assertEquals(7.0, read().score?.value, "rated seasons win: their average")
    }

    @Test
    fun `deleting one season from a stale read keeps a season added meanwhile`() {
        repo.save(TvRating.create(show, user, at).add(1, 8.0).add(2, 6.0))
        val deleter = read()
        repo.save(read().add(3, 7.0))

        repo.save(deleter.deleteSeasonRating(SeasonNumber(1)))

        assertEquals(listOf(2 to 6.0, 3 to 7.0), seasons())
    }
}
