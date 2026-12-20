package org.ratelog.tvshow.rating.addseason

import org.ratelog.Score
import org.ratelog.ratings.privacy.RatingPrivacyParam
import org.ratelog.SeasonNumber
import org.ratelog.annotations.CurrentUser
import org.ratelog.tvshow.TvShow
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

@Controller
class AddSeasonRatingController(
    private val handler: AddSeasonRatingHandler,
) {

    @PostMapping("/tv/rate")
    fun saveRating(
        @CurrentUser user: User,
        @RequestParam("tvShowId") tvShowId: Long,
        @RequestParam("tmdbId") tmdbId: Int,
        @RequestParam("seasonNumber") seasonNumber: Int,
        @RequestParam("directing", required = false) directing: Double?,
        @RequestParam("cinematography", required = false) cinematography: Double?,
        @RequestParam("acting", required = false) acting: Double?,
        @RequestParam("soundtrack", required = false) soundtrack: Double?,
        @RequestParam("screenplay", required = false) screenplay: Double?,
        @RequestParam("score", required = false) score: Double?,
        @RequestParam("reviewTitle", required = false) reviewTitle: String?,
        @RequestParam("reviewText", required = false) reviewText: String?,
        @RequestParam("private", required = false) privateParam: String?,
        redirectAttributes: RedirectAttributes
    ): String =
        AddSeasonRating(
            tvShowId = TvShow.Id(tvShowId),
            seasonNumber = seasonNumber.let(::SeasonNumber),
            userId = user.id!!,
            directing = directing?.let(::Score),
            cinematography = cinematography?.let(::Score),
            acting = acting?.let(::Score),
            soundtrack = soundtrack?.let(::Score),
            screenplay = screenplay?.let(::Score),
            reviewTitle = reviewTitle?.takeIf { it.isNotBlank() },
            reviewText = reviewText?.takeIf { it.isNotBlank() },
            score = score?.let(::Score),
            isPrivate = RatingPrivacyParam.parse(privateParam),
        ).let(handler::handle)
            .mapLeft(::mapError)
            .fold(
                {
                    redirectAttributes.addFlashAttribute("error", it)
                    "redirect:/tv/${tmdbId}"
                },
                {
                    redirectAttributes.addFlashAttribute("success", "success.rating.saved")
                    "redirect:/tv/${tmdbId}"
                }
            )

    private fun mapError(error: AddSeasonRatingHandlerError): String = when (error) {
        AddSeasonRatingHandlerError.InvalidRatingValue -> "error.rating.invalid"
        AddSeasonRatingHandlerError.InvalidRatingCombination -> "error.rating.combination"
        AddSeasonRatingHandlerError.RatingAlreadyExists -> "error.rating.exists.season"
        AddSeasonRatingHandlerError.TvShowNotFound -> "error.load.tvshow"
        AddSeasonRatingHandlerError.InvalidReviewTitle -> "error.review.title.invalid"
        AddSeasonRatingHandlerError.InvalidReviewText -> "error.review.text.invalid"
    }
}
