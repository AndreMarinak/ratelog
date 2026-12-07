package org.ratelog.customlist.official.web

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView

/**
 * Keeps an official list's origin ([OfficialListOrigin]) across the list page's own form posts (fork, 2026-12-07): a
 * post under `/list/{id}/...` that redirects back to `/list/{id}` (rename, make official, category, remove a title,
 * share link, mark all seen, move in Edit order...) gets the origin of the page it was sent from (its `Referer`, the
 * list's own URL) or of its own `from` parameter. Only string `redirect:` views to the same list are touched, so no
 * controller changes and nothing else is redirected differently.
 */
class OfficialOriginRedirectInterceptor : HandlerInterceptor {
    override fun postHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any, modelAndView: ModelAndView?) {
        val view = modelAndView?.viewName ?: return
        if (!view.startsWith(REDIRECT)) return
        val listId = request.requestURI.removePrefix(request.contextPath).removePrefix("/list/").substringBefore('/')
        if (listId.isEmpty() || listId.any { !it.isDigit() }) return
        val target = view.removePrefix(REDIRECT)
        val path = target.substringBefore('#').substringBefore('?')
        if (path != "/list/$listId") return
        val origin = OfficialListOrigin.of(
            request.getParameter(OfficialListOrigin.FROM),
            request.getParameter(OfficialListOrigin.CAT),
            request.getParameter(OfficialListOrigin.TYPE),
        ) ?: OfficialListOrigin.sameListPath(request.getHeader("Referer"), listId)?.let(OfficialListOrigin::ofUrl)
            ?: return
        modelAndView.viewName = REDIRECT + OfficialListOrigin.addTo(target, origin)
    }

    private companion object {
        const val REDIRECT = "redirect:"
    }
}
