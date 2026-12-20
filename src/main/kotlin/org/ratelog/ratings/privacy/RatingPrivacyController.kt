package org.ratelog.ratings.privacy

import jakarta.servlet.http.HttpServletRequest
import org.ratelog.MediaType
import org.ratelog.annotations.CurrentUser
import org.ratelog.api.media.MediaImporter
import org.ratelog.user.User
import org.ratelog.watchlist.seen.BackPath
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/** What the ★ picker's Private box gets back (`fetch`). */
data class RatingPrivacyResponse(
    val ok: Boolean,
    val isPrivate: Boolean,
    /** Localized, for the toast. */
    val message: String,
)

/**
 * Fork (2026-12-19): the ★ picker's "Private" box on a title you have already rated (static/tile-rate.js) flips the
 * rating's privacy at once, whatever kind of rating it is (quick, detailed, by season).
 * POST /rating/privacy (`tmdbId`, `type` movie | tv, `private` true | false, optional `back`). With the header
 * `X-Requested-With: fetch` it answers [RatingPrivacyResponse]; a plain post redirects back with a flash message.
 */
@Controller
class RatingPrivacyController(
    private val mediaImporter: MediaImporter,
    private val handler: SetRatingPrivacyHandler,
    private val messages: MessageSource,
) {
    @PostMapping("/rating/privacy")
    fun set(
        @CurrentUser user: User,
        @RequestParam("tmdbId") tmdbId: Int,
        @RequestParam("type", required = false) type: String?,
        @RequestParam("private", required = false) privateParam: String?,
        @RequestParam("back", required = false) back: String?,
        request: HttpServletRequest,
        redirectAttributes: RedirectAttributes,
    ): String {
        val outcome = outcome(user, tmdbId, type, privateParam)
        if (outcome.ok) redirectAttributes.addFlashAttribute("success", if (outcome.isPrivate) "rating.private.done.on.plain" else "rating.private.done.off.plain")
        else redirectAttributes.addFlashAttribute("error", outcome.key)
        val titlePath = if (mediaTypeOf(type) == MediaType.tvshow) "/tv/$tmdbId" else "/movie/$tmdbId"
        return "redirect:" + BackPath.resolve(back, request.getHeader("Referer"), titlePath)
    }

    @PostMapping("/rating/privacy", headers = ["X-Requested-With=fetch"])
    @ResponseBody
    fun setJson(
        @CurrentUser user: User,
        @RequestParam("tmdbId") tmdbId: Int,
        @RequestParam("type", required = false) type: String?,
        @RequestParam("private", required = false) privateParam: String?,
    ): ResponseEntity<RatingPrivacyResponse> {
        val outcome = outcome(user, tmdbId, type, privateParam)
        val body = RatingPrivacyResponse(outcome.ok, outcome.isPrivate, message(outcome.key, outcome.title))
        return ResponseEntity.status(outcome.status).body(body)
    }

    private data class Outcome(val ok: Boolean, val isPrivate: Boolean, val key: String, val title: String, val status: HttpStatus)

    private fun outcome(user: User, tmdbId: Int, type: String?, privateParam: String?): Outcome {
        val mediaType = mediaTypeOf(type)
        val wanted = RatingPrivacyParam.parse(privateParam)
        if (tmdbId <= 0 || mediaType == null || wanted == null) return Outcome(false, false, "status.error.invalid", "", HttpStatus.BAD_REQUEST)
        // Only a title saved locally can have a rating.
        val media = mediaImporter.findLocal(tmdbId, mediaType, user.metadataLang)
            ?: return Outcome(false, false, "rating.private.error.not.rated", "", HttpStatus.NOT_FOUND)
        return handler.handle(SetRatingPrivacy(user.id!!, mediaType, media.id, wanted)).fold(
            { Outcome(false, false, "rating.private.error.not.rated", media.title, HttpStatus.NOT_FOUND) },
            { Outcome(true, wanted, if (wanted) "rating.private.done.on" else "rating.private.done.off", media.title, HttpStatus.OK) },
        )
    }

    private fun mediaTypeOf(type: String?): MediaType? = when (type?.trim()?.lowercase()) {
        null, "movie" -> MediaType.movie
        "tv", "tvshow" -> MediaType.tvshow
        else -> null
    }

    private fun message(key: String, title: String): String =
        messages.getMessage(key, arrayOf(title), key, LocaleContextHolder.getLocale()) ?: key
}
