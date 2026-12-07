package org.ratelog.customlist.titles

import arrow.core.left
import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.ratelog.Lang
import org.ratelog.TmdbId
import org.ratelog.Title
import org.ratelog.movie.MovieDescription
import org.ratelog.test.InMemoryMissingTranslationsRepository
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.tmdb.TmdbClient
import org.ratelog.tmdb.TmdbError
import org.ratelog.tvshow.TvDescription

/** The backfill stores translations only for list titles that have none (fork, 2026-12-07). */
class ListTitleTranslationsBackfillTest {

    private val tmdb = mock<TmdbClient>()
    private val missing = InMemoryMissingTranslationsRepository()
    private val movies = InMemoryMovieDescriptionRepository()
    private val shows = InMemoryTvDescriptionRepository()
    private val backfill = ListTitleTranslationsBackfill(tmdb, missing, movies, shows)

    private fun untranslated(id: Int, title: String) = UntranslatedTitle(TmdbId(id), Title(title))

    @Test
    fun `stores the missing translations and then the list shows the localized title`() {
        missing.movies += untranslated(129, "千と千尋の神隠し")
        missing.shows += untranslated(71446, "La casa de papel")
        whenever(tmdb.movieTranslations(TmdbId(129), Title("千と千尋の神隠し")))
            .thenReturn(listOf(MovieDescription(null, TmdbId(129), Lang.en, Title("Spirited Away"), null)).right())
        whenever(tmdb.tvTranslations(TmdbId(71446), Title("La casa de papel")))
            .thenReturn(listOf(TvDescription(null, TmdbId(71446), Lang.en, Title("Money Heist"), null)).right())

        assertEquals(ListTitleTranslationsBackfill.Outcome(saved = 2, failed = 0), backfill.run(10))

        val names = ListTitleNames(movies, shows).lookup(listOf(129), listOf(71446), Lang.en)
        assertEquals("Spirited Away", names.of(org.ratelog.MediaType.movie, 129, "千と千尋の神隠し"))
        assertEquals("Money Heist", names.of(org.ratelog.MediaType.tvshow, 71446, "La casa de papel"))
    }

    @Test
    fun `a title that got its translations meanwhile is skipped, and a failure doesn't stop the run`() {
        missing.movies += listOf(untranslated(1, "Done"), untranslated(2, "Broken"), untranslated(3, "Fine"))
        movies.saveAll(listOf(MovieDescription(null, TmdbId(1), Lang.en, Title("Done"), null)))
        whenever(tmdb.movieTranslations(TmdbId(2), Title("Broken"))).thenThrow(IllegalStateException("timeout"))
        whenever(tmdb.movieTranslations(TmdbId(3), Title("Fine")))
            .thenReturn(listOf(MovieDescription(null, TmdbId(3), Lang.en, Title("Fine"), null)).right())

        assertEquals(ListTitleTranslationsBackfill.Outcome(saved = 1, failed = 1), backfill.run(10))
        verify(tmdb, never()).movieTranslations(TmdbId(1), Title("Done"))
        assertEquals(1, movies.findAllByTmdbId(TmdbId(1)).size, "the existing row is left alone")
    }

    @Test
    fun `without a TMDB key the run stops at once`() {
        missing.movies += listOf(untranslated(1, "A"), untranslated(2, "B"))
        missing.shows += untranslated(3, "C")
        whenever(tmdb.movieTranslations(any(), any())).thenReturn(TmdbError.ApiKeyMissing.left())

        assertEquals(ListTitleTranslationsBackfill.Outcome(saved = 0, failed = 0), backfill.run(10))
        verify(tmdb, times(1)).movieTranslations(any(), any())
        verify(tmdb, never()).tvTranslations(any(), any())
        assertTrue(movies.findAllByTmdbId(TmdbId(2)).isEmpty())
    }
}
