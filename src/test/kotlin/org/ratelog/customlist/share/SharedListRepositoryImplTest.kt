package org.ratelog.customlist.share

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.ratelog.Lang
import org.ratelog.TmdbId
import org.ratelog.Title
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.titles.ListTitleNames
import org.ratelog.movie.MovieDescription
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.tvshow.TvDescription

/** Share views name titles from stored translations, in the language asked for (fork, 2026-12-07). */
class SharedListRepositoryImplTest {

    private val dao = mock<SharedListDAO>()
    private val movies = InMemoryMovieDescriptionRepository()
    private val shows = InMemoryTvDescriptionRepository()
    private val repository = SharedListRepositoryImpl(dao, ListTitleNames(movies, shows))

    @Test
    fun `items use the stored translation in the language asked for, else English, else the original title`() {
        whenever(dao.findItems(3)).thenReturn(listOf(
            SharedListItemRow("movie", 129, "千と千尋の神隠し", 2001, "/a.jpg"),
            SharedListItemRow("tvshow", 71446, "La casa de papel", 2017, null),
            SharedListItemRow("movie", 555, "Original Only", 1999, null),
            SharedListItemRow("movie", null, null, null, null),
        ))
        movies.saveAll(listOf(
            MovieDescription(null, TmdbId(129), Lang.en, Title("Spirited Away"), null),
            MovieDescription(null, TmdbId(129), Lang.fr, Title("Le Voyage de Chihiro"), null),
        ))
        shows.saveAll(listOf(TvDescription(null, TmdbId(71446), Lang.en, Title("Money Heist"), null)))

        assertEquals(listOf("Spirited Away", "Money Heist", "Original Only", "Unknown"),
            repository.items(CustomList.Id(3), Lang.en).map { it.title })
        assertEquals(listOf("Le Voyage de Chihiro", "Money Heist", "Original Only", "Unknown"),
            repository.items(CustomList.Id(3), Lang.fr).map { it.title })
    }

    @Test
    fun `the header carries the owner's metadata language`() {
        whenever(dao.findHeader(4)).thenReturn(SharedListHeaderRow(4, "L", isPublic = true, isOfficial = true, numbered = true, ownerLang = "ja"))
        whenever(dao.findHeader(5)).thenReturn(SharedListHeaderRow(5, "L", isPublic = true, isOfficial = true, numbered = true, ownerLang = null))

        assertEquals(Lang.ja, repository.header(CustomList.Id(4))!!.ownerLang)
        assertEquals(Lang.en, repository.header(CustomList.Id(5))!!.ownerLang)
    }
}
