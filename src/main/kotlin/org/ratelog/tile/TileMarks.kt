package org.ratelog.tile

import org.ratelog.MediaType
import org.ratelog.user.User
import org.ratelog.user.UserDetailsService
import org.ratelog.watchlist.seen.TileActionsView
import org.slf4j.LoggerFactory
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute

/**
 * What the poster tile fragment (`fragments/tile-actions.html`) asks about every tile, without each page's tile query
 * having to carry it: is the title in my lists and in how many (the list button's ticked state and, fork 2026-12-07, the
 * ☰ mark of the poster ladder, [saved]), and is my rating of this movie a detailed one (the rating picker must not
 * flatten it). Each answer set is read with **one query, on first use**, then kept for the rest of the request, so a
 * page with 200 tiles costs at most three queries and a page with no tiles none. ("On your watchlist" comes with each
 * page's own batched marks query, per media type, in [TileActionsView.onWatchlist].) A failing query only loses the
 * mark (logged), never the page.
 */
class TileMarks(
    private val repository: TileMarksRepository,
    private val currentUser: () -> User?,
) {
    private val logger = LoggerFactory.getLogger(TileMarks::class.java)

    private val listCounts: Map<TileKey, Int> by lazy { load("lists", emptyMap()) { repository.findListCounts(it) } }
    private val detailedMovies: Set<Int> by lazy { load("detailed ratings", emptySet()) { repository.findDetailedMovieRatings(it) } }
    private val seasonRatedShows: Set<Int> by lazy { load("season ratings", emptySet()) { repository.findSeasonRatedShows(it) } }
    private val privateRatings: Set<TileKey> by lazy { load("private ratings", emptySet()) { repository.findPrivateRatings(it) } }

    /** How many of the viewer's own lists have this title (0: none). */
    fun listCount(type: MediaType, tmdbId: Int): Int = listCounts[TileKey(type, tmdbId)] ?: 0

    fun listCount(a: TileActionsView): Int = typeOf(a)?.let { listCount(it, a.tmdbId) } ?: 0

    fun inList(type: MediaType, tmdbId: Int): Boolean = listCount(type, tmdbId) > 0

    /** The tile's title is in at least one of the viewer's own lists. */
    fun inList(a: TileActionsView): Boolean = listCount(a) > 0

    /**
     * Fork (poster ladder, 2026-12-07): the tile's ☰ mark (on your watchlist / in your lists), visible only when it is
     * the highest rung of [TileLadder]. Null for a signed-out viewer: no ☰ at all.
     */
    fun saved(a: TileActionsView): TileSavedMark? =
        if (currentUser() == null) null else TileSavedMark.of(a, listCount(a))

    /** A rated movie whose rating has all five categories (shows: never, see [ratedBySeason]). */
    fun detailed(a: TileActionsView): Boolean =
        a.ratingDetailed || (a.isMovie && a.score != null && a.tmdbId in detailedMovies)

    /**
     * Fork: a show with at least one rated season, so its score is their average and the ★ picker offers "Rate seasons"
     * instead of a whole-show score (which would not be used).
     */
    fun ratedBySeason(a: TileActionsView): Boolean =
        !a.isMovie && a.type == "tv" && a.score != null && a.tmdbId in seasonRatedShows

    /**
     * Fork (2026-12-19): the viewer's rating of this title is private: a small lock on the ★ chip, and the picker's
     * Private box starts ticked. Tiles only ever show the viewer's own score, so this is about the viewer's own rating.
     */
    fun isPrivate(a: TileActionsView): Boolean =
        a.score != null && typeOf(a)?.let { TileKey(it, a.tmdbId) in privateRatings } == true

    /**
     * Fork (2026-12-07): the tile's Seen is locked: a rated movie ([TileActionsView.seenLocked]), or a seen show rated as a
     * whole (a score and no rated season, `SeenState.ratedAsWhole`), which the tile's own view can't tell from a season
     * average. Like the title page, its chooser then says "You rated it, so it stays seen" instead of offering
     * "Mark as not seen", which the server refuses.
     */
    fun seenLocked(a: TileActionsView): Boolean =
        a.seenLocked || (a.type == "tv" && a.seen && a.score != null && !ratedBySeason(a))

    private fun <T> load(what: String, none: T, query: (User.Id) -> T): T {
        val userId = currentUser()?.id ?: return none
        return try {
            query(userId)
        } catch (e: Exception) {
            logger.warn("Tile marks ({}) unavailable: {}", what, e.javaClass.simpleName)
            none
        }
    }

    private fun typeOf(a: TileActionsView): MediaType? = if (a.isMovie) MediaType.movie else if (a.type == "tv") MediaType.tvshow else null
}

/**
 * Puts a fresh, lazy [TileMarks] in the model of every page as `tileMarks`. Nothing is queried unless a tile renders,
 * so JSON endpoints and pages without posters pay nothing. Upstream controllers stay untouched.
 */
@ControllerAdvice
class TileMarksAdvice(
    private val repository: TileMarksRepository,
) {
    @ModelAttribute("tileMarks")
    fun tileMarks(): TileMarks = TileMarks(repository) { UserDetailsService.getCurrentUser() }
}
