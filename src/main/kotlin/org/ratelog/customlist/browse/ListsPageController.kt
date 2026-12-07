package org.ratelog.customlist.browse

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.browse.OfficialListsPageView
import org.ratelog.customlist.official.web.OfficialListsRowView
import org.ratelog.customlist.official.web.OfficialSeriesLink
import org.ratelog.customlist.progress.GetListProgressHandler
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam

/** The Lists tab (fork): official lists, your lists, then public lists from people you follow, then everyone else's. */
@Controller
class ListsPageController(
    private val handler: GetListsPageHandler,
    private val listProgressHandler: GetListProgressHandler,
) {
    @GetMapping("/lists")
    fun listsPage(
        @CurrentUser user: User,
        @RequestParam("limit", required = false) limit: Int?,
        model: Model,
    ): String {
        val page = handler.handle(GetListsPage(user.id!!, limit ?: GetListsPageHandler.PAGE_SIZE))

        // "9/25 seen" on every card: one query for all the lists on the page.
        val seen = listProgressHandler.seenCounts(user.id, (page.official + page.mine + page.followed + page.others).map { it.id }.distinct())
        val savedIds = page.saved.map { it.id }.toSet()

        // Official lists: a row of cards at the top (fragments/official-lists.html); null when there are none.
        // Saved lists lead it and their toggle reads "Saved" (fork, saved lists 2026-11-24).
        // Fork (categories, 2026-12-06): the series lists ("Star Wars Movies in Order"...) stay out of the row, which keeps
        // the headline lists, and a line under it opens the Series tab. "See all" counts every official list (its page has them all).
        val (series, headline) = page.official.partition { it.category == OfficialCategory.SERIES }
        val seriesLink = OfficialSeriesLink(OfficialListsPageView.href(OfficialCategory.SERIES, null), series.size).takeIf { series.isNotEmpty() }
        model.addAttribute(
            "officialLists",
            (OfficialListsRowView.of(headline, seen, id = "official-lists", saved = savedIds, baseOrder = page.officialBaseOrder)
                ?: OfficialListsRowView.of(series, seen, id = "official-lists", saved = savedIds, baseOrder = page.officialBaseOrder)
                    ?.copy(titleKey = OfficialCategory.SERIES.titleKey))
                ?.copy(total = page.official.size, seriesLink = seriesLink.takeIf { headline.isNotEmpty() }),
        )
        // Your own lists only. Fork (user, 2026-11-24: "if I pin an official list I don't think it needs to show up under
        // my lists, it being pinned under official lists is fine"): saved official lists lead the Official row above.
        model.addAttribute("myLists", page.mine.map { it.toCard(showOwner = false, seenCount = seen[it.id]) })
        model.addAttribute("followedLists", page.followed.map { it.toCard(showOwner = true, seenCount = seen[it.id]) })
        model.addAttribute("otherLists", page.others.map { it.toCard(showOwner = true, seenCount = seen[it.id]) })
        model.addAttribute("moreHref", "/lists?limit=${page.limit + GetListsPageHandler.PAGE_SIZE}#more-lists".takeIf { page.hasMoreOthers })
        return "lists"
    }
}
