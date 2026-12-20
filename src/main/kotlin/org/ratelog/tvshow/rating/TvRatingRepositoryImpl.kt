package org.ratelog.tvshow.rating

import org.ratelog.Rank
import org.ratelog.Review
import org.ratelog.ReviewText
import org.ratelog.ReviewTitle
import org.ratelog.Score
import org.ratelog.SeasonNumber
import org.ratelog.tag.Tag
import org.ratelog.tvshow.TvShow
import org.ratelog.user.User
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import kotlin.jvm.optionals.getOrNull

@Repository
class TvRatingRepositoryImpl(
        private val tvRatingDAO: TvRatingDAO,
        private val seasonRatingDAO: SeasonRatingDAO,
    ) : TvRatingRepository {

    override fun findByTvShowIdAndUserId(tvShowId: TvShow.Id, userId: User.Id): TvRating? =
        tvRatingDAO.findFirstByTvShowIdAndUserId(tvShowId.value, userId.value).getOrNull()?.toDomain()

    override fun findByTvShowIdsAndUserId(tvShowIds: Collection<TvShow.Id>, userId: User.Id): Map<TvShow.Id, TvRating> =
        tvShowIds.map { it.value }.distinct().chunked(IN_CHUNK).flatMap { ids ->
            val ratings = tvRatingDAO.findByUserIdAndTvShowIds(userId.value, ids)
            if (ratings.isEmpty()) return@flatMap emptyList()
            val seasons = seasonRatingDAO.findByUserIdAndTvShowIds(userId.value, ratings.map { it.tvShowId }).groupBy { it.tvShowId }
            ratings.map { TvShow.Id(it.tvShowId) to it.toDomain(seasons[it.tvShowId].orEmpty()) }
        }.toMap()

    /**
     * Fork (2026-12-06): under a per-show lock, writes only what changed since the rating was read ([TvRatingChanges]),
     * then recomputes the show's score from the rows as they are. It used to delete every season row and re-insert the
     * list read at the start of the request, so two quick saves could drop a season.
     */
    @Transactional
    override fun save(rating: TvRating) {
        val userId = rating.userId.value
        val showId = rating.tvShowId.value
        tvRatingDAO.lockShowRating(userId, showId)
        val changes = TvRatingChanges.of(rating)

        if (tvRatingDAO.findFirstByTvShowIdAndUserId(showId, userId).isEmpty) {
            tvRatingDAO.save(rating.toEntity().copy(id = null))
        } else if (changes.showScoreChanged) {
            tvRatingDAO.updateShowScore(userId, showId, rating.showScore?.value, rating.showRatedAt?.toEpochMilli())
        }
        if (changes.privacyChanged) tvRatingDAO.updatePrivacy(userId, showId, rating.isPrivate)
        changes.deletedSeasons.forEach { seasonRatingDAO.deleteSeason(userId, showId, it.value) }
        changes.savedSeasons.forEach { season ->
            val e = season.toEntity()
            val updated = seasonRatingDAO.updateSeason(
                userId, showId, e.seasonNumber, e.directing, e.cinematography, e.acting, e.soundtrack, e.screenplay,
                e.score, e.reviewTitle, e.reviewText,
            )
            if (updated == 0) seasonRatingDAO.save(e)
        }
        tvRatingDAO.recomputeScore(userId, showId)
    }

    @Transactional
    override fun deleteById(tvRatingId: TvRating.Id) {
        tvRatingDAO.findById(tvRatingId.value).getOrNull()?.let { tvRatingDAO.lockShowRating(it.userId, it.tvShowId) }
        tvRatingDAO.deleteIfEmpty(tvRatingId.value)
    }

    override fun findRankedByUserIdWithFilters(
        userId: User.Id,
        genreId: String?,
        limit: Int,
        name: String?,
        ratingCategory: String?,
        tagId: Tag.Id?,
        offset: Int,
    ): List<Pair<Rank, TvRating>> =
        tvRatingDAO.findRankedRows(userId.value, genreId, name, limit, ratingCategory, tagId?.value, offset.coerceAtLeast(0))
            .map { Rank(it.rank.toInt()) to it.toDomain() }

    private fun TvRatingEntity.toDomain(): TvRating = toDomain(seasonRatingDAO.findByTvShowIdAndUserId(tvShowId, userId))

    private fun TvRatingEntity.toDomain(seasons: List<SeasonRatingEntity>): TvRating {
        val seasonRatings = seasons.map { it.toDomain() }
        return TvRating(
            id = id?.let { TvRating.Id(it) },
            tvShowId = tvShowId.let(TvShow::Id),
            userId = userId.let(User::Id),
            createdAt = Instant.ofEpochMilli(createdAtEpochMs),
            seasonRatings = seasonRatings,
            score = score?.let(::Score),
            showScore = showScore?.let(::Score),
            showRatedAt = showRatedAtEpochMs?.let(Instant::ofEpochMilli),
            isPrivate = isPrivate,
        ).let { it.copy(stored = TvRating.Stored(it.seasonRatings, it.showScore, it.showRatedAt, it.isPrivate)) }
    }

    private fun RatedTvRow.toDomain(): TvRating {
        val seasonRatings = seasonRatingDAO.findByTvShowIdAndUserId(tvShowId, userId).map { it.toDomain() }
        return TvRating(
            id = id?.let { TvRating.Id(it) },
            tvShowId = tvShowId.let(TvShow::Id),
            userId = userId.let(User::Id),
            createdAt = Instant.ofEpochMilli(createdAtEpochMs),
            seasonRatings = seasonRatings,
            score = score?.let(::Score),
            showScore = showScore?.let(::Score),
            showRatedAt = showRatedAtEpochMs?.let(Instant::ofEpochMilli),
            isPrivate = isPrivate,
        ).let { it.copy(stored = TvRating.Stored(it.seasonRatings, it.showScore, it.showRatedAt, it.isPrivate)) }
    }

    private fun TvRating.toEntity(): TvRatingEntity {
        return TvRatingEntity(
            id = id?.value,
            tvShowId = tvShowId.value,
            userId = userId.value,
            createdAtEpochMs = createdAt.toEpochMilli(),
            score = score?.value,
            showScore = showScore?.value,
            showRatedAtEpochMs = showRatedAt?.toEpochMilli(),
            isPrivate = isPrivate,
        )
    }

    private fun SeasonRatingEntity.toDomain(): SeasonRating {
        return SeasonRating(
            id = id?.let { SeasonRating.Id(it) },
            tvShowId = tvShowId.let(TvShow::Id),
            seasonNumber = SeasonNumber(seasonNumber),
            userId = userId.let(User::Id),
            directing = directing?.let(::Score),
            cinematography = cinematography?.let(::Score),
            acting = acting?.let(::Score),
            soundtrack = soundtrack?.let(::Score),
            screenplay = screenplay?.let(::Score),
            score = Score(score),
            createdAt = Instant.ofEpochMilli(createdAtEpochMs),
            review = toReview(reviewTitle, reviewText),
        )
    }

    private fun SeasonRating.toEntity(): SeasonRatingEntity {
        return SeasonRatingEntity(
            id = null,
            tvShowId = tvShowId.value,
            seasonNumber = seasonNumber.value,
            userId = userId.value,
            directing = directing?.value,
            cinematography = cinematography?.value,
            acting = acting?.value,
            soundtrack = soundtrack?.value,
            screenplay = screenplay?.value,
            score = score.value,
            createdAtEpochMs = createdAt.toEpochMilli(),
            reviewTitle = review?.title?.value,
            reviewText = review?.text?.value,
        )
    }

    private fun toReview(reviewTitle: String?, reviewText: String?): Review? {
        val title = reviewTitle?.takeIf { it.isNotBlank() }?.let(::ReviewTitle)
        val text = reviewText?.takeIf { it.isNotBlank() }?.let(::ReviewText)
        return if (title == null && text == null) null else Review(title, text)
    }
}

/** Ids per `IN (...)` query: far below PostgreSQL's bind-parameter limit. */
private const val IN_CHUNK = 1000
