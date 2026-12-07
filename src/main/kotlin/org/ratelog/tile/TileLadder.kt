package org.ratelog.tile

import org.ratelog.watchlist.seen.TileActionsView

/**
 * Fork (poster ladder, user 2026-12-07: "I go to add it to watchlist or to a list and then it's already added to one of
 * those. How can I know that before clicking?"): every poster has ONE badge spot, bottom right, showing the highest of
 * ★ score (rated) › eye (seen, not rated) › ☰ (on your watchlist or in any of your own lists) › nothing.
 * Only what the tile actually shows counts: upcoming titles have no ★ and no eye, so for them it is ☰ or nothing.
 * static/tile-actions.js applies the same order from the tile's classes when something changes in place.
 */
enum class TileRung { RATED, SEEN, SAVED, NONE }

object TileLadder {
    fun rung(a: TileActionsView, lists: Int): TileRung = when {
        a.canRate && a.score != null -> TileRung.RATED
        a.canToggleSeen && a.seen -> TileRung.SEEN
        a.onWatchlist || lists > 0 -> TileRung.SAVED
        else -> TileRung.NONE
    }
}

/**
 * The ☰ mark of one tile: rendered on every tile of a signed-in viewer (hidden unless [visible]) so adding to the
 * watchlist or a list can show it in place. [lists] is the number of the viewer's own lists the title is in.
 */
data class TileSavedMark(val onWatchlist: Boolean, val lists: Int, val visible: Boolean) {
    /** "On your watchlist", "In 2 of your lists", "On your watchlist and in 1 list" (`{0}` is [lists]). */
    val labelKey: String get() = when {
        onWatchlist && lists == 1 -> "tile.saved.both.one"
        onWatchlist && lists > 1 -> "tile.saved.both.many"
        onWatchlist -> "tile.saved.watchlist"
        lists == 1 -> "tile.saved.list.one"
        else -> "tile.saved.list.many"
    }

    companion object {
        fun of(a: TileActionsView, lists: Int): TileSavedMark =
            TileSavedMark(a.onWatchlist, lists, TileLadder.rung(a, lists) == TileRung.SAVED)
    }
}
