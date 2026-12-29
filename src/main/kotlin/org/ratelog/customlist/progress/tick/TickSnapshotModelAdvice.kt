package org.ratelog.customlist.progress.tick

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.getlistdetail.GetListDetailController
import org.ratelog.customlist.progress.GetListProgress
import org.ratelog.customlist.progress.GetListProgressHandler
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatusRepository
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam

/**
 * In tick-off mode (`?mark=1`) adds `tickSnapshot`: one space-separated token per title, [TickState.encode] plus `|1` if
 * the title is seen now. See static/list-tick.js (the Cancel button).
 */
@ControllerAdvice(assignableTypes = [GetListDetailController::class])
class TickSnapshotModelAdvice(
    private val progressHandler: GetListProgressHandler,
    private val titles: TickTitles,
    private val mediaStatusRepository: MediaStatusRepository,
) {
    @ModelAttribute
    fun addTickSnapshot(
        @CurrentUser user: User?,
        @PathVariable("id") listId: Long,
        @RequestParam("mark", required = false) mark: String?,
        model: Model,
    ) {
        val userId = user?.id ?: return
        if (mark == null) return
        val progress = progressHandler.handle(GetListProgress(CustomList.Id(listId), userId)).getOrNull() ?: return
        val statuses = mediaStatusRepository.findByUser(userId, null, null).associateBy { it.mediaType to it.mediaId }
        val watchlist = mediaStatusRepository.findWatchlist(userId, null).associateBy { it.mediaType to it.mediaId }
        val tokens = titles.byKey(progress).map { (key, entry) ->
            val id = entry.mediaType to entry.mediaId
            val state = TickState(
                key = key,
                status = statuses[id]?.status,
                statusAt = statuses[id]?.updatedAtEpochMs ?: 0,
                watchlistAt = watchlist[id]?.addedAtEpochMs,
                rewatch = watchlist[id]?.rewatch == true,
            )
            state.encode() + "|" + (if (entry.seen) 1 else 0)
        }
        model.addAttribute("tickSnapshot", tokens.joinToString(" "))
    }
}
