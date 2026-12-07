package org.ratelog.customlist.share

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.ratelog.customlist.getlistdetail.ListDetail
import org.ratelog.customlist.official.web.ListOfficialView
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * Signed in, a shareable list's page (`/list/{id}`) gets the Share button (`listShare`) and the link preview tags
 * (`shareMeta`), so a link copied from the address bar unfurls too (fork, share links 2026-12-06). Decided by
 * [ListSharePolicy] from what the page already loaded (the list, `listOfficial`): no extra query. Runs after the
 * controller and the model advices; the logged-out page ([SharedListPage]) sets both itself.
 */
class ListShareInterceptor(
    private val meta: ShareMetaFactory,
) : HandlerInterceptor {
    override fun postHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any, modelAndView: ModelAndView?) {
        if (modelAndView == null || modelAndView.viewName != "list-detail") return
        val list = modelAndView.model["list"] as? ListDetail ?: return
        val official = modelAndView.model["listOfficial"] as? ListOfficialView
        val facts = ListShareFacts(list.id, isPublic = list.isPublic, isOfficial = official?.official == true)
        if (!ListSharePolicy.isShareable(facts)) return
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
) : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(ListShareInterceptor(meta)).addPathPatterns("/list/*")
    }
}
