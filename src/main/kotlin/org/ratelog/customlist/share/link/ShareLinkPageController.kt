package org.ratelog.customlist.share.link

import jakarta.servlet.http.HttpServletResponse
import org.ratelog.annotations.CurrentUser
import org.ratelog.avatar.AvatarRepository
import org.ratelog.avatar.serve.AvatarImageController
import org.ratelog.customlist.share.PreviewResponses
import org.ratelog.customlist.share.ShareMetaFactory
import org.ratelog.customlist.share.SharePaths
import org.ratelog.customlist.share.SharePreviewImages
import org.ratelog.customlist.share.SharedListPage
import org.ratelog.customlist.share.SharedListRepository
import org.ratelog.user.User
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam

/**
 * A list opened through its owner's secret link (fork, private share links 2026-12-07): `GET /s/{token}` and its link
 * preview `GET /s/{token}/preview.png`, open without login (SecurityConfig). The page is the official lists' read-only
 * view ([SharedListPage.renderLink]) with "A list by {owner}"; stored data only (no TMDB or MDBList call). A turned-off,
 * replaced, unknown or malformed token gets the same friendly 404, which says nothing about whether the list exists.
 * The owner is sent to their own list page. Pages are marked `noindex` and never cached, so turning a link off works
 * at once.
 *
 * Profile pictures (user, 2026-12-20: "I want to be able to see prof picture of person on shared list even if im not
 * logged in"): `GET /s/{token}/avatar?v=` serves the list owner's picture, and only theirs, while the link is on. It is
 * scoped to the link on purpose: `/avatar/{userId}` stays signed-in only, so nobody can count ids to collect pictures.
 * Same answer as `/avatar` (stored JPEG, `nosniff`, a year's private cache for the current version, ETag); a turned-off,
 * replaced or unknown link, or an owner with no picture, gets an empty 404.
 */
@Controller
class ShareLinkPageController(
    private val links: ListShareLinkRepository,
    private val page: SharedListPage,
    private val lists: SharedListRepository,
    private val images: SharePreviewImages,
    private val meta: ShareMetaFactory,
    private val messages: MessageSource,
    private val avatars: AvatarRepository,
) {
    @GetMapping("/s/{token}")
    fun open(@PathVariable token: String, @CurrentUser user: User?, model: Model, response: HttpServletResponse): String {
        response.setHeader(ROBOTS_HEADER, ROBOTS)
        val target = find(token)
        if (target != null && user != null && user.id == target.ownerId) return "redirect:/list/${target.listId.value}"
        if (target != null && page.renderLink(target, signedIn = user != null, model, user?.metadataLang, ownerAvatarUrl(target))) {
            return SharedListPage.VIEW
        }
        response.status = HttpServletResponse.SC_NOT_FOUND
        model.addAttribute("signedIn", user != null)
        return GONE_VIEW
    }

    @GetMapping("/s/{token}/preview.png")
    fun preview(
        @PathVariable token: String,
        @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
        response: HttpServletResponse,
    ): ResponseEntity<ByteArray> {
        response.setHeader(ROBOTS_HEADER, ROBOTS)
        val target = find(token) ?: return ResponseEntity.notFound().build()
        val header = lists.header(target.listId) ?: return ResponseEntity.notFound().build()
        val items = lists.items(target.listId, header.ownerLang)
        val version = SharedListPage.previewVersion(header.name, items)
        if (PreviewResponses.matches(ifNoneMatch, version)) return PreviewResponses.notModified(version, CACHE)
        val movies = items.count { it.mediaType == "movie" }
        val subtitle = message("share.description", meta.countText(movies, items.size - movies), message("app.name"))
        // Same image as the list's own preview, so the cache key is the list's (never the token).
        val png = images.image("list:${target.listId.value}:$version", header.name, subtitle, items.map { it.posterPath })
        return PreviewResponses.png(version, png, CACHE)
    }

    @GetMapping("/s/{token}/avatar")
    fun ownerAvatar(
        @PathVariable token: String,
        @RequestParam(value = "v", required = false) v: String?,
        @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
        response: HttpServletResponse,
    ): ResponseEntity<ByteArray> {
        response.setHeader(ROBOTS_HEADER, ROBOTS)
        val target = find(token) ?: return ResponseEntity.notFound().build()
        return AvatarImageController.serve(avatars, target.ownerId, v, ifNoneMatch)
    }

    /** The owner's picture through this link, or null when they have none (the page shows their initial). */
    private fun ownerAvatarUrl(target: ShareLinkTarget): String? =
        avatars.version(target.ownerId)?.let { SharePaths.linkAvatar(target.token, it) }

    /** The list a token opens: well-formed, found by its hash, and (constant-time) the very same token. */
    private fun find(token: String): ShareLinkTarget? {
        if (!ShareLinkToken.isWellFormed(token)) return null
        val target = links.findByTokenHash(ShareLinkToken.hash(token)) ?: return null
        return target.takeIf { ShareLinkToken.sameToken(it.token, token) }
    }

    private fun message(key: String, vararg args: Any): String = messages.getMessage(key, args, LocaleContextHolder.getLocale())

    companion object {
        const val GONE_VIEW = "share-link-gone"
        private const val ROBOTS_HEADER = "X-Robots-Tag"
        private const val ROBOTS = "noindex, nofollow"

        /** Revalidated every time (ETag): a link that was turned off stops showing its preview at once. */
        private val CACHE: CacheControl = CacheControl.noCache().cachePrivate()
    }
}
