package org.ratelog.customlist.titles

import org.ratelog.movie.MovieDescriptionRepository
import org.ratelog.tmdb.TmdbClient
import org.ratelog.tmdb.TmdbError
import org.ratelog.tmdb.TmdbRateLimiter
import org.ratelog.tvshow.TvDescriptionRepository
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Stores the translations of titles that sit in a list without any (fork, 2026-12-07), so list pages and share views
 * can name them in the viewer's language from stored data ([ListTitleNames]). Titles normally get their translations
 * when they are first stored (opening a title page, `MediaImporter.ensure` on every add); this catches the ones whose
 * lookup failed then and that the daily sync skips (it only revisits active titles). Safe to run any time: only titles
 * with no stored translation, re-checked before saving, at most [BATCH] per type per run, at the background pace
 * ([TmdbRateLimiter.patiently]), and it stops when no TMDB key is set. Ten minutes after start, then daily; once every
 * list title has its translations, a run is two queries and no TMDB call.
 */
@Component
class ListTitleTranslationsBackfill(
    private val tmdbClient: TmdbClient,
    private val missing: MissingTranslationsRepository,
    private val movieDescriptions: MovieDescriptionRepository,
    private val tvDescriptions: TvDescriptionRepository,
) {
    private val logger = LoggerFactory.getLogger(ListTitleTranslationsBackfill::class.java)

    data class Outcome(val saved: Int, val failed: Int)

    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    fun scheduled() {
        try {
            val outcome = run(BATCH)
            if (outcome.saved + outcome.failed > 0) {
                logger.info("List title translations: {} stored, {} failed", outcome.saved, outcome.failed)
            }
        } catch (e: Exception) {
            logger.warn("List title translations backfill failed: {}", e.javaClass.simpleName)
        }
    }

    fun run(limit: Int): Outcome {
        val tally = Tally()
        for (title in missing.movies(limit)) {
            if (!tally.step({ movieDescriptions.existsAnyByTmdbId(title.tmdbId) }, { tmdbClient.movieTranslations(title.tmdbId, title.originalTitle) }, movieDescriptions::saveAll)) break
        }
        if (!tally.stopped) for (title in missing.shows(limit)) {
            if (!tally.step({ tvDescriptions.existsAnyByTmdbId(title.tmdbId) }, { tmdbClient.tvTranslations(title.tmdbId, title.originalTitle) }, tvDescriptions::saveAll)) break
        }
        return Outcome(tally.saved, tally.failed)
    }

    private class Tally {
        var saved = 0
        var failed = 0
        var stopped = false

        /** One title: fetch and save its translations unless some exist by now. False stops the run (no TMDB key). */
        fun <T> step(exists: () -> Boolean, fetch: () -> arrow.core.Either<TmdbError, List<T>>, save: (List<T>) -> Unit): Boolean {
            if (exists()) return true
            val result = try {
                TmdbRateLimiter.patiently(fetch)
            } catch (e: Exception) {
                failed++
                return true
            }
            return result.fold(
                { error ->
                    if (error == TmdbError.ApiKeyMissing) stopped = true else failed++
                    !stopped
                },
                { found ->
                    if (found.isNotEmpty() && !exists()) {
                        save(found)
                        saved++
                    }
                    true
                },
            )
        }
    }

    companion object {
        /** Titles per type per run: a day's worth of failed lookups at most, far under TMDB's limits. */
        const val BATCH = 100
    }
}
