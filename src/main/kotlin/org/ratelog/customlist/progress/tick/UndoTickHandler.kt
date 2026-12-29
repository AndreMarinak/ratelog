package org.ratelog.customlist.progress.tick

import arrow.core.Either
import arrow.core.raise.either
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.progress.GetListProgress
import org.ratelog.customlist.progress.GetListProgressError
import org.ratelog.customlist.progress.GetListProgressHandler
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.MediaStatusRepository
import org.ratelog.watchlist.WatchlistEntry
import org.ratelog.watchlist.seen.SeenStateReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

data class UndoTick(
    val listId: CustomList.Id,
    val userId: User.Id,
    /** Only the titles changed in this tick-off session, as they were when it began. */
    val states: List<TickState>,
)

/**
 * Tick-off Cancel: puts the given titles of the list back, all in one transaction (never half undone). Only the viewer's
 * own status and watchlist entry are written, only where they differ, and only for titles in the list. A title whose
 * rating locks it as seen is left alone: tick-off can't have changed it. Returns how many titles were written.
 */
@Service
class UndoTickHandler(
    private val progressHandler: GetListProgressHandler,
    private val titles: TickTitles,
    private val mediaStatusRepository: MediaStatusRepository,
    private val seenStateReader: SeenStateReader,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    @Transactional
    fun handle(command: UndoTick): Either<GetListProgressError, Int> = either {
        val progress = progressHandler.handle(GetListProgress(command.listId, command.userId)).bind()
        val byKey = titles.byKey(progress)
        val now = clock.millis()
        command.states.count { state ->
            val entry = byKey[state.key] ?: return@count false
            val type = entry.mediaType
            val id = entry.mediaId
            if (seenStateReader.read(command.userId, type, id).seenLocked) return@count false
            var changed = false

            val status = mediaStatusRepository.find(command.userId, type, id)
            val statusAt = minOf(state.statusAt, now)
            if (state.status == null) {
                if (status != null) changed = mediaStatusRepository.delete(command.userId, type, id)
            } else if (status?.status != state.status || status.updatedAtEpochMs != statusAt) {
                mediaStatusRepository.save(MediaStatus(command.userId, type, id, state.status, statusAt))
                changed = true
            }

            val current = mediaStatusRepository.findWatchlistEntry(command.userId, type, id)
            val wanted = state.watchlistAt?.let { WatchlistEntry(command.userId, type, id, minOf(it, now), state.rewatch) }
            if (current != wanted) {
                if (current != null) mediaStatusRepository.removeFromWatchlist(command.userId, type, id)
                if (wanted != null) mediaStatusRepository.addToWatchlist(wanted)
                changed = true
            }
            changed
        }
    }
}
