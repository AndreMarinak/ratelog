package org.ratelog.ratings.privacy

import arrow.core.Either
import arrow.core.raise.either
import org.ratelog.MediaType
import org.ratelog.movie.Movie
import org.ratelog.movie.rating.RatingRepository
import org.ratelog.tvshow.TvShow
import org.ratelog.tvshow.rating.TvRatingRepository
import org.ratelog.user.User
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Fork (2026-12-19): make one of your ratings private or public, without touching its scores. */
data class SetRatingPrivacy(
    val userId: User.Id,
    val mediaType: MediaType,
    /** The local id (movies.id / tv.id). */
    val mediaId: Long,
    val isPrivate: Boolean,
)

sealed interface SetRatingPrivacyError {
    /** You haven't rated this title (a show: neither a season nor the whole show). */
    data object NotRated : SetRatingPrivacyError
}

/**
 * Private ratings (user, 2026-12-19: "Allow checkbox for rating to be private"). A private rating still counts everywhere
 * for its owner; everyone else stops seeing it at once (the Community feed, profiles and People counts are read live
 * from the ratings, see docs/decisions/ratings.md). A show has one flag for its whole-show score and all its seasons.
 * Used by the ★ picker's Private box on a rated title and by `PATCH /api/v1/ratings/{type}/{tmdbId}`; the rate forms
 * send the box with the scores instead (the `isPrivate` of each rating command).
 */
@Component
class SetRatingPrivacyHandler(
    private val ratingRepository: RatingRepository,
    private val tvRatingRepository: TvRatingRepository,
) {
    @Transactional
    fun handle(command: SetRatingPrivacy): Either<SetRatingPrivacyError, Unit> = either {
        when (command.mediaType) {
            MediaType.movie -> {
                val rating = ratingRepository.findByMovieIdAndUserId(Movie.Id(command.mediaId), command.userId)
                    ?: raise(SetRatingPrivacyError.NotRated)
                if (rating.isPrivate != command.isPrivate) ratingRepository.save(rating.copy(isPrivate = command.isPrivate))
            }
            MediaType.tvshow -> {
                val rating = tvRatingRepository.findByTvShowIdAndUserId(TvShow.Id(command.mediaId), command.userId)
                    ?.takeIf { it.isRated }
                    ?: raise(SetRatingPrivacyError.NotRated)
                if (rating.isPrivate != command.isPrivate) tvRatingRepository.save(rating.withPrivacy(command.isPrivate))
            }
        }
    }
}
