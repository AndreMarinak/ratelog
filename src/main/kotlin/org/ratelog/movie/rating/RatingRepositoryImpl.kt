package org.ratelog.movie.rating

import org.ratelog.Rank
import org.ratelog.Review
import org.ratelog.ReviewText
import org.ratelog.ReviewTitle
import org.ratelog.Score
import org.ratelog.movie.Movie
import org.ratelog.tag.Tag
import org.ratelog.user.User
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class RatingRepositoryImpl(
        private val ratingDAO: RatingDAO,
    ) : RatingRepository {
    override fun findByMovieIdAndUserId(movieId: Movie.Id, userId: User.Id): Rating? =
        ratingDAO.findFirstByMovieIdAndUserId(movieId.value, userId.value)?.toDomain()

    override fun findByMovieIdsAndUserId(movieIds: Collection<Movie.Id>, userId: User.Id): Map<Movie.Id, Rating> =
        movieIds.map { it.value }.distinct().chunked(IN_CHUNK)
            .flatMap { ratingDAO.findByUserIdAndMovieIds(userId.value, it) }
            .associate { Movie.Id(it.movieId) to it.toDomain() }

    /** A new rating is an upsert (fork, 2026-12-06): two overlapping first saves end as one rating, the later score. */
    override fun save(rating: Rating) {
        val e = rating.toEntity()
        if (e.id != null) ratingDAO.save(e)
        else ratingDAO.upsert(
            e.movieId, e.userId, e.directing, e.cinematography, e.acting, e.soundtrack, e.screenplay,
            e.createdAtEpochMs, e.score, e.reviewTitle, e.reviewText, e.isPrivate,
        )
    }

    override fun deleteById(ratingId: Rating.Id) {
        ratingDAO.deleteById(ratingId.value)
    }

    override fun findRankedByUserIdWithFilters(
        userId: User.Id, genreId: String?, limit: Int, name: String?, ratingCategory: String?, tagId: Tag.Id?, offset: Int
    ): List<Pair<Rank, Rating>> =
        ratingDAO.findRankedRows(userId.value, genreId, name, limit, ratingCategory, tagId?.value, offset.coerceAtLeast(0))
            .map { Rank(it.rank.toInt()) to it.toDomain() }

    private fun RatingEntity.toDomain(): Rating {
        return Rating(
            id = id?.let { Rating.Id(it) },
            movieId = movieId.let(Movie::Id),
            userId = userId.let(User::Id),
            directing = directing?.let(::Score),
            cinematography = cinematography?.let(::Score),
            acting = acting?.let(::Score),
            soundtrack = soundtrack?.let(::Score),
            screenplay = screenplay?.let(::Score),
            createdAt = Instant.ofEpochMilli(createdAtEpochMs),
            score = score?.let(::Score),
            review = toReview(reviewTitle, reviewText),
            isPrivate = isPrivate,
        )
    }

    private fun RatedMovieRow.toDomain(): Rating {
        return Rating(
            id = id?.let { Rating.Id(it) },
            movieId = movieId.let(Movie::Id),
            userId = userId.let(User::Id),
            directing = directing?.let(::Score),
            cinematography = cinematography?.let(::Score),
            acting = acting?.let(::Score),
            soundtrack = soundtrack?.let(::Score),
            screenplay = screenplay?.let(::Score),
            createdAt = Instant.ofEpochMilli(createdAtEpochMs),
            score = score?.let(::Score),
            review = toReview(reviewTitle, reviewText),
            isPrivate = isPrivate,
        )
    }

    private fun Rating.toEntity(): RatingEntity {
        return RatingEntity(
            id = id?.value,
            movieId = movieId.value,
            userId = userId.value,
            directing = directing?.value,
            cinematography = cinematography?.value,
            acting = acting?.value,
            soundtrack = soundtrack?.value,
            screenplay = screenplay?.value,
            createdAtEpochMs = createdAt.toEpochMilli(),
            score = score?.value,
            reviewTitle = review?.title?.value,
            reviewText = review?.text?.value,
            isPrivate = isPrivate,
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
