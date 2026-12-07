package org.ratelog.watchlist.getwatchlist

import org.ratelog.Genre
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.TmdbId
import org.ratelog.movie.Movie
import org.ratelog.movie.MovieDescriptionRepository
import org.ratelog.movie.MovieRepository
import org.ratelog.movie.rating.Rating
import org.ratelog.movie.rating.RatingRepository
import org.ratelog.tvshow.TvDescriptionRepository
import org.ratelog.tvshow.TvShow
import org.ratelog.tvshow.TvShowRepository
import org.ratelog.tvshow.rating.TvRating
import org.ratelog.tvshow.rating.TvRatingRepository
import org.ratelog.user.User
import org.ratelog.watchlist.MediaStatus
import org.ratelog.watchlist.MediaStatusRepository
import org.ratelog.watchlist.WatchStatus
import org.ratelog.watchlist.seen.SeenState
import org.ratelog.watchlist.tonight.TitleRuntimeFiller
import org.ratelog.watchlist.tonight.TitleRuntimeRepository
import org.ratelog.watchlist.tonight.TonightFilters
import org.ratelog.watchlist.tonight.TonightView
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

data class GetWatchlist(
    val userId: User.Id,
    /** null = every status. */
    val status: WatchStatus?,
    /** null = movies and TV. */
    val mediaType: MediaType?,
    val lang: Lang,
    /**
     * Fork (2026-12-06, "What fits tonight"): the page's Length / Genre / Year filters and Sort. Non-null also loads the
     * stored lengths (and queues lookups of missing ones in the background); null (the API) lists the tab as it is.
     */
    val filters: TonightFilters? = null,
)

data class WatchlistItem(
    val mediaType: MediaType,
    val mediaId: Long,
    val tmdbId: Int,
    val title: String,
    val year: Int?,
    val posterPath: String?,
    /** The effective status ([WatchStatus.effective]): the progress status, or Want to watch when only on the watchlist. */
    val status: WatchStatus,
    /** The user's own score, if they rated it. */
    val score: Double?,
    /** When the status changed; for a title only on the watchlist (and on the To watch tab), when it was added. */
    val updatedAtEpochMs: Long,
    /** Release date (a show's first air date), for the Upcoming badge. */
    val releaseDate: LocalDate? = null,
    /** Fork (2026-11-24): on the watchlist (independent of [status]). */
    val onWatchlist: Boolean = status == WatchStatus.WANT_TO_WATCH,
    /** Seen (SeenState's rule: Watched, or rated). On the To watch tab that makes it a rewatch. */
    val seen: Boolean = false,
    /** Rated (a show: a rated season or a whole-show score). */
    val rated: Boolean = score != null,
    /** Fork ("What fits tonight"): the stored TMDB genres, TMDB average and length (a show's episode length). */
    val genres: List<Genre> = emptyList(),
    val tmdbScore: Double? = null,
    /** Only loaded with [GetWatchlist.filters]; null when no length is stored yet. */
    val runtimeMinutes: Int? = null,
) {
    /** The progress status alone (Watching / Watched / Dropped), null when it only is on the watchlist. */
    val progress: WatchStatus? get() = status.takeIf { it != WatchStatus.WANT_TO_WATCH }

    /** On the watchlist and already seen. */
    val rewatch: Boolean get() = onWatchlist && seen
}

data class Watchlist(
    val items: List<WatchlistItem>,
    /** Titles per status for the same media type filter; every status is present. */
    val counts: Map<WatchStatus, Int>,
    /** Fork ("What fits tonight"): titles on the tab before the filters. */
    val total: Int = items.size,
    /** Titles the length filter leaves out (or Shortest first lists last) because no length is stored yet. */
    val missingLength: Int = 0,
    /** How many of those lengths were just queued for a background lookup. */
    val lookingUp: Int = 0,
)

@Service
class GetWatchlistHandler(
    private val mediaStatusRepository: MediaStatusRepository,
    private val movieRepository: MovieRepository,
    private val movieDescriptionRepository: MovieDescriptionRepository,
    private val ratingRepository: RatingRepository,
    private val tvShowRepository: TvShowRepository,
    private val tvDescriptionRepository: TvDescriptionRepository,
    private val tvRatingRepository: TvRatingRepository,
    private val legacySeenRepository: LegacySeenRepository = LegacySeenRepository.NONE,
    private val runtimeRepository: TitleRuntimeRepository = TitleRuntimeRepository.NONE,
    private val runtimeFiller: TitleRuntimeFiller = TitleRuntimeFiller.NONE,
    private val clock: Clock = Clock.systemUTC(),
) {
    /**
     * Fork (2026-11-24): Want to watch (the To watch tab) is every title on the watchlist, seen ones (rewatches) included,
     * newest first. The other statuses come from the status table and say whether each title is on the watchlist too.
     * Without a status filter (the API) every title is listed once, under its effective status.
     * Fork (2026-12-06): a rated title with no status counts as seen, so Watched (the Seen tab) and its count include it
     * ([LegacySeenRepository]), dated by its rating.
     */
    @Transactional(readOnly = true)
    fun handle(query: GetWatchlist): Watchlist {
        val entries = mediaStatusRepository.findWatchlist(query.userId, query.mediaType)
        val listed = entries.map { it.mediaType to it.mediaId }.toSet()
        val legacySeen = legacySeenRepository.find(query.userId, query.mediaType)
        // The tab's titles with their statuses, then the items built from one batch load (fork, 2026-12-07: a query per
        // kind of data and media type, not about nine per title).
        val shown: List<Pair<MediaStatus, Boolean>> = when (query.status) {
            WatchStatus.WANT_TO_WATCH -> {
                val progress = mediaStatusRepository.findByUser(query.userId, null, query.mediaType)
                    .associateBy { it.mediaType to it.mediaId }
                entries.map { entry ->
                    val status = progress[entry.mediaType to entry.mediaId]?.status ?: WatchStatus.WANT_TO_WATCH
                    MediaStatus(entry.userId, entry.mediaType, entry.mediaId, status, entry.addedAtEpochMs) to true
                }
            }

            null -> {
                val withStatus = mediaStatusRepository.findByUser(query.userId, null, query.mediaType) + legacySeen
                val statused = withStatus.map { it.mediaType to it.mediaId }.toSet()
                val onlyListed = entries.filter { (it.mediaType to it.mediaId) !in statused }
                    .map { MediaStatus(it.userId, it.mediaType, it.mediaId, WatchStatus.WANT_TO_WATCH, it.addedAtEpochMs) }
                (withStatus + onlyListed)
                    .sortedByDescending { it.updatedAtEpochMs }
                    .map { it to ((it.mediaType to it.mediaId) in listed) }
            }

            WatchStatus.WATCHED -> (mediaStatusRepository.findByUser(query.userId, query.status, query.mediaType) + legacySeen)
                .sortedByDescending { it.updatedAtEpochMs }
                .map { it to ((it.mediaType to it.mediaId) in listed) }

            else -> mediaStatusRepository.findByUser(query.userId, query.status, query.mediaType)
                .map { it to ((it.mediaType to it.mediaId) in listed) }
        }
        val titles = loadTitles(query.userId, shown.map { it.first }, query.lang)
        val items = shown.mapNotNull { (status, onWatchlist) -> toItem(status, titles, onWatchlist) }
        val stored = mediaStatusRepository.countByStatus(query.userId, query.mediaType)
        val counts = stored +
            (WatchStatus.WATCHED to (stored[WatchStatus.WATCHED] ?: 0) + legacySeen.size) +
            (WatchStatus.WANT_TO_WATCH to entries.size)

        val allCounts = WatchStatus.entries.associateWith { counts[it] ?: 0 }
        val filters = query.filters ?: return Watchlist(items = items, counts = allCounts)

        val (withLengths, queued) = withLengths(items)
        val result = TonightView.apply(withLengths, filters, query.lang.locale)
        return Watchlist(
            items = result.items,
            counts = allCounts,
            total = result.total,
            missingLength = result.missingLength,
            lookingUp = if (result.missingLength > 0) queued else 0,
        )
    }

    /**
     * Fork ("What fits tonight"): the stored lengths of [items], one query per type. Titles whose length was never
     * looked up (or whose failed lookup is due again) are queued on the extras pool, at most a batch per view; the page
     * never waits for TMDB. Returns the items with their lengths and how many lookups were queued.
     */
    private fun withLengths(items: List<WatchlistItem>): Pair<List<WatchlistItem>, Int> {
        if (items.isEmpty()) return items to 0
        val nowMs = clock.millis()
        var queued = 0
        val lengths = items.groupBy { it.mediaType }.mapValues { (type, ofType) ->
            val stored = runtimeRepository.find(type, ofType.map { it.tmdbId }, nowMs)
            val pending = ofType.map { it.tmdbId }.distinct().filter { stored[it]?.pending ?: true }
            if (pending.isNotEmpty()) queued += runtimeFiller.fill(type, pending)
            stored
        }
        return items.map { it.copy(runtimeMinutes = lengths[it.mediaType]?.get(it.tmdbId)?.minutes) } to queued
    }

    /** What the tab's items need, read for all of them at once. */
    private class Titles(
        val movies: Map<Long, Movie>,
        val movieRatings: Map<Movie.Id, Rating>,
        /** The title in the viewer's metadata language, else English, by TMDB id. */
        val movieTitles: Map<TmdbId, String>,
        val shows: Map<Long, TvShow>,
        val showRatings: Map<TvShow.Id, TvRating>,
        val showNames: Map<TmdbId, String>,
    )

    /**
     * The titles, the user's ratings and the descriptions (metadata language and English together) of [statuses]: at most
     * three repository calls per media type, none for a type that isn't shown.
     */
    private fun loadTitles(userId: User.Id, statuses: List<MediaStatus>, lang: Lang): Titles {
        val langs = listOf(lang, Lang.en).distinct()
        fun <T> pick(descriptions: List<T>, tmdbId: (T) -> TmdbId, langOf: (T) -> Lang, text: (T) -> String): Map<TmdbId, String> =
            descriptions.groupBy(tmdbId).mapValues { (_, ofTitle) ->
                text(ofTitle.firstOrNull { langOf(it) == lang } ?: ofTitle.first { langOf(it) == Lang.en })
            }

        val movieIds = statuses.filter { it.mediaType == MediaType.movie }.map { Movie.Id(it.mediaId) }.distinct()
        val movies = if (movieIds.isEmpty()) emptyMap() else movieRepository.findByIds(movieIds).associateBy { it.id!!.value }
        val showIds = statuses.filter { it.mediaType == MediaType.tvshow }.map { TvShow.Id(it.mediaId) }.distinct()
        val shows = if (showIds.isEmpty()) emptyMap() else tvShowRepository.findByIds(showIds).associateBy { it.id!!.value }
        return Titles(
            movies = movies,
            movieRatings = if (movies.isEmpty()) emptyMap() else ratingRepository.findByMovieIdsAndUserId(movies.values.map { it.id!! }, userId),
            movieTitles = if (movies.isEmpty()) emptyMap() else pick(
                movieDescriptionRepository.findByTmdbIdsAndLangs(movies.values.map { it.tmdbId }, langs),
                { it.tmdbId }, { it.lang }, { it.title.value },
            ),
            shows = shows,
            showRatings = if (shows.isEmpty()) emptyMap() else tvRatingRepository.findByTvShowIdsAndUserId(shows.values.map { it.id!! }, userId),
            showNames = if (shows.isEmpty()) emptyMap() else pick(
                tvDescriptionRepository.findByTmdbIdsAndLangs(shows.values.map { it.tmdbId }, langs),
                { it.tmdbId }, { it.lang }, { it.name.value },
            ),
        )
    }

    private fun toItem(status: MediaStatus, titles: Titles, onWatchlist: Boolean): WatchlistItem? = when (status.mediaType) {
        MediaType.movie -> titles.movies[status.mediaId]?.let { movie ->
            val rating = titles.movieRatings[movie.id!!]
            WatchlistItem(
                mediaType = MediaType.movie,
                mediaId = status.mediaId,
                tmdbId = movie.tmdbId.value,
                title = titles.movieTitles[movie.tmdbId] ?: movie.originalTitle.value,
                year = movie.releaseYear,
                posterPath = movie.posterPath?.value,
                status = status.status,
                score = rating?.score?.value,
                updatedAtEpochMs = status.updatedAtEpochMs,
                releaseDate = movie.releaseDate,
                onWatchlist = onWatchlist,
                seen = SeenState(status.status.takeIf { it != WatchStatus.WANT_TO_WATCH }, rating != null).seen,
                rated = rating != null,
                genres = movie.genres,
                tmdbScore = movie.tmdbVoteAverage,
            )
        }

        MediaType.tvshow -> titles.shows[status.mediaId]?.let { show ->
            val rating = titles.showRatings[show.id!!]
            val rated = rating?.isRated == true
            WatchlistItem(
                mediaType = MediaType.tvshow,
                mediaId = status.mediaId,
                tmdbId = show.tmdbId.value,
                title = titles.showNames[show.tmdbId] ?: show.originalName.value,
                year = show.firstAirYear,
                posterPath = show.posterPath?.value,
                status = status.status,
                score = rating?.score?.value,
                updatedAtEpochMs = status.updatedAtEpochMs,
                releaseDate = show.firstAirDate,
                onWatchlist = onWatchlist,
                seen = SeenState(status.status.takeIf { it != WatchStatus.WANT_TO_WATCH }, rated, isTv = true).seen,
                rated = rated,
                genres = show.genres,
                tmdbScore = show.tmdbVoteAverage,
            )
        }
    }
}
