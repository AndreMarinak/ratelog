package org.ratelog.tvshow.detail

import org.ratelog.TmdbId
import org.ratelog.annotations.CurrentUser
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

data class TvShowDetailResponse(
    val id: Long,
    val tmdbId: Int,
    val name: String,
    val overview: String?,
    val firstAirYear: Int?,
    val posterPath: String?,
    val tmdbVoteAverage: Double?,
    val genres: List<Int>,
    val seasons: List<SeasonResponse>,
    val overallScore: Double?,
    val isFollowed: Boolean,
    val hasRating: Boolean,
    /** Fork: the whole-show score, kept but unused while seasons are rated. */
    val showScore: Double? = null,
    /** Fork: rated seasons; with any, [overallScore] is "Average of N seasons". */
    val ratedSeasonCount: Int = 0,
    /** Fork (2026-12-19): your rating of the show is private; it covers the whole-show score and every season. */
    val privateRating: Boolean = false,
) {
    /** Fork: at least one season is rated, so the overall score is their average. */
    val ratedBySeason: Boolean get() = ratedSeasonCount > 0
}

data class SeasonResponse(
    val seasonNumber: Int,
    val hasRating: Boolean,
    val directing: Double?,
    val cinematography: Double?,
    val acting: Double?,
    val soundtrack: Double?,
    val screenplay: Double?,
    val score: Double?,
    val quickRating: Boolean,
    val reviewTitle: String?,
    val reviewText: String?,
)

@Controller
class DetailTvShowController(
    private val handler: DetailTvShowHandler,
) {

    @GetMapping("/tv/{id}")
    fun detailPage(
        @CurrentUser user: User,
        @PathVariable("id") tmdbId: Int,
        model: Model
    ): String =
        GetTvShowDetail(
            userId = user.id!!,
            tmdbId = TmdbId(tmdbId),
            lang = user.metadataLang,
            )
            .let(handler::handle)
            .fold(
                {
                    model.addAttribute("error", "error.load.tvshow")
                    "tvshow-detail"
                },
                { detail ->
                    model.addAttribute("show", buildResponse(detail))
                    model.addAttribute("userLists", detail.userLists)
                    model.addAttribute("watchProviders", detail.watchProviders)
                    "tvshow-detail"
                }
            )

    private fun buildResponse(result: GetTvShowDetailResult): TvShowDetailResponse =
        TvShowDetailResponse(
            id = result.id,
            tmdbId = result.tmdbId,
            name = result.title,
            overview = result.overview,
            firstAirYear = result.firstAirYear,
            posterPath = result.posterPath,
            tmdbVoteAverage = result.tmdbVoteAverage,
            genres = result.genres.map { it.tmdbId },
            seasons = result.seasons.map { s ->
                SeasonResponse(
                    seasonNumber = s.seasonNumber,
                    hasRating = s.rating != null,
                    directing = s.rating?.directing,
                    cinematography = s.rating?.cinematography,
                    acting = s.rating?.acting,
                    soundtrack = s.rating?.soundtrack,
                    screenplay = s.rating?.screenplay,
                    score = s.rating?.score,
                    quickRating = s.rating?.quickRating ?: false,
                    reviewTitle = s.rating?.reviewTitle,
                    reviewText = s.rating?.reviewText,
                )
            },
            overallScore = result.overallScore,
            isFollowed = result.isFollowed,
            hasRating = result.isRated,
            showScore = result.showScore,
            ratedSeasonCount = result.ratedSeasonCount,
            privateRating = result.privateRating,
        )
}
