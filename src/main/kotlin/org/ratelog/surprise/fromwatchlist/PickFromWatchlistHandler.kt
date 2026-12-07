package org.ratelog.surprise.fromwatchlist

import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.surprise.SurpriseKey
import org.ratelog.surprise.SurprisePick
import org.ratelog.surprise.SurprisePicker
import org.ratelog.surprise.SurpriseTitleLoader
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatusRepository
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.getwatchlist.GetWatchlist
import org.ratelog.watchlist.getwatchlist.GetWatchlistHandler
import org.ratelog.watchlist.tonight.TonightFilters
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import kotlin.random.Random

data class PickFromWatchlist(
    val userId: User.Id,
    /** The watchlist tab: To watch (every title on the watchlist), Watching, Seen or Dropped. */
    val status: WatchStatus,
    /** Movies or TV, the tab's switch. */
    val mediaType: MediaType,
    val previous: SurpriseKey? = null,
    val lang: Lang = Lang.en,
    /** Fork ("What fits tonight"): the page's Length / Genre / Year filters; the draw only holds titles that pass. */
    val filters: TonightFilters = TonightFilters.NONE,
)

/**
 * Surprise me on the Watchlist: one title at random from the current tab and type, the same titles the page lists
 * ([org.ratelog.watchlist.getwatchlist.GetWatchlistHandler]: To watch is the watchlist itself, rewatches included;
 * the other tabs are the status). Reads only the ids, then loads the one picked.
 * Fork ("What fits tonight", 2026-12-06): with a filter on, the draw is exactly the filtered tab, read through the page's
 * own handler ([GetWatchlistHandler] with the same [TonightFilters]), so a pick always matches what the page lists.
 */
@Service
class PickFromWatchlistHandler(
    private val mediaStatusRepository: MediaStatusRepository,
    private val titles: SurpriseTitleLoader,
    private val random: Random = Random.Default,
    private val watchlist: GetWatchlistHandler? = null,
) {
    @Transactional(readOnly = true)
    fun handle(query: PickFromWatchlist): SurprisePick {
        val page = watchlist
        val candidates = if (query.filters.filtering && page != null) {
            page.handle(GetWatchlist(query.userId, query.status, query.mediaType, query.lang, filters = query.filters))
                .items.map { SurpriseKey(it.mediaType, it.mediaId) }
        } else when (query.status) {
            WatchStatus.WANT_TO_WATCH -> mediaStatusRepository.findWatchlist(query.userId, query.mediaType)
                .map { SurpriseKey(it.mediaType, it.mediaId) }
            else -> mediaStatusRepository.findByUser(query.userId, query.status, query.mediaType)
                .map { SurpriseKey(it.mediaType, it.mediaId) }
        }
        return SurprisePicker.draw(candidates, query.previous, random) { titles.load(it, query.lang) }
    }
}
