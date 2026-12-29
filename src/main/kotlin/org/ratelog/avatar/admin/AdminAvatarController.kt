package org.ratelog.avatar.admin

import org.ratelog.annotations.CurrentUser
import org.ratelog.avatar.AvatarImageError
import org.ratelog.avatar.web.AvatarController
import org.ratelog.avatar.web.AvatarResponse
import org.ratelog.user.User
import org.ratelog.user.adminlist.AdminUsersLinks
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/**
 * Fork (2026-12-28): Admin > Users' picture menu on each card. `POST /admin/users/{id}/avatar` (multipart `file`) and
 * `POST /admin/users/{id}/avatar/delete`, like `/profile/avatar` ([AvatarController]): a plain form post returns to
 * Admin > Users (same search and page) with a flash message; `avatar-upload.js` sends `X-Requested-With: fetch` and gets
 * an [AvatarResponse]. Permissions: [AdminAvatarHandler].
 */
@Controller
class AdminAvatarController(
    private val handler: AdminAvatarHandler,
    private val messages: MessageSource,
) {
    @PostMapping("/admin/users/{id}/avatar")
    fun uploadForm(
        @CurrentUser currentUser: User,
        @PathVariable("id") id: Long,
        @RequestParam("file", required = false) file: MultipartFile?,
        @RequestParam("q", required = false) q: String?,
        @RequestParam("page", required = false) page: String?,
        redirectAttributes: RedirectAttributes,
    ): String {
        handler.upload(AdminSetAvatar(currentUser, User.Id(id), file?.bytes ?: ByteArray(0))).fold(
            { redirectAttributes.addFlashAttribute("error", errorKey(it)) },
            { redirectAttributes.addFlashAttribute("success", AvatarController.SAVED) },
        )
        return AdminUsersLinks.redirect(q, page)
    }

    @PostMapping("/admin/users/{id}/avatar", headers = ["X-Requested-With=fetch"])
    @ResponseBody
    fun uploadJson(
        @CurrentUser currentUser: User,
        @PathVariable("id") id: Long,
        @RequestParam("file", required = false) file: MultipartFile?,
    ): ResponseEntity<AvatarResponse> =
        handler.upload(AdminSetAvatar(currentUser, User.Id(id), file?.bytes ?: ByteArray(0))).fold(
            { error -> ResponseEntity.status(status(error)).body(AvatarResponse(false, null, text(errorKey(error)))) },
            { ResponseEntity.ok(AvatarResponse(true, it.url, text(AvatarController.SAVED), it.storedBytes)) },
        )

    @PostMapping("/admin/users/{id}/avatar/delete")
    fun removeForm(
        @CurrentUser currentUser: User,
        @PathVariable("id") id: Long,
        @RequestParam("q", required = false) q: String?,
        @RequestParam("page", required = false) page: String?,
        redirectAttributes: RedirectAttributes,
    ): String {
        handler.remove(AdminRemoveAvatar(currentUser, User.Id(id))).fold(
            { redirectAttributes.addFlashAttribute("error", errorKey(it)) },
            { redirectAttributes.addFlashAttribute("success", AvatarController.REMOVED) },
        )
        return AdminUsersLinks.redirect(q, page)
    }

    @PostMapping("/admin/users/{id}/avatar/delete", headers = ["X-Requested-With=fetch"])
    @ResponseBody
    fun removeJson(@CurrentUser currentUser: User, @PathVariable("id") id: Long): ResponseEntity<AvatarResponse> =
        handler.remove(AdminRemoveAvatar(currentUser, User.Id(id))).fold(
            { error -> ResponseEntity.status(status(error)).body(AvatarResponse(false, null, text(errorKey(error)))) },
            { ResponseEntity.ok(AvatarResponse(true, null, text(AvatarController.REMOVED))) },
        )

    private fun text(key: String): String = messages.getMessage(key, null, key, LocaleContextHolder.getLocale()) ?: key

    companion object {
        fun errorKey(error: AdminAvatarError): String = when (error) {
            AdminAvatarError.Forbidden -> "admin.error.forbidden"
            AdminAvatarError.UserNotFound -> "admin.error.user.not.found"
            is AdminAvatarError.Image -> AvatarController.errorKey(error.error)
        }

        fun status(error: AdminAvatarError): HttpStatus = when (error) {
            AdminAvatarError.Forbidden -> HttpStatus.FORBIDDEN
            AdminAvatarError.UserNotFound -> HttpStatus.NOT_FOUND
            is AdminAvatarError.Image -> if (error.error is AvatarImageError.Busy) HttpStatus.SERVICE_UNAVAILABLE else HttpStatus.BAD_REQUEST
        }
    }
}
