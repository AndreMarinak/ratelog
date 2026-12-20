package org.ratelog.customlist.share

import org.ratelog.customlist.CustomList
import org.ratelog.customlist.share.link.ShareLinkUrl
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.security.MessageDigest

/**
 * A shareable page's link preview (Open Graph + Twitter card tags, `fragments/share.html :: meta`) and its Share button
 * (`:: button`). URLs are absolute: link unfurlers need them, and behind Railway's proxy the request already carries the
 * public https host (`X-Forwarded-Proto` / `-Host`, trusted by `ProxyHeadersConfig`).
 */
data class ShareMeta(
    /** "IMDb Top 250": og:title, the share sheet's title. */
    val title: String,
    /** "250 movies · Ratelog": og:description, the share sheet's text. */
    val description: String,
    val url: String,
    val imageUrl: String,
    val imageAlt: String,
    val siteName: String,
) {
    val imageWidth: Int get() = IMAGE_WIDTH
    val imageHeight: Int get() = IMAGE_HEIGHT

    companion object {
        const val IMAGE_WIDTH = PreviewImageRenderer.WIDTH
        const val IMAGE_HEIGHT = PreviewImageRenderer.HEIGHT
    }
}

/** A version for the preview image's URL: it changes when what the image shows changes, so unfurlers fetch it again. */
object PreviewVersion {
    fun of(vararg parts: Any?): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(parts.joinToString("\u0000") { it?.toString() ?: "" }.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}

@Component
class ShareMetaFactory(
    private val messages: MessageSource,
) {
    private fun message(key: String, vararg args: Any): String = messages.getMessage(key, args, LocaleContextHolder.getLocale())

    private fun absolute(path: String): String = ServletUriComponentsBuilder.fromCurrentContextPath().path(path).build().toUriString()

    /** "30 movies", "12 TV shows", "40 titles" (a mix). */
    fun countText(movies: Int, shows: Int): String = when {
        shows == 0 -> message("share.count.movies", movies)
        movies == 0 -> message("share.count.shows", shows)
        else -> message("share.count.titles", movies + shows)
    }

    /** "30 movies · Ratelog": a share card's description. */
    fun description(movies: Int, shows: Int): String = message("share.description", countText(movies, shows), message("app.name"))

    fun forList(listId: CustomList.Id, name: String, movies: Int, shows: Int, version: String): ShareMeta {
        val count = countText(movies, shows)
        return ShareMeta(
            title = name,
            description = message("share.description", count, message("app.name")),
            url = absolute("/list/${listId.value}"),
            imageUrl = absolute(SharePaths.listPreview(listId, version)),
            imageAlt = message("share.image.alt", name),
            siteName = message("app.name"),
        )
    }

    /**
     * A list opened through its owner's secret link (private share links, 2026-12-07): the same card as an official
     * list's, at the link's own URLs (`/s/{token}`, `/s/{token}/preview.png`), so a preview never names `/list/{id}`.
     */
    fun forLink(token: String, name: String, movies: Int, shows: Int, version: String): ShareMeta {
        val count = countText(movies, shows)
        return ShareMeta(
            title = name,
            description = message("share.description", count, message("app.name")),
            url = absolute(SharePaths.link(token)),
            imageUrl = absolute(SharePaths.linkPreview(token, version)),
            imageAlt = message("share.image.alt", name),
            siteName = message("app.name"),
        )
    }

    /** The absolute URL of a secret link, for the owner's Share button and the API's `shareLink`. */
    fun linkUrl(token: String): String = ShareLinkUrl.of(token)

    fun forOfficialPage(lists: Int, version: String): ShareMeta = ShareMeta(
        title = message("share.official.title"),
        description = message("share.official.description", lists, message("app.name")),
        url = absolute(SharePaths.OFFICIAL_PAGE),
        imageUrl = absolute(SharePaths.officialPreview(version)),
        imageAlt = message("share.official.image.alt"),
        siteName = message("app.name"),
    )
}

object SharePaths {
    const val OFFICIAL_PAGE = "/lists/official"
    const val OFFICIAL_PREVIEW = "/lists/official/preview.png"

    fun listPreview(listId: CustomList.Id, version: String) = "/list/${listId.value}/preview.png?v=$version"
    fun officialPreview(version: String) = "$OFFICIAL_PREVIEW?v=$version"

    /** A list's secret share link (private share links, 2026-12-07). */
    fun link(token: String) = "/s/$token"
    fun linkPreview(token: String, version: String) = "/s/$token/preview.png?v=$version"

    /**
     * The list owner's profile picture, scoped to the link (2026-12-20): served only while this link is on, so it reveals
     * nothing a visitor of the link can't already see, and ids can't be counted to fetch anyone else's picture.
     */
    fun linkAvatar(token: String, version: String) = "/s/$token/avatar?v=$version"
}
