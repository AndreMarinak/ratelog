package org.ratelog.watchlist.seen

import org.ratelog.MediaType
import org.ratelog.rewatch.RewatchSummary
import org.ratelog.watchlist.WatchStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * The title page's actions (`templates/fragments/title-actions.html`): Seen, Watchlist, Rate and Add to list as four
 * equal toggles, then the small extras: Watching / Dropped for shows and the follow bell (only where it does something).
 */
data class TitleActionsView(
    val isTv: Boolean,
    /** `movie` / `tvshow`: the `mediaType` of POST /status. */
    val mediaType: String,
    /** Local id (movies.id / tv.id). */
    val mediaId: Long,
    val tmdbId: Int,
    /** `movie` / `tv`: the `type` of POST /seen/toggle. */
    val tileType: String,
    /** The page itself, sent as `back` so every form returns here. */
    val back: String,
    /** The progress status (Watching / Watched / Dropped), never Want to watch. */
    val status: WatchStatus?,
    val seen: Boolean,
    val seenLocked: Boolean,
    /**
     * Fork (2026-11-24): independent of Seen, so the Watchlist toggle works on seen and rated titles too and never asks:
     * adding a seen title keeps it seen (it used to ask first, since the one status couldn't be both).
     */
    val onWatchlist: Boolean,
    val upcoming: Boolean,
    /** "Dec 18, 2026" (next to the year), or null when upcoming without a date (or not upcoming). */
    val upcomingDate: String?,
    /** "Dec 18": the tile that stands in for Seen ("Out Dec 18"). */
    val upcomingShortDate: String?,
    /** Shows only: the compact Watching / Dropped control. */
    val watching: Boolean,
    val dropped: Boolean,
    /** A movie marked Watching or Dropped (older data, or set through the API): shown with a way to clear it. */
    val movieExtraStatus: WatchStatus?,
    val showFollow: Boolean,
    val followed: Boolean,
    /**
     * Fork (2026-11-24, rewatch log): rows in the log for this title. They count only while it is seen (the block is
     * hidden otherwise); kept when it is un-seen, so seeing it again brings the count back.
     */
    val rewatches: Int = 0,
    /** "Nov 24, 2026": the latest rewatch, or null with none. */
    val lastRewatch: String? = null,
    /** Rated (a show: a season or a whole-show score): Seen's menu says so instead of "Mark as not seen" on a movie. */
    val rated: Boolean = false,
) {
    val canToggleSeen: Boolean get() = !upcoming

    /**
     * Rewatches can be logged (Seen's menu) and counted on every released title, while it is seen (title-actions.js
     * follows Seen in place).
     */
    val canRewatch: Boolean get() = !upcoming

    /** The first watch plus the rewatches: "Seen 2×". */
    val watchCount: Int get() = 1 + rewatches

    companion object {
        fun of(
            type: MediaType,
            mediaId: Long,
            tmdbId: Int,
            status: WatchStatus?,
            rated: Boolean,
            releaseDate: LocalDate?,
            tmdbStatus: String?,
            followed: Boolean,
            today: LocalDate,
            locale: Locale,
            onWatchlist: Boolean,
            rewatch: RewatchSummary = RewatchSummary.NONE,
            zone: ZoneId = ZoneId.systemDefault(),
            /** A show with a whole-show score and no rated seasons: its Seen is locked like a rated movie's. */
            ratedAsWhole: Boolean = false,
        ): TitleActionsView {
            val state = SeenState(status, rated, isTv = type == MediaType.tvshow, onWatchlist = onWatchlist, ratedAsWhole = ratedAsWhole)
            val upcoming = ReleaseRules.isUpcoming(type, releaseDate, tmdbStatus, today)
            val isTv = type == MediaType.tvshow
            return TitleActionsView(
                isTv = isTv,
                mediaType = type.name,
                mediaId = mediaId,
                tmdbId = tmdbId,
                tileType = if (isTv) "tv" else "movie",
                back = if (isTv) "/tv/$tmdbId" else "/movie/$tmdbId",
                status = status,
                seen = state.seen,
                seenLocked = state.seenLocked,
                onWatchlist = state.onWatchlist,
                upcoming = upcoming,
                upcomingDate = if (upcoming) releaseDate?.let { ReleaseRules.longDate(it, locale) } else null,
                upcomingShortDate = if (upcoming) releaseDate?.let { ReleaseRules.shortDate(it, today, locale) } else null,
                watching = isTv && status == WatchStatus.WATCHING,
                dropped = isTv && status == WatchStatus.DROPPED,
                movieExtraStatus = status?.takeIf { !isTv && (it == WatchStatus.WATCHING || it == WatchStatus.DROPPED) },
                showFollow = ReleaseRules.showFollow(type, releaseDate, tmdbStatus, today, followed),
                followed = followed,
                rated = rated,
                rewatches = rewatch.rewatches,
                lastRewatch = rewatch.lastAtEpochMs?.let {
                    ReleaseRules.longDate(LocalDate.ofInstant(Instant.ofEpochMilli(it), zone), locale)
                },
            )
        }
    }
}
