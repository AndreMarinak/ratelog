package org.ratelog.surprise.fromwatchlist

import org.ratelog.MediaType
import org.ratelog.annotations.CurrentUser
import org.ratelog.surprise.SurpriseKey
import org.ratelog.surprise.SurprisePick
import org.ratelog.surprise.web.SurpriseCard
import org.ratelog.user.User
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.getwatchlist.WatchlistController
import org.ratelog.watchlist.tonight.TonightFilters
import org.ratelog.watchlist.tonight.TonightParams
import org.ratelog.browse.BrowseFilters
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes
import java.time.Clock
import java.time.LocalDate

/**
 * Surprise me on `/watchlist`: `status` and `type` are read exactly like the page reads them (no type = Movies, or TV
 * on Watching), `exclude` is the title shown before. `X-Requested-With: fetch` gets the sheet's card; a plain GET goes
 * to the picked title page, or back to the tab with "Nothing to pick from".
 * Fork ("What fits tonight", 2026-12-06): `len`, `genre` and `decade` / `year` are the page's filters, read the same way
 * ([TonightFilters]); Pick again and the fallback keep them.
 */
@Controller
class PickFromWatchlistController(
    private val handler: PickFromWatchlistHandler,
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    @GetMapping("/watchlist/surprise", headers = ["X-Requested-With=fetch"])
    fun card(
        @RequestParam("status", required = false) status: String?,
        @RequestParam("type", required = false) type: String?,
        @RequestParam("exclude", required = false) exclude: String?,
        @CurrentUser user: User,
        model: Model,
        params: TonightParams = TonightParams(),
    ): String {
        val (tab, mediaType) = view(status, type)
        val filters = filters(params, mediaType)
        val pick = pick(tab, mediaType, exclude, user, filters)
        SurpriseCard.of(pick, againHref = href(tab, mediaType, pick, filters), emptyKey = EMPTY_KEY).addTo(model)
        return SurpriseCard.FRAGMENT
    }

    @GetMapping("/watchlist/surprise")
    fun go(
        @RequestParam("status", required = false) status: String?,
        @RequestParam("type", required = false) type: String?,
        @RequestParam("exclude", required = false) exclude: String?,
        @CurrentUser user: User,
        redirectAttributes: RedirectAttributes,
        params: TonightParams = TonightParams(),
    ): String {
        val (tab, mediaType) = view(status, type)
        val filters = filters(params, mediaType)
        val title = pick(tab, mediaType, exclude, user, filters).title
        if (title != null) return "redirect:" + title.href
        redirectAttributes.addFlashAttribute("error", EMPTY_KEY)
        return "redirect:/watchlist?" + query(tab, mediaType, filters)
    }

    /** Only the filters: the sort doesn't change what can be picked. */
    private fun filters(params: TonightParams, mediaType: MediaType): TonightFilters =
        TonightFilters.parse(params.copy(sort = null), mediaType, LocalDate.now(clock))

    private fun view(status: String?, type: String?): Pair<WatchStatus, MediaType> {
        val tab = WatchStatus.parse(status) ?: WatchStatus.DEFAULT_TAB
        return tab to WatchlistController.selectedType(type, tab)
    }

    private fun pick(tab: WatchStatus, mediaType: MediaType, exclude: String?, user: User, filters: TonightFilters): SurprisePick =
        handler.handle(PickFromWatchlist(user.id!!, tab, mediaType, SurpriseKey.parse(exclude), user.metadataLang, filters))

    companion object {
        const val EMPTY_KEY = "surprise.empty.watchlist"

        private fun query(tab: WatchStatus, mediaType: MediaType, filters: TonightFilters = TonightFilters.NONE) =
            BrowseFilters.link(
                "",
                listOf("status" to tab.apiName, "type" to if (mediaType == MediaType.movie) "movie" else "tv") + filters.filterParams(),
            ).removePrefix("?")

        /** The endpoint for this view (the page's button), with the current pick excluded for Pick again. */
        fun href(tab: WatchStatus, mediaType: MediaType, pick: SurprisePick? = null, filters: TonightFilters = TonightFilters.NONE): String =
            "/watchlist/surprise?" + query(tab, mediaType, filters) + (pick?.title?.let { "&exclude=${it.key.token}" } ?: "")
    }
}
