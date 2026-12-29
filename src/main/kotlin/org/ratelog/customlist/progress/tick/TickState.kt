package org.ratelog.customlist.progress.tick

import org.ratelog.watchlist.WatchStatus

/*
 * Fork (tick-off Cancel, user 2026-12-28): what a title looked like when tick-off mode was entered. The page carries one
 * token per list title (`data-tick-snapshot`), list-tick.js keeps the first one in sessionStorage and posts back the
 * tokens of the titles changed since, to restore them exactly: status (and its date) and watchlist entry, which toggling
 * the Seen eye back would lose.
 */

data class TickState(
    /** `movie:603` / `tv:1399`, the poster's `data-key`. */
    val key: String,
    /** Watching / Watched / Dropped, or null for none. */
    val status: WatchStatus?,
    val statusAt: Long,
    /** When it went on the watchlist; null if it wasn't on it. */
    val watchlistAt: Long?,
    val rewatch: Boolean,
) {
    /** `key|status|statusAt|watchlistAt|rewatch`. */
    fun encode(): String = listOf(key, status?.name ?: NONE, statusAt, watchlistAt ?: NONE, if (rewatch) 1 else 0).joinToString("|")

    companion object {
        private const val NONE = "-"

        /** Reads [encode]'s form (further fields are ignored); null if it isn't one. */
        fun parse(token: String): TickState? {
            val parts = token.split("|")
            if (parts.size < 5) return null
            val status = if (parts[1] == NONE) null else WatchStatus.entries.find { it.name == parts[1] } ?: return null
            if (status == WatchStatus.WANT_TO_WATCH) return null
            val statusAt = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            val watchlistAt = if (parts[3] == NONE) null else parts[3].toLongOrNull()?.takeIf { it >= 0 } ?: return null
            return TickState(parts[0], status, statusAt, watchlistAt, parts[4] == "1")
        }
    }
}
