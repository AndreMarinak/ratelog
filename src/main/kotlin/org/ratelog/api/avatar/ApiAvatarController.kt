package org.ratelog.api.avatar

import org.ratelog.annotations.CurrentUser
import org.ratelog.api.ApiException
import org.ratelog.api.badRequest
import org.ratelog.avatar.AvatarImageError
import org.ratelog.avatar.AvatarImages
import org.ratelog.avatar.AvatarRepository
import org.ratelog.avatar.remove.RemoveAvatar
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.serve.AvatarImageController
import org.ratelog.avatar.upload.UploadAvatar
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.user.User
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class ApiAvatarResponse(val avatarUrl: String, val version: String, val bytes: Int, val size: Int = AvatarImages.SIZE)

/**
 * Fork (profile pictures, 2026-12-19): your own picture through the API. `PUT /api/v1/me/avatar` takes the raw image as
 * the body (a JPEG or PNG; the type is read from the bytes, the `Content-Type` header is ignored), up to the API's 1 MB
 * body cap ([org.ratelog.api.ApiBodyLimitFilter]); `GET` returns the stored 256 px JPEG; `DELETE` removes it.
 * `avatarUrl` is the web address the site's pages use (a signed-in browser session can load it; API clients use `GET`).
 */
@RestController
@RequestMapping("/api/v1/me/avatar")
class ApiAvatarController(
    private val upload: UploadAvatarHandler,
    private val remove: RemoveAvatarHandler,
    private val avatars: AvatarRepository,
) {
    @GetMapping
    fun get(
        @CurrentUser user: User,
        @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
    ): ResponseEntity<ByteArray> {
        val response = AvatarImageController.serve(avatars, user.id!!, null, ifNoneMatch)
        if (response.statusCode == HttpStatus.NOT_FOUND) throw ApiException(HttpStatus.NOT_FOUND, "not_found", "You have no profile picture")
        return response
    }

    @PutMapping
    fun put(@CurrentUser user: User, @RequestBody(required = false) body: ByteArray?): ApiAvatarResponse =
        upload.handle(UploadAvatar(user.id!!, body ?: ByteArray(0))).fold(
            { throw toApi(it) },
            { ApiAvatarResponse(it.url, it.version, it.storedBytes) },
        )

    @DeleteMapping
    fun delete(@CurrentUser user: User): ResponseEntity<Void> {
        remove.handle(RemoveAvatar(user.id!!))
        return ResponseEntity.noContent().build()
    }

    private fun toApi(error: AvatarImageError): ApiException = when (error) {
        AvatarImageError.Empty -> badRequest("invalid_image", "Send the image as the request body")
        AvatarImageError.UnsupportedType -> badRequest("unsupported_image", "Only JPEG and PNG images are accepted")
        is AvatarImageError.TooLarge -> badRequest(
            "image_too_large",
            "The image is ${error.width} x ${error.height} pixels; at most ${AvatarImages.MAX_SIDE} on each side",
        )
        AvatarImageError.Unreadable -> badRequest("invalid_image", "The image could not be read")
        AvatarImageError.Busy -> ApiException(HttpStatus.SERVICE_UNAVAILABLE, "busy", "Busy processing other pictures; try again in a few seconds")
    }
}
