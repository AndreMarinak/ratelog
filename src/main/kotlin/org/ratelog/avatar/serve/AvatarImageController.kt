package org.ratelog.avatar.serve

import org.ratelog.avatar.AvatarRepository
import org.ratelog.user.User
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import java.util.concurrent.TimeUnit

/**
 * Fork (profile pictures, 2026-12-19): `GET /avatar/{userId}?v=<version>`. Who can see a picture follows who can see a
 * profile: any signed-in account (every profile and the Community People list are open to all accounts); signed-out
 * visitors get the login redirect like every other page (SecurityConfig's `anyRequest().authenticated()`), so share
 * links never expose a picture. The current version's URL is cached by the browser for a year (`private`: only that
 * browser, `immutable`: a new picture gets a new `?v=`); a stale or missing `v` gets the current picture, revalidated
 * by ETag. Always `image/jpeg` (the server's own re-encoding) with `nosniff`. Read from the database on each miss, no
 * in-memory copy (the pictures are about 15 KB and the browser keeps them).
 */
@Controller
class AvatarImageController(private val avatars: AvatarRepository) {

    @GetMapping("/avatar/{userId}")
    fun avatar(
        @PathVariable userId: Long,
        @RequestParam(value = "v", required = false) v: String?,
        @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
    ): ResponseEntity<ByteArray> = serve(avatars, User.Id(userId), v, ifNoneMatch)

    companion object {
        val LONG: CacheControl = CacheControl.maxAge(365, TimeUnit.DAYS).cachePrivate().immutable()
        val REVALIDATE: CacheControl = CacheControl.noCache().cachePrivate()

        /** Shared with the API's `GET /api/v1/me/avatar`. */
        fun serve(avatars: AvatarRepository, userId: User.Id, v: String?, ifNoneMatch: String?): ResponseEntity<ByteArray> {
            val stored = avatars.find(userId) ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).build()
            val cache = if (v == stored.version) LONG else REVALIDATE
            val etag = "\"${stored.version}\""
            if (ifNoneMatch != null && ifNoneMatch.split(',').any { it.trim().removePrefix("W/") == etag }) {
                return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cache).build()
            }
            return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(cache)
                .eTag(etag)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(stored.bytes)
        }
    }
}
