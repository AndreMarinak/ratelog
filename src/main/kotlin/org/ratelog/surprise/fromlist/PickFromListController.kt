package org.ratelog.surprise.fromlist

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.progress.ListFilter
import org.ratelog.surprise.SurpriseKey
import org.ratelog.surprise.SurprisePick
import org.ratelog.surprise.web.SurpriseCard
import org.ratelog.user.User
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/**
 * Surprise me on `/list/{id}` (`show` = the tab: unseen | seen | anything else = All; `exclude` = the title shown
 * before). `fetch` with `X-Requested-With: fetch` (surprise.js) gets the sheet's card; a plain GET (no JS, or the card's
 * own links) goes straight to the picked title page, or back to the tab with "Nothing to pick from" when it is empty.
 * Someone else's private list answers 404 either way.
 */
@Controller
class PickFromListController(private val handler: PickFromListHandler) {

    @GetMapping("/list/{id}/surprise", headers = ["X-Requested-With=fetch"])
    fun card(
        @PathVariable id: Long,
        @RequestParam("show", required = false) show: String?,
        @RequestParam("exclude", required = false) exclude: String?,
        @CurrentUser user: User,
        model: Model,
    ): String {
        val filter = ListFilter.parse(show)
        val pick = pick(id, filter, exclude, user)
        SurpriseCard.of(pick, againHref = href(id, filter, pick), emptyKey = emptyKey(filter)).addTo(model)
        return SurpriseCard.FRAGMENT
    }

    @GetMapping("/list/{id}/surprise")
    fun go(
        @PathVariable id: Long,
        @RequestParam("show", required = false) show: String?,
        @RequestParam("exclude", required = false) exclude: String?,
        @CurrentUser user: User,
        redirectAttributes: RedirectAttributes,
    ): String {
        val filter = ListFilter.parse(show)
        val title = pick(id, filter, exclude, user).title
        if (title != null) return "redirect:" + title.href
        redirectAttributes.addFlashAttribute("error", emptyKey(filter))
        return "redirect:" + listHref(id, filter)
    }

    private fun pick(id: Long, filter: ListFilter, exclude: String?, user: User): SurprisePick =
        handler.handle(PickFromList(CustomList.Id(id), user.id!!, filter, SurpriseKey.parse(exclude), user.metadataLang))
            .fold({ throw ResponseStatusException(HttpStatus.NOT_FOUND) }, { it })

    companion object {
        fun listHref(id: Long, filter: ListFilter): String =
            "/list/$id" + (filter.param?.let { "?show=$it" } ?: "")

        /** The endpoint for this tab, with the current pick excluded (Pick again). */
        fun href(id: Long, filter: ListFilter, pick: SurprisePick? = null): String {
            val params = listOfNotNull(filter.param?.let { "show=$it" }, pick?.title?.let { "exclude=${it.key.token}" })
            return "/list/$id/surprise" + if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
        }

        fun emptyKey(filter: ListFilter): String = when (filter) {
            ListFilter.ALL -> "surprise.empty.list"
            ListFilter.UNSEEN -> "surprise.empty.list.unseen"
            ListFilter.SEEN -> "surprise.empty.list.seen"
        }
    }
}
