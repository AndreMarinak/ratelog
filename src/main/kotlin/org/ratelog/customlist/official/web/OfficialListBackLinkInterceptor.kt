package org.ratelog.customlist.official.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.ratelog.customlist.progress.web.ListBackLink
import org.ratelog.watchlist.seen.BackPath
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView
import org.springframework.web.servlet.config.annotation.InterceptorRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

/**
 * On an official list the back link reads "← Lists" for everyone, not "← {owner}'s profile": official lists are
 * presented as the site's (no owner on their cards), and people open them from the Lists tab or Discover.
 * Runs after the controller and every model advice (ListProgressModelAdvice sets `listBack`), so the order is fixed
 * without editing that advice.
 *
 * Opened from the Official lists page (any tab), it reads "← Official lists" and goes back to that page and tab
 * (user, 2026-12-07: "if I'm on official lists and click on one then click back arrow it's to Lists and not to official
 * lists"). Since 2026-12-07 the origin is in the list's URL ([OfficialListOrigin], `?from=official&cat=...`), so it
 * survives reloads, tick-off mode, Done and redirects; a same-app `/lists/official` Referer ([BackPath.local]) still
 * counts, and so does the list's own page as Referer when its URL had the origin (a link that lost the parameter).
 */
class OfficialListBackLinkInterceptor : HandlerInterceptor {
    override fun postHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any, modelAndView: ModelAndView?) {
        if (modelAndView == null || modelAndView.viewName != "list-detail") return
        val official = modelAndView.model["listOfficial"] as? ListOfficialView ?: return
        if (official.official && modelAndView.model["listBack"] != null) {
            modelAndView.addObject("listBack", backLink(request) ?: ListBackLink.LISTS)
        }
    }

    companion object {
        const val OFFICIAL_PAGE = "/lists/official"

        /** "← Official lists" when the list's URL, or the page that led here, says it was opened from there. */
        fun backLink(request: HttpServletRequest): ListBackLink? {
            OfficialListOrigin.of(
                request.getParameter(OfficialListOrigin.FROM),
                request.getParameter(OfficialListOrigin.CAT),
                request.getParameter(OfficialListOrigin.TYPE),
            )?.let { return it.backLink }
            val referer = request.getHeader("Referer")
            fromOfficialPage(referer)?.let { return it }
            val listId = request.requestURI.removePrefix(request.contextPath).removePrefix("/list/").substringBefore('/')
            return OfficialListOrigin.sameListPath(referer, listId)?.let { OfficialListOrigin.ofUrl(it)?.backLink }
        }

        /** "← Official lists" back to the page (and tab) the list was opened from, else null. */
        fun fromOfficialPage(referer: String?): ListBackLink? {
            val path = BackPath.local(referer, keepFragment = false) ?: return null
            if (path.substringBefore('?') != OFFICIAL_PAGE) return null
            return ListBackLink(path, "list.back.official", null)
        }
    }
}

@Configuration
class OfficialListsWebConfig : WebMvcConfigurer {
    override fun addInterceptors(registry: InterceptorRegistry) {
        registry.addInterceptor(OfficialListBackLinkInterceptor()).addPathPatterns("/list/*")
        registry.addInterceptor(OfficialListVisibilityInterceptor()).addPathPatterns("/list/*")
        registry.addInterceptor(OfficialOriginRedirectInterceptor()).addPathPatterns("/list/*/**")
    }
}
