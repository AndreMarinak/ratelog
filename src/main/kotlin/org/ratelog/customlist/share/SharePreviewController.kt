package org.ratelog.customlist.share

import org.ratelog.customlist.CustomList
import org.ratelog.customlist.ListSummary
import org.ratelog.customlist.ListSummaryRepository
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import java.util.concurrent.TimeUnit

/** What the `/lists/official` preview shows: the first poster of each of the first five lists. */
object OfficialPreview {
    fun posters(lists: List<ListSummary>): List<String> = lists.mapNotNull { it.coverPosterPaths.firstOrNull() }.take(PreviewImageRenderer.POSTERS)
    fun version(lists: List<ListSummary>): String = PreviewVersion.of("official", lists.size, *posters(lists).toTypedArray())
}

/**
 * Link preview images (fork, share links 2026-12-06): `GET /list/{id}/preview.png` for a shareable list and
 * `GET /lists/official/preview.png`. Public only for shareable lists ([ListSharePolicy]); anything else is a 404, signed
 * in or not. Built from stored data and the image CDN only, cached in memory per version, `Cache-Control: public` for an
 * hour with an ETag (the pages link them with `?v=<version>`, so a changed list gets a new URL).
 */
@Controller
class SharePreviewController(
    private val lists: SharedListRepository,
    private val summaries: ListSummaryRepository,
    private val images: SharePreviewImages,
    private val meta: ShareMetaFactory,
    private val messages: MessageSource,
) {
    @GetMapping("/list/{id}/preview.png")
    fun listPreview(
        @PathVariable id: Long,
        @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
    ): ResponseEntity<ByteArray> {
        val listId = CustomList.Id(id)
        val header = lists.header(listId)
        if (header == null || !ListSharePolicy.isShareable(header.facts)) return ResponseEntity.notFound().build()
        val items = lists.items(listId, header.ownerLang)
        val version = SharedListPage.previewVersion(header.name, items)
        if (matches(ifNoneMatch, version)) return notModified(version)
        val movies = items.count { it.mediaType == "movie" }
        val subtitle = message("share.description", meta.countText(movies, items.size - movies), message("app.name"))
        return png(version, images.image("list:$id:$version", header.name, subtitle, items.map { it.posterPath }))
    }

    @GetMapping(SharePaths.OFFICIAL_PREVIEW)
    fun officialPreview(
        @RequestHeader(HttpHeaders.IF_NONE_MATCH, required = false) ifNoneMatch: String?,
    ): ResponseEntity<ByteArray> {
        val official = summaries.findOfficial().filter { it.isOfficial && it.isPublic }
        val version = OfficialPreview.version(official)
        if (matches(ifNoneMatch, version)) return notModified(version)
        val subtitle = message("share.official.description", official.size, message("app.name"))
        return png(version, images.image("official:$version", message("share.official.title"), subtitle, OfficialPreview.posters(official)))
    }

    private fun message(key: String, vararg args: Any): String = messages.getMessage(key, args, LocaleContextHolder.getLocale())

    private fun matches(ifNoneMatch: String?, version: String) = PreviewResponses.matches(ifNoneMatch, version)
    private fun notModified(version: String) = PreviewResponses.notModified(version, CACHE)
    private fun png(version: String, bytes: ByteArray) = PreviewResponses.png(version, bytes, CACHE)

    companion object {
        private val CACHE: CacheControl = CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic()
    }
}

/** The preview images' answers: a PNG with its version as the ETag, or `304` when the client already has it. */
object PreviewResponses {
    fun matches(ifNoneMatch: String?, version: String): Boolean =
        ifNoneMatch != null && ifNoneMatch.split(',').any { it.trim().removePrefix("W/") == "\"$version\"" }

    fun notModified(version: String, cache: CacheControl): ResponseEntity<ByteArray> =
        ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(version).cacheControl(cache).build()

    fun png(version: String, bytes: ByteArray, cache: CacheControl): ResponseEntity<ByteArray> =
        ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).eTag(version).cacheControl(cache).body(bytes)
}
