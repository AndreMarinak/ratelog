package org.ratelog.avatar.web

import org.ratelog.annotations.CurrentUser
import org.ratelog.avatar.AvatarImageError
import org.ratelog.avatar.remove.RemoveAvatar
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.upload.UploadAvatar
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.user.User
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/** What `avatar-upload.js` gets back: the new URL (null after a removal) and the toast's text. */
data class AvatarResponse(val ok: Boolean, val url: String?, val message: String, val storedBytes: Int? = null)

/**
 * Fork (profile pictures, 2026-12-19): change or remove your own picture from your profile page.
 * `POST /profile/avatar` (multipart `file`) and `POST /profile/avatar/remove`. A plain form post (no JavaScript) goes
 * back to the profile with a flash message; `avatar-upload.js` sends `X-Requested-With: fetch` and gets [AvatarResponse].
 * With JavaScript the browser has already shrunk the photo to 512 px (a few dozen KB); without it the original (up to the
 * 2 MB multipart limit) is shrunk here. Either way the server decides the type, size and output ([AvatarImages]).
 */
@Controller
class AvatarController(
    private val upload: UploadAvatarHandler,
    private val remove: RemoveAvatarHandler,
    private val messages: MessageSource,
) {
    @PostMapping("/profile/avatar")
    fun uploadForm(
        @CurrentUser user: User,
        @RequestParam("file", required = false) file: MultipartFile?,
        redirectAttributes: RedirectAttributes,
    ): String {
        upload.handle(UploadAvatar(user.id!!, file?.bytes ?: ByteArray(0))).fold(
            { redirectAttributes.addFlashAttribute("error", errorKey(it)) },
            { redirectAttributes.addFlashAttribute("success", SAVED) },
        )
        return "redirect:/profile/${user.id!!.value}"
    }

    @PostMapping("/profile/avatar", headers = ["X-Requested-With=fetch"])
    @ResponseBody
    fun uploadJson(
        @CurrentUser user: User,
        @RequestParam("file", required = false) file: MultipartFile?,
    ): ResponseEntity<AvatarResponse> =
        upload.handle(UploadAvatar(user.id!!, file?.bytes ?: ByteArray(0))).fold(
            { error ->
                val status = if (error is AvatarImageError.Busy) HttpStatus.SERVICE_UNAVAILABLE else HttpStatus.BAD_REQUEST
                ResponseEntity.status(status).body(AvatarResponse(false, null, text(errorKey(error))))
            },
            { ResponseEntity.ok(AvatarResponse(true, it.url, text(SAVED), it.storedBytes)) },
        )

    @PostMapping("/profile/avatar/remove")
    fun removeForm(@CurrentUser user: User, redirectAttributes: RedirectAttributes): String {
        remove.handle(RemoveAvatar(user.id!!))
        redirectAttributes.addFlashAttribute("success", REMOVED)
        return "redirect:/profile/${user.id!!.value}"
    }

    @PostMapping("/profile/avatar/remove", headers = ["X-Requested-With=fetch"])
    @ResponseBody
    fun removeJson(@CurrentUser user: User): AvatarResponse {
        remove.handle(RemoveAvatar(user.id!!))
        return AvatarResponse(true, null, text(REMOVED))
    }

    private fun text(key: String): String = messages.getMessage(key, null, key, LocaleContextHolder.getLocale()) ?: key

    companion object {
        const val SAVED = "avatar.saved"
        const val REMOVED = "avatar.removed"

        fun errorKey(error: AvatarImageError): String = when (error) {
            AvatarImageError.Empty -> "avatar.error.empty"
            AvatarImageError.UnsupportedType -> "avatar.error.type"
            is AvatarImageError.TooLarge -> "avatar.error.dimensions"
            AvatarImageError.Unreadable -> "avatar.error.unreadable"
            AvatarImageError.Busy -> "avatar.error.busy"
        }
    }
}
