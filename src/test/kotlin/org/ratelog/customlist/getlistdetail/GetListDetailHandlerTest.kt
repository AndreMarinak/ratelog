package org.ratelog.customlist.getlistdetail

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.ListName
import org.ratelog.customlist.CustomList
import org.ratelog.Lang
import org.ratelog.Overview
import org.ratelog.Title
import org.ratelog.customlist.titles.ListTitleNames
import org.ratelog.movie.MovieDescription
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.tvshow.TvDescription
import org.ratelog.test.InMemoryMovieRepository
import org.ratelog.test.InMemoryTvShowRepository
import org.ratelog.user.User

class GetListDetailHandlerTest {

    private lateinit var customListRepository: InMemoryCustomListRepository
    private lateinit var movieRepository: InMemoryMovieRepository
    private lateinit var tvShowRepository: InMemoryTvShowRepository
    private lateinit var handler: GetListDetailHandler
    private val movieDescriptions = InMemoryMovieDescriptionRepository()
    private val tvDescriptions = InMemoryTvDescriptionRepository()

    @BeforeEach
    fun setUp() {
        customListRepository = InMemoryCustomListRepository()
        movieRepository = InMemoryMovieRepository()
        tvShowRepository = InMemoryTvShowRepository()
        handler = GetListDetailHandler(customListRepository, movieRepository, tvShowRepository, ListTitleNames(movieDescriptions, tvDescriptions))
    }

    @Test
    fun `should get list detail successfully when list is public`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("Public List"),
                isPublic = true,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val query = GetListDetailQuery(list.id!!, User.Id(2))

        val result = handler.handle(query)

        assertTrue(result.isRight())
        result.fold(
            { fail("Should not return error") },
            { retrievedList ->
                assertEquals(list.id, retrievedList.id)
                assertEquals("Public List", retrievedList.name)
            }
        )
    }

    @Test
    fun `should get list detail successfully when user is owner`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("Private List"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val query = GetListDetailQuery(list.id!!, User.Id(1))

        val result = handler.handle(query)

        assertTrue(result.isRight())
    }

    @Test
    fun `should return ListNotFound when list does not exist`() {
        val query = GetListDetailQuery(CustomList.Id(999), User.Id(1))

        val result = handler.handle(query)

        assertTrue(result.isLeft())
        assertEquals(GetListDetailError.ListNotFound, result.fold({ it }, { fail("Should not return success") }))
    }

    @Test
    fun `should return NotAuthorized when list is private and user is not owner`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("Private List"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val query = GetListDetailQuery(list.id!!, User.Id(2))

        val result = handler.handle(query)

        assertTrue(result.isLeft())
        assertEquals(GetListDetailError.NotAuthorized, result.fold({ it }, { fail("Should not return success") }))
    }

    @Test
    fun `a mixed list gets every title and the viewer's own follows`() {
        // Fork (2026-12-06): titles and follows are now read in a few queries per list instead of two per title.
        val heat = movieRepository.save(org.ratelog.test.MovieFactory.aMovie(originalTitle = "Heat", releaseYear = 1995))
        val ronin = movieRepository.save(org.ratelog.test.MovieFactory.aMovie(originalTitle = "Ronin"))
        val dark = tvShowRepository.save(org.ratelog.test.TvShowFactory.aTvShow(originalName = "Dark"))
        movieRepository.toggleFollow(User.Id(2), heat.id!!)
        tvShowRepository.toggleFollow(User.Id(2), dark.id!!)
        movieRepository.toggleFollow(User.Id(3), ronin.id!!)
        val list = customListRepository.save(CustomList(id = null, userId = User.Id(1), name = ListName("Mixed"), isPublic = true, createdAtEpochMs = 0L))
        listOf(heat.id!!.value to org.ratelog.MediaType.movie, dark.id!!.value to org.ratelog.MediaType.tvshow,
            ronin.id!!.value to org.ratelog.MediaType.movie, 9999L to org.ratelog.MediaType.movie).forEachIndexed { i, (id, type) ->
            customListRepository.addItem(org.ratelog.customlist.CustomListItem(null, list.id!!, id, type, i + 1, 0L))
        }

        val items = handler.handle(GetListDetailQuery(list.id!!, User.Id(2))).getOrNull()!!.items

        assertEquals(listOf("Heat", "Dark", "Ronin", "Unknown"), items.map { it.title })
        assertEquals(listOf(true, true, false, false), items.map { it.isFollowed }, "only the viewer's follows")
        assertEquals(1995, items[0].year)
        assertEquals(listOf(false, false, false, false), handler.handle(GetListDetailQuery(list.id!!, null)).getOrNull()!!.items.map { it.isFollowed })
    }

    @Test
    fun `titles show in the viewer's metadata language, else English, else the original title`() {
        // Fork (2026-12-07): list pages showed the original title ("千と千尋の神隠し"), unlike title pages and tiles.
        val spirited = movieRepository.save(org.ratelog.test.MovieFactory.aMovie(tmdbId = 129, originalTitle = "千と千尋の神隠し"))
        val amelie = movieRepository.save(org.ratelog.test.MovieFactory.aMovie(tmdbId = 194, originalTitle = "Le Fabuleux Destin d'Amélie Poulain"))
        val untranslated = movieRepository.save(org.ratelog.test.MovieFactory.aMovie(tmdbId = 555, originalTitle = "Original Only"))
        val money = tvShowRepository.save(org.ratelog.test.TvShowFactory.aTvShow(tmdbId = 71446, originalName = "La casa de papel"))
        movieDescriptions.saveAll(listOf(
            MovieDescription(null, spirited.tmdbId, Lang.en, Title("Spirited Away"), null),
            MovieDescription(null, spirited.tmdbId, Lang.de, Title("Chihiros Reise ins Zauberland"), Overview("x")),
            MovieDescription(null, amelie.tmdbId, Lang.en, Title("Amélie"), null),
        ))
        tvDescriptions.saveAll(listOf(TvDescription(null, money.tmdbId, Lang.en, Title("Money Heist"), null)))
        val list = customListRepository.save(CustomList(id = null, userId = User.Id(1), name = ListName("World"), isPublic = true, createdAtEpochMs = 0L))
        listOf(spirited.id!!.value to org.ratelog.MediaType.movie, amelie.id!!.value to org.ratelog.MediaType.movie,
            untranslated.id!!.value to org.ratelog.MediaType.movie, money.id!!.value to org.ratelog.MediaType.tvshow).forEachIndexed { i, (id, type) ->
            customListRepository.addItem(org.ratelog.customlist.CustomListItem(null, list.id!!, id, type, i + 1, 0L))
        }

        val english = handler.handle(GetListDetailQuery(list.id!!, User.Id(2), Lang.en)).getOrNull()!!.items
        val german = handler.handle(GetListDetailQuery(list.id!!, User.Id(2), Lang.de)).getOrNull()!!.items

        assertEquals(listOf("Spirited Away", "Amélie", "Original Only", "Money Heist"), english.map { it.title })
        assertEquals(listOf("Chihiros Reise ins Zauberland", "Amélie", "Original Only", "Money Heist"), german.map { it.title },
            "the viewer's language first, English when it has none")
    }
}
