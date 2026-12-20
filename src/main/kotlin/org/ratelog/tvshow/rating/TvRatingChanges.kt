package org.ratelog.tvshow.rating

import org.ratelog.SeasonNumber

/**
 * Fork (2026-12-06): what a TV rating save has to write, compared with what was read ([TvRating.stored]). Saving used to
 * delete every season row and re-insert the list read at the start of the request, so two quick saves (two seasons, or a
 * season and a whole-show score, from two tabs or the API) could drop one. Now each save only touches its own changes.
 */
data class TvRatingChanges(
    /** Seasons that were read and are gone now. */
    val deletedSeasons: Set<SeasonNumber>,
    /** Seasons that are new or differ from what was read. */
    val savedSeasons: List<SeasonRating>,
    /** The whole-show score (or its date) was set, changed or removed. */
    val showScoreChanged: Boolean,
    /** Fork (2026-12-19): the show's privacy was changed (a new rating: made private). */
    val privacyChanged: Boolean = false,
) {
    val isEmpty: Boolean get() = deletedSeasons.isEmpty() && savedSeasons.isEmpty() && !showScoreChanged && !privacyChanged

    companion object {
        fun of(rating: TvRating): TvRatingChanges {
            val before = rating.stored
            val read = before?.seasonRatings.orEmpty().associateBy { it.seasonNumber }
            val now = rating.seasonRatings.associateBy { it.seasonNumber }
            return TvRatingChanges(
                deletedSeasons = read.keys - now.keys,
                savedSeasons = now.values.filter { read[it.seasonNumber] != it },
                showScoreChanged = if (before == null) rating.showScore != null
                    else before.showScore != rating.showScore || before.showRatedAt != rating.showRatedAt,
                privacyChanged = if (before == null) rating.isPrivate else before.isPrivate != rating.isPrivate,
            )
        }
    }
}
