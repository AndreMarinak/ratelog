package org.ratelog.tvshow.rating.updateseason

import org.ratelog.SeasonNumber
import org.ratelog.ratings.privacy.RatingPrivacyParam
import org.ratelog.annotations.CurrentUser
import org.ratelog.tvshow.TvShow
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

@Controller
class UpdateSeasonRatingController(
    private val handler: UpdateSeasonRatingHandler,
) {

    @PostMapping("/tv/rate/update")
    fun updateRating(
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
        UpdateSeasonRating(
            tvShowId = TvShow.Id(tvShowId),
            seasonNumber = seasonNumber.let(::SeasonNumber),
            userId = user.id!!,
            directing = directing,
            cinematography = cinematography,
            acting = acting,
            soundtrack = soundtrack,
            screenplay = screenplay,
            reviewTitle = reviewTitle?.takeIf { it.isNotBlank() },
            reviewText = reviewText?.takeIf { it.isNotBlank() },
            score = score,
            isPrivate = RatingPrivacyParam.parse(privateParam),
        ).let(handler::handle)
            .mapLeft(::mapError)
            .fold(
                {
                    redirectAttributes.addFlashAttribute("error", it)
                    "redirect:/tv/${tmdbId}"
                },
                {
                    redirectAttributes.addFlashAttribute("success", "success.rating.updated")
                    "redirect:/tv/${tmdbId}"
                }
            )

    private fun mapError(error: UpdateSeasonRatingHandlerError): String = when (error) {
        UpdateSeasonRatingHandlerError.InvalidRatingValue -> "error.rating.invalid"
        UpdateSeasonRatingHandlerError.InvalidRatingCombination -> "error.rating.combination"
        UpdateSeasonRatingHandlerError.RatingNotFound,
        UpdateSeasonRatingHandlerError.SeasonRatingNotFound -> "error.rating.update.failed"
        UpdateSeasonRatingHandlerError.InvalidReviewTitle -> "error.review.title.invalid"
        UpdateSeasonRatingHandlerError.InvalidReviewText -> "error.review.text.invalid"
    }
}
