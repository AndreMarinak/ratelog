package org.ratelog.customlist.share

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.ratelog.customlist.getlistdetail.ListDetail
import org.ratelog.customlist.official.web.ListOfficialView
import org.ratelog.customlist.share.link.ListShareLinkRepository
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * The owner's Share button and link controls on their own list (private share links, 2026-12-07): `fragments/share ::
 * ownerButton` and `:: linkItems`. [url] is the secret link while link sharing is on, else null (the first tap makes one).
 */
data class OwnerShareView(
    val listId: Long,
    /** The absolute `/s/{token}` link, null while link sharing is off. */
    val url: String?,
    /** The Share button (false on an official, public list: it already has the ordinary one, sharing `/list/{id}`). */
    val showButton: Boolean,
    val title: String,
    val description: String,
) {
    val linkOn: Boolean get() = url != null
    val createHref: String get() = "/list/$listId/share-link"
    val renewHref: String get() = "/list/$listId/share-link/new"
    val offHref: String get() = "/list/$listId/share-link/off"
}

/**
 * Signed in, a shareable list's page (`/list/{id}`) gets the Share button (`listShare`) and the link preview tags
 * (`shareMeta`), so a link copied from the address bar unfurls too (fork, share links 2026-12-06). Decided by
 * [ListSharePolicy] from what the page already loaded (the list, `listOfficial`): no extra query. Runs after the
 * controller and the model advices; the logged-out page ([SharedListPage]) sets both itself.
 *
 * The list's owner also gets [OwnerShareView] (`ownerShare`, one primary-key query): on a list that isn't shareable that
 * way (private, or public but not official) the Share button makes and sends a secret `/s/{token}` link, and the "⋯"
 * menu shows "Link sharing: On" with New link / Turn off while one exists.
 */
class ListShareInterceptor(
    private val meta: ShareMetaFactory,
    private val links: ListShareLinkRepository,
) : HandlerInterceptor {
    override fun postHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any, modelAndView: ModelAndView?) {
        if (modelAndView == null || modelAndView.viewName != "list-detail") return
        val list = modelAndView.model["list"] as? ListDetail ?: return
        val official = modelAndView.model["listOfficial"] as? ListOfficialView
        val facts = ListShareFacts(list.id, isPublic = list.isPublic, isOfficial = official?.official == true)
        val shareable = ListSharePolicy.isShareable(facts)
        if (modelAndView.model["isOwner"] == true) {
            val link = links.findByListId(list.id)
            if (!shareable || link != null) {
                val movies = list.items.count { it.mediaType == "movie" }
                modelAndView.addObject(
                    "ownerShare",
                    OwnerShareView(
                        listId = list.id.value,
                        url = link?.let { meta.linkUrl(it.token) },
                        showButton = !shareable,
                        title = list.name,
                        description = meta.description(movies, list.items.size - movies),
                    ),
                )
            }
        }
        if (!shareable) return
        // List order (position, then id), whatever sort the page shows: the preview shows the list's first posters.
        val items = list.items.sortedWith(compareBy({ it.position }, { it.id.value })).map {
            SharedListItem(it.mediaType, it.tmdbId, it.title, it.year, it.posterPath)
        }
        val movies = items.count { it.mediaType == "movie" }
        val share = meta.forList(list.id, list.name, movies, items.size - movies, SharedListPage.previewVersion(list.name, items))
        modelAndView.addObject("shareMeta", share)
        modelAndView.addObject("listShare", share)
    }
}

@Configuration
class ListShareWebConfig(
    private val meta: ShareMetaFactory,
    private val links: ListShareLinkRepository,
) : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(ListShareInterceptor(meta, links)).addPathPatterns("/list/*")
    }
}
