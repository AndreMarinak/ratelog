package org.ratelog.customlist.official.web

import org.ratelog.MediaType
import org.ratelog.annotations.CurrentUser
import org.ratelog.browse.discover.DiscoverController
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.browse.GetOfficialListsHandler
import org.ratelog.customlist.official.browse.OfficialListsPageView
import org.ratelog.user.User
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.RequestParam
import org.thymeleaf.context.LazyContextVariable

/*
 * The "Official lists" row on the Discover landing, right after "Popular now" (fragments/discover-rows.html).
 * Added without touching DiscoverController. The value is lazy: Thymeleaf only loads it when the landing renders the
 * row, so the poster grid, its "Load more" fragments and the many /discover/row fetches cost no extra queries.
 * It follows Discover's Movies / TV mode (`type`, default movie; user, 2026-11-23): only official lists with at least
 * one title of that type, filtered in the lists query. None match = no row.
 * Fork (categories, 2026-12-06): the series lists ("Star Wars Movies in Order"...) leave the Official row for their own
 * "Movie series in order" row right after it (same Movies / TV filter, saved first). Both rows share one lazy load.
 */
@ControllerAdvice(assignableTypes = [DiscoverController::class])
class DiscoverOfficialListsAdvice(
    private val handler: GetOfficialListsHandler,
) {
    @ModelAttribute
    fun addOfficialListsRow(
        @CurrentUser user: User?,
        @RequestParam("type", required = false) type: String?,
        model: Model,
    ) {
        val viewerId = user?.id ?: return
        val mode = OfficialListsType.discoverMode(type)
        // Loaded once, by whichever row renders first (the grid and /discover/row render neither).
        val lists by lazy { handler.handle(viewerId, containing = mode) }
        model.addAttribute(MODEL_KEY, object : LazyContextVariable<OfficialListsRowView?>() {
            override fun loadValue(): OfficialListsRowView? = OfficialListsRowView.of(
                lists.filter { it.list.category != OfficialCategory.SERIES },
                id = "discover-official-lists",
                seeAllHref = OfficialListsType.seeAllHref(mode),
            )?.copy(total = lists.size) // "See all" opens every official list of this mode, series included
        })
        model.addAttribute(SERIES_MODEL_KEY, object : LazyContextVariable<OfficialListsRowView?>() {
            override fun loadValue(): OfficialListsRowView? = OfficialListsRowView.of(
                lists.filter { it.list.category == OfficialCategory.SERIES },
                id = "discover-series-lists",
                seeAllHref = OfficialListsPageView.href(OfficialCategory.SERIES, mode),
                titleKey = if (mode == MediaType.tvshow) "discover.series.lists.tv" else "discover.series.lists.movie",
            )
        })
    }

    companion object {
        const val MODEL_KEY = "officialListsRow"
        const val SERIES_MODEL_KEY = "seriesListsRow"
    }
}
