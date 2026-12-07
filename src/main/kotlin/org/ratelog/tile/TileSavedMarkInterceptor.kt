package org.ratelog.tile

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.ratelog.customlist.saved.web.ListSavedView
import org.springframework.web.servlet.HandlerInterceptor
import org.springframework.web.servlet.ModelAndView

/**
 * Fork (poster ladder, 2026-12-07): the ☰ mark ("on your watchlist / in your lists") says nothing on the Watchlist page
 * (every tile is on it) or on your own list's page (every tile is in that list) or an official list you saved (it counts as one of your lists), so there the tile fragment leaves it
 * out (`tileSavedHidden`). Everyone else's lists, official lists you don't own and every other tile page keep it; the
 * "⋯" chooser still says where a title is. Signed-out share views have no tile actions at all.
 */
class TileSavedMarkInterceptor : HandlerInterceptor {
    override fun postHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any, modelAndView: ModelAndView?) {
        if (modelAndView != null && hides(modelAndView.viewName, modelAndView.model)) modelAndView.addObject(HIDDEN, true)
    }

    companion object {
        /** The model flag `fragments/tile-actions.html` reads. */
        const val HIDDEN = "tileSavedHidden"

        fun hides(viewName: String?, model: Map<String, Any?>): Boolean = when (viewName) {
            "watchlist" -> true
            "list-detail" -> model["isOwner"] == true || (model["listSaved"] as? ListSavedView)?.saved == true
            else -> false
        }
    }
}
