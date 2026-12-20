package org.ratelog.tvshow.rating

import org.ratelog.CategoryScores
import org.ratelog.Review
import org.ratelog.Rank
import org.ratelog.RatingCategory
import org.ratelog.RatingInput
import org.ratelog.Score
import org.ratelog.SeasonNumber
import org.ratelog.tag.Tag
import org.ratelog.tvshow.TvShow
import org.ratelog.user.User
import org.springframework.stereotype.Repository
import java.time.Instant

data class TvRating(
    val id: Id?,
    val tvShowId: TvShow.Id,
    val seasonRatings: List<SeasonRating>,
    val userId: User.Id,
    val createdAt: Instant,
    /**
     * The show's overall score: the average of the rated seasons when at least one is rated, else [showScore]
     * (stored in `tv_ratings.score`, so every reader gets this rule for free).
     */
    val score: Score? = null,
    /**
     * Fork: one score for the whole show, given without rating seasons. Kept while seasons are rated (their average
     * wins), so deleting every season rating brings it back.
     */
    val showScore: Score? = null,
    /** When [showScore] was last set (feed, "Recently rated"). */
    val showRatedAt: Instant? = null,
    /**
     * Fork (2026-12-19, V1156): the show's rating is private: its whole-show score and every rated season are hidden from
     * everyone but its owner. One flag per show (a season rating alone would give the show's rating away).
     */
    val isPrivate: Boolean = false,
    /**
     * Fork (2026-12-06): the seasons and whole-show score as read from the database (null for a new rating). A save
     * writes only what differs from it ([TvRatingChanges]), so two saves at the same moment never undo each other.
     */
    val stored: Stored? = null,
) {
    data class Id(val value: Long)

    data class Stored(val seasonRatings: List<SeasonRating>, val showScore: Score?, val showRatedAt: Instant?, val isPrivate: Boolean = false)

    /** Rated at all: a season, or the whole show. */
    val isRated: Boolean get() = seasonRatings.isNotEmpty() || showScore != null

    /** At least one season is rated, so [score] is their average and [showScore] is not used. */
    val ratedBySeason: Boolean get() = seasonRatings.isNotEmpty()

    /** Nothing left to keep: the row can go. */
    val isEmpty: Boolean get() = !isRated

    /** Fork (2026-12-19): null keeps the current privacy. */
    fun withPrivacy(private: Boolean?) = if (private == null) this else copy(isPrivate = private)

    fun withShowScore(score: Score, at: Instant) = copy(showScore = score, showRatedAt = at).updateScore()

    fun withoutShowScore() = copy(showScore = null, showRatedAt = null).updateScore()

    fun deleteSeasonRating(seasonNumber: SeasonNumber) =
        copy(seasonRatings = seasonRatings - (seasonRatings.filter { it.seasonNumber == seasonNumber }).toSet())
            .updateScore()

    fun addSeasonRating(
        seasonNumber: SeasonNumber,
        input: RatingInput,
        createdAt: Instant,
        review: Review?,
    ) =
        copy(seasonRatings = seasonRatings + SeasonRating(
            id = null,
            tvShowId = tvShowId,
            seasonNumber = seasonNumber,
            userId = userId,
            directing = input.categories?.directing,
            cinematography = input.categories?.cinematography,
            acting = input.categories?.acting,
            soundtrack = input.categories?.soundtrack,
            screenplay = input.categories?.screenplay,
            score = input.score,
            createdAt = createdAt,
            review = review,
        )).updateScore()

    /** Replaces a season's scores (switching between quick and detailed if needed) and review. */
    fun updateSeasonRating(
        seasonNumber: SeasonNumber,
        input: RatingInput,
        review: Review?,
    ) =
        copy(seasonRatings = seasonRatings.map { seasonRating ->
            if (seasonRating.seasonNumber == seasonNumber) seasonRating.withScores(input).copy(review = review)
            else seasonRating
        }).updateScore()

    /** One category averaged over the seasons rated in detail; null when every season is a quick rating. */
    fun categoryAverage(category: RatingCategory): Score? =
        seasonRatings.mapNotNull { it.categories?.get(category)?.value }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.let(::Score)

    /** What the top list ranks by: the overall score, or one category averaged over the detailed seasons. */
    fun rankingScore(category: RatingCategory?): Score? = if (category == null) score else categoryAverage(category)

    private fun updateScore() = if (seasonRatings.isEmpty()) copy(score = showScore)
        else copy(score = seasonRatings.map { it.score.value }.average().let(::Score))

    companion object {
        fun create(tvShowId: TvShow.Id, userId: User.Id, now: Instant) = TvRating(
            id = null,
            tvShowId = tvShowId,
            seasonRatings = emptyList(),
            userId = userId,
            createdAt = now,
        )
    }
}

/**
 * A detailed season rating has all five category scores and its score is their average.
 * A quick one has no categories, only the score.
 */
data class SeasonRating(
    val id: Id?,
    val tvShowId: TvShow.Id,
    val seasonNumber: SeasonNumber,
    val userId: User.Id,
    val directing: Score?,
    val cinematography: Score?,
    val acting: Score?,
    val soundtrack: Score?,
    val screenplay: Score?,
    val score: Score,
    val createdAt: Instant,
    val review: Review? = null,
) {
    data class Id(val value: Long)

    init {
        val present = listOfNotNull(directing, cinematography, acting, soundtrack, screenplay).size
        require(present == 0 || present == 5) { "A season rating has all five category scores or none" }
    }

    /** The five category scores, or null for a quick rating. */
    val categories: CategoryScores? get() = CategoryScores.of(directing, cinematography, acting, soundtrack, screenplay)

    val isQuick: Boolean get() = categories == null

    fun withScores(input: RatingInput) = copy(
        directing = input.categories?.directing,
        cinematography = input.categories?.cinematography,
        acting = input.categories?.acting,
        soundtrack = input.categories?.soundtrack,
        screenplay = input.categories?.screenplay,
        score = input.score,
    )
}

@Repository
interface TvRatingRepository {
    fun findByTvShowIdAndUserId(tvShowId: TvShow.Id, userId: User.Id): TvRating?
    /** Fork (2026-12-07, Watchlist speed): the user's ratings of [tvShowIds] with their seasons in two queries, by show. */
    fun findByTvShowIdsAndUserId(tvShowIds: Collection<TvShow.Id>, userId: User.Id): Map<TvShow.Id, TvRating>
    /** `offset`: ranked titles to skip (fork, ranking scroll: the Ratings tab loads a page at a time). */
    fun findRankedByUserIdWithFilters(userId: User.Id, genreId: String?, limit: Int, name: String?, ratingCategory: String?, tagId: Tag.Id? = null, offset: Int = 0): List<Pair<Rank, TvRating>>

    /** Writes only what changed since [TvRating.stored]: the seasons added, changed or deleted, and the whole-show score. */
    fun save(rating: TvRating)
    /** Removes the show's rating row (and its whole-show score), unless a season rating was saved meanwhile. */
    fun deleteById(tvRatingId: TvRating.Id)
}
