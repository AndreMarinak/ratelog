package org.ratelog.test

import org.ratelog.MediaType
import org.ratelog.Rank
import org.ratelog.tag.Tag
import org.ratelog.RatingCategory
import org.ratelog.tvshow.TvShow
import org.ratelog.Score
import org.ratelog.tvshow.rating.TvRating
import org.ratelog.tvshow.rating.TvRatingChanges
import org.ratelog.tvshow.rating.TvRatingRepository
import org.ratelog.user.User
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Pass [tags] to make the ranking honor the tag filter. Like the real repository (fork, 2026-12-06), a read remembers what
 * it read ([TvRating.stored]) and a save applies only what changed since, one rating per user and show.
 */
class InMemoryTvRatingRepository(private val tags: InMemoryTagRepository? = null) : TvRatingRepository {
    private val store = ConcurrentHashMap<TvRating.Id, TvRating>()
    private val idGenerator = AtomicLong(1)

    override fun findByTvShowIdAndUserId(tvShowId: TvShow.Id, userId: User.Id): TvRating? =
        store.values.find { it.tvShowId == tvShowId && it.userId == userId }
            ?.let { it.copy(stored = TvRating.Stored(it.seasonRatings, it.showScore, it.showRatedAt, it.isPrivate)) }

    override fun findByTvShowIdsAndUserId(tvShowIds: Collection<TvShow.Id>, userId: User.Id): Map<TvShow.Id, TvRating> {
        val wanted = tvShowIds.toSet()
        return store.values.filter { it.userId == userId && it.tvShowId in wanted }
            .associate { it.tvShowId to it.copy(stored = TvRating.Stored(it.seasonRatings, it.showScore, it.showRatedAt, it.isPrivate)) }
    }

    override fun findRankedByUserIdWithFilters(
        userId: User.Id,
        genreId: String?,
        limit: Int,
        name: String?,
        ratingCategory: String?,
        tagId: Tag.Id?,
        offset: Int,
    ): List<Pair<Rank, TvRating>> {
        // Mirrors the SQL: a category ranking skips quick ratings, nulls sort last; ranks are overall
        // ranks and the tag filter only narrows the list afterwards.
        val category = RatingCategory.parse(ratingCategory)
        // Ties by rating id, as the SQL's ROW_NUMBER tiebreaker; then a page of `limit` from `offset`.
        return store.values
            .filter { it.userId == userId }
            .filter { category == null || it.rankingScore(category) != null }
            .sortedBy { it.id?.value }
            .sortedByDescending { it.rankingScore(category)?.value ?: Double.NEGATIVE_INFINITY }
            .mapIndexed { index, rating -> Pair(Rank(index + 1), rating) }
            .filter { (_, rating) -> tagId == null || tags?.isTaggedForUser(tagId, userId, MediaType.tvshow, rating.tvShowId.value) == true }
            .drop(offset.coerceAtLeast(0))
            .take(limit)
    }

    override fun save(rating: TvRating) {
        val existing = store.values.find { it.tvShowId == rating.tvShowId && it.userId == rating.userId }
        if (existing == null) {
            val id = rating.id ?: TvRating.Id(idGenerator.getAndIncrement())
            store[id] = rating.copy(id = id, stored = null)
            return
        }
        val changes = TvRatingChanges.of(rating)
        val seasons = existing.seasonRatings
            .filter { it.seasonNumber !in changes.deletedSeasons && changes.savedSeasons.none { s -> s.seasonNumber == it.seasonNumber } }
            .plus(changes.savedSeasons)
            .sortedBy { it.seasonNumber.value }
        val showScore = if (changes.showScoreChanged) rating.showScore else existing.showScore
        val showRatedAt = if (changes.showScoreChanged) rating.showRatedAt else existing.showRatedAt
        store[existing.id!!] = existing.copy(
            seasonRatings = seasons,
            showScore = showScore,
            showRatedAt = showRatedAt,
            isPrivate = if (changes.privacyChanged) rating.isPrivate else existing.isPrivate,
            score = if (seasons.isEmpty()) showScore else Score(seasons.map { it.score.value }.average()),
            stored = null,
        )
    }

    override fun deleteById(tvRatingId: TvRating.Id) {
        if (store[tvRatingId]?.seasonRatings.isNullOrEmpty()) store.remove(tvRatingId)
    }
}
