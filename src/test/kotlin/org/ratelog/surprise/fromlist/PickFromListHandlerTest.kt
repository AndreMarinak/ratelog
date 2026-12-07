package org.ratelog.surprise.fromlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.Title
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.progress.ListFilter
import org.ratelog.customlist.progress.ListProgressFixture
import org.ratelog.extras.TmdbExtras
import org.ratelog.movie.MovieDescription
import org.ratelog.surprise.SurpriseKey
import org.ratelog.surprise.SurpriseTitleLoader
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryTitleExtrasRepository
import org.ratelog.test.InMemoryTvDescriptionRepository
import org.ratelog.user.User
import org.ratelog.watchlist.WatchStatus
import java.time.Instant
import kotlin.random.Random

class PickFromListHandlerTest {

    private val f = ListProgressFixture()
    private val descriptions = InMemoryMovieDescriptionRepository()
    private val extras = InMemoryTitleExtrasRepository()
    private val loader = SurpriseTitleLoader(f.movies, descriptions, f.shows, InMemoryTvDescriptionRepository(), extras)
    private val handler = PickFromListHandler(f.handler, loader, Random(7))
    private val owner = User.Id(1)
    private val viewer = User.Id(2)

    private fun pick(list: CustomList, filter: ListFilter, viewer: User.Id = this.viewer, previous: SurpriseKey? = null) =
        handler.handle(PickFromList(list.id!!, viewer, filter, previous))

    private fun titles(list: CustomList, filter: ListFilter, times: Int = 60): Set<String> =
        (1..times).map { pick(list, filter).getOrNull()!!.title!!.title }.toSet()

    @Test
    fun `each tab picks only from its own titles, all of them, by the viewer's own status`() {
        val list = f.list(owner)
        val (coco, up, moana, frozen) = listOf("Coco", "Up", "Moana", "Frozen").map(f::movie)
        val bluey = f.show("Bluey")
        f.add(list, coco, up, moana, frozen, bluey)
        f.status(viewer, coco, WatchStatus.WATCHED)
        f.rate(viewer, moana, 8.0)
        f.status(viewer, frozen, WatchStatus.WATCHING) // Watching is not seen
        f.status(owner, up, WatchStatus.WATCHED) // the owner's status never counts

        assertEquals(setOf("Coco", "Moana"), titles(list, ListFilter.SEEN))
        assertEquals(setOf("Up", "Frozen", "Bluey"), titles(list, ListFilter.UNSEEN))
        assertEquals(setOf("Coco", "Up", "Moana", "Frozen", "Bluey"), titles(list, ListFilter.ALL, times = 100))
        assertEquals(3, pick(list, ListFilter.UNSEEN).getOrNull()!!.count)
    }

    @Test
    fun `an empty tab or an empty list gives nothing to pick from`() {
        val list = f.list(owner)
        val coco = f.movie("Coco")
        f.add(list, coco)

        val pick = pick(list, ListFilter.SEEN).getOrNull()!!
        assertNull(pick.title)
        assertEquals(0, pick.count)
        assertNull(pick(f.list(owner, name = "Empty"), ListFilter.ALL).getOrNull()!!.title)
    }

    @Test
    fun `pick again never shows the same title twice in a row`() {
        val list = f.list(owner)
        f.add(list, *listOf("Coco", "Up", "Moana").map(f::movie).toTypedArray())
        var previous: SurpriseKey? = null
        repeat(40) {
            val next = pick(list, ListFilter.ALL, previous = previous).getOrNull()!!.title!!.key
            assertNotEquals(previous, next)
            previous = next
        }
        val solo = f.list(owner, name = "Solo")
        val coco = f.movie("Coco")
        f.add(solo, coco)
        val only = SurpriseKey(MediaType.movie, coco.id!!.value)
        assertEquals(only, pick(solo, ListFilter.ALL, previous = only).getOrNull()!!.title!!.key, "one title comes up again")
    }

    @Test
    fun `someone else's private list is never picked from, a public one is`() {
        val private = f.list(owner, isPublic = false, name = "Private")
        f.add(private, f.movie("Secret"))

        assertEquals(PickFromListError.NotAuthorized, pick(private, ListFilter.ALL).leftOrNull())
        assertEquals("Secret", pick(private, ListFilter.ALL, viewer = owner).getOrNull()!!.title!!.title, "the owner can")
        assertEquals(PickFromListError.ListNotFound, handler.handle(PickFromList(CustomList.Id(999), viewer, ListFilter.ALL)).leftOrNull())

        val public = f.list(owner, isPublic = true, name = "Public")
        f.add(public, f.movie("Open"))
        assertEquals("Open", pick(public, ListFilter.ALL).getOrNull()!!.title!!.title)
    }

    @Test
    fun `the card has the stored title, year, poster and length, never a TMDB call`() {
        val list = f.list(owner)
        val amelie = f.movies.save(org.ratelog.test.MovieFactory.aMovie(tmdbId = 194, originalTitle = "Le Fabuleux Destin d'Amélie Poulain", releaseYear = 2001, posterPath = "/a.jpg"))
        descriptions.saveAll(listOf(MovieDescription(null, amelie.tmdbId, Lang.en, Title("Amélie"), null)))
        extras.saveTmdb(MediaType.movie, amelie.tmdbId, TmdbExtras(null, null, null, null, 122, null, null, null), Instant.EPOCH, Instant.EPOCH)
        val show = f.shows.save(org.ratelog.test.TvShowFactory.aTvShow(originalName = "Bluey", firstAirYear = 2018, lastSeasonNumber = 3))
        val solo = f.list(owner, name = "Show")
        f.add(list, amelie)
        f.add(solo, show)

        val movie = pick(list, ListFilter.ALL).getOrNull()!!.title!!
        assertEquals("Amélie", movie.title)
        assertEquals(2001, movie.year)
        assertEquals("/a.jpg", movie.posterPath)
        assertEquals(122, movie.runtimeMinutes)
        assertEquals("/movie/194", movie.href)
        assertTrue(movie.isMovie)

        val tv = pick(solo, ListFilter.ALL).getOrNull()!!.title!!
        assertEquals("Bluey", tv.title)
        assertEquals(3, tv.seasons, "seasons from the show row when no extras are cached")
        assertNull(tv.runtimeMinutes)
        assertEquals("/tv/${show.tmdbId.value}", tv.href)
    }
}
