package org.ratelog.surprise.fromlist

import arrow.core.Either
import arrow.core.raise.either
import org.ratelog.Lang
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.progress.GetListProgress
import org.ratelog.customlist.progress.GetListProgressError
import org.ratelog.customlist.progress.GetListProgressHandler
import org.ratelog.customlist.progress.ListFilter
import org.ratelog.surprise.SurpriseKey
import org.ratelog.surprise.SurprisePick
import org.ratelog.surprise.SurprisePicker
import org.ratelog.surprise.SurpriseTitleLoader
import org.ratelog.user.User
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import kotlin.random.Random

sealed interface PickFromListError {
    data object ListNotFound : PickFromListError
    /** Someone else's private list: never picked from, never hinted at. */
    data object NotAuthorized : PickFromListError
}

data class PickFromList(
    val listId: CustomList.Id,
    val viewerId: User.Id,
    /** The tab the list shows: All / Not seen / Seen, about the viewer's own status (list progress's rule). */
    val filter: ListFilter,
    /** The title shown before (Pick again), never picked twice in a row while there is another. */
    val previous: SurpriseKey? = null,
    val lang: Lang = Lang.en,
)

/**
 * Surprise me on a list: one title at random from the list's current tab. The access rule and the Seen rule are list
 * progress's own ([GetListProgressHandler]: your lists and public ones, Seen = rated or Watched), so the draw is exactly
 * the titles the tab shows, all of them, not only the posters on screen.
 */
@Service
class PickFromListHandler(
    private val progressHandler: GetListProgressHandler,
    private val titles: SurpriseTitleLoader,
    private val random: Random = Random.Default,
) {
    @Transactional(readOnly = true)
    fun handle(query: PickFromList): Either<PickFromListError, SurprisePick> = either {
        val progress = progressHandler.handle(GetListProgress(query.listId, query.viewerId)).mapLeft {
            when (it) {
                GetListProgressError.ListNotFound -> PickFromListError.ListNotFound
                GetListProgressError.NotAuthorized -> PickFromListError.NotAuthorized
            }
        }.bind()
        val candidates = progress.entries.filter(query.filter::accepts).map { SurpriseKey(it.mediaType, it.mediaId) }
        SurprisePicker.draw(candidates, query.previous, random) { titles.load(it, query.lang) }
    }
}
