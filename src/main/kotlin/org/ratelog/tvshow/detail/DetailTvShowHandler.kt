package org.ratelog.tvshow.detail

import arrow.core.Either
import arrow.core.raise.either
import org.ratelog.Genre
import org.ratelog.Lang
import org.ratelog.TmdbId
import org.ratelog.WatchProviders
import org.ratelog.WatchRegion
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListRepository
import org.ratelog.tvshow.TvDescriptionRepository
import org.ratelog.tvshow.TvShowRepository
import org.ratelog.tmdb.TmdbClient
import org.ratelog.tvshow.rating.TvRatingRepository
import org.ratelog.user.User
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionOperations

data class GetTvShowDetail(
    val userId: User.Id,
    val tmdbId: TmdbId,
    val lang: Lang,
    )

data class GetTvShowDetailResult(
    val id: Long,
    val tmdbId: Int,
    val title: String,
    val originalTitle: String,
    val overview: String?,
    val releaseDate: String?,
    val firstAirYear: Int?,
    val posterPath: String?,
    val tmdbVoteAverage: Double?,
    val genres: List<Genre>,
    val status: String?,
    val lastSeasonNumber: Int?,
    val lastSeasonAirDate: String?,
    val nextSeasonAirDate: String?,
    val seasons: List<SeasonInfo>,
    val overallScore: Double?,
    /** Fork: the whole-show score (used as [overallScore] only while no season is rated). */
    val showScore: Double?,
    /** Fork: how many seasons are rated; with any, [overallScore] is their average. */
    val ratedSeasonCount: Int,
    /** Fork (2026-12-19): the user's rating of the show (whole show and seasons) is private. */
    val privateRating: Boolean = false,
    val isRated: Boolean,
    val isFollowed: Boolean,
    val userLists: List<CustomList>,
    val watchProviders: WatchProviders?,
)

data class SeasonInfo(
    val seasonNumber: Int,
    val rating: SeasonRatingInfo?,
)

/** Category fields are null for a quick rating ([quickRating]). */
data class SeasonRatingInfo(
    val seasonNumber: Int,
    val directing: Double?,
    val cinematography: Double?,
    val acting: Double?,
    val soundtrack: Double?,
    val screenplay: Double?,
    val score: Double,
    val quickRating: Boolean,
    val reviewTitle: String?,
    val reviewText: String?,
)

@Component
class DetailTvShowHandler(
    private val tmdbClient: TmdbClient,
    private val tvShowRepository: TvShowRepository,
    private val tvDescriptionRepository: TvDescriptionRepository,
    private val tvRatingRepository: TvRatingRepository,
    private val customListRepository: CustomListRepository,
    private val transactions: TransactionOperations,
) {
    /**
     * Fork (2026-12-06): no method-wide transaction. TMDB is asked first, holding no database connection; the show and
     * its translations are then saved in one short transaction, and the reads run on their own.
     */
    fun handle(query: GetTvShowDetail): Either<DetailTvShowHandlerError, GetTvShowDetailResult> = either {
        val tmdbShow = tmdbClient.tvShowDetails(query.tmdbId)
            .mapLeft { DetailTvShowHandlerError.TvShowNotFound }
            .bind()

        val show = query.tmdbId.let(tvShowRepository::findByTmdbId)
        val tmdbId = show?.tmdbId ?: tmdbShow.tmdbId
        val translations = if (tvDescriptionRepository.existsAnyByTmdbId(tmdbId)) null
        else tmdbClient.tvTranslations(tmdbId, (show ?: tmdbShow).originalName).getOrNull()

        val savedShow = if (show != null && translations == null) show else transactions.execute {
            val saved = tvShowRepository.findByTmdbId(query.tmdbId) ?: tvShowRepository.save(tmdbShow)
            if (translations != null && !tvDescriptionRepository.existsAnyByTmdbId(saved.tmdbId)) {
                tvDescriptionRepository.saveAll(translations)
            }
            saved
        }!!

        val description = tvDescriptionRepository.findByTmdbIdAndLang(savedShow.tmdbId, query.lang)
        val title = description?.name?.value ?: savedShow.originalName.value
        val overview = description?.overview?.value

        val rating = tvRatingRepository.findByTvShowIdAndUserId(savedShow.id!!, query.userId)
        val isFollowed = tvShowRepository.isFollowed(query.userId, savedShow.id)
        val ratingMap = rating?.seasonRatings?.associateBy { it.seasonNumber.value } ?: emptyMap()

        val lastSeason = savedShow.lastSeasonNumber ?: 0
        val seasons = (1..lastSeason)
            .map { seasonNumber ->
                val seasonRating = ratingMap[seasonNumber]
                val ratingInfo = seasonRating?.let { sr ->
                    SeasonRatingInfo(
                        seasonNumber = sr.seasonNumber.value,
                        directing = sr.directing?.value,
                        cinematography = sr.cinematography?.value,
                        acting = sr.acting?.value,
                        soundtrack = sr.soundtrack?.value,
                        screenplay = sr.screenplay?.value,
                        score = sr.score.value,
                        quickRating = sr.isQuick,
                        reviewTitle = sr.review?.title?.value,
                        reviewText = sr.review?.text?.value,
                    )
                }
                SeasonInfo(
                    seasonNumber = seasonNumber,
                    rating = ratingInfo,
                )
            }

        val userLists = customListRepository.findByUserId(query.userId)
        val watchProviders = tmdbClient.tvWatchProviders(savedShow.tmdbId, WatchRegion.fromLang(query.lang)).getOrNull()

        GetTvShowDetailResult(
            id = savedShow.id.value,
            tmdbId = savedShow.tmdbId.value,
            title = title,
            originalTitle = savedShow.originalName.value,
            overview = overview,
            releaseDate = savedShow.firstAirDate?.toString(),
            firstAirYear = savedShow.firstAirYear,
            posterPath = savedShow.posterPath?.value,
            tmdbVoteAverage = savedShow.tmdbVoteAverage,
            genres = savedShow.genres,
            status = savedShow.status?.value,
            lastSeasonNumber = savedShow.lastSeasonNumber,
            lastSeasonAirDate = savedShow.lastSeasonAirDate?.toString(),
            nextSeasonAirDate = savedShow.nextSeasonAirDate?.toString(),
            seasons = seasons,
            overallScore = rating?.score?.value,
            showScore = rating?.showScore?.value,
            ratedSeasonCount = rating?.seasonRatings?.size ?: 0,
            privateRating = rating?.isPrivate ?: false,
            isRated = rating?.isRated == true,
            isFollowed = isFollowed,
            userLists = userLists,
            watchProviders = watchProviders,
        )
    }
}
