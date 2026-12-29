package org.ratelog.feed

import arrow.core.getOrElse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.Score
import org.ratelog.SeasonNumber
import org.ratelog.Title
import org.ratelog.TmdbId
import org.ratelog.Username
import org.ratelog.feed.community.FeedQuery
import org.ratelog.feed.community.CommunityHandler
import org.ratelog.feed.community.people.ListCommunityPeople
import org.ratelog.feed.community.people.ListCommunityPeopleHandler
import org.ratelog.test.InMemoryCommunityPeopleRepository
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryFeedRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.ratelog.user.profile.GetProfile
import org.ratelog.user.profile.ProfileHandler

/**
 * Private ratings (2026-12-19) on the surfaces that show one account's ratings to another: the Community feed (Activity),
 * a profile, and the People counts. The owner keeps seeing theirs (with the lock); nobody else does. The SQL behind
 * [FeedRepository] is checked by RatingVisibilityAuditTest and, on PostgreSQL, by the `private-ratings` gate.
 */
class PrivateRatingsFeedTest {

    private val users = InMemoryUserRepository()
    private val feed = InMemoryFeedRepository()
    private val alice = users.save(UserFactory.aUser(username = "alice")).id!!
    private val bob = users.save(UserFactory.aUser(username = "bob")).id!!

    private var clock = 1_000L
    private fun row(owner: User.Id, name: String, tmdbId: Int, isPrivate: Boolean, season: Int? = null) {
        clock += 1000
        feed.add(owner, FeedItem(
            tmdbId = TmdbId(tmdbId),
            title = Title("Title $tmdbId"),
            score = Score(7.0),
            review = null,
            username = Username(name),
            userId = owner,
            createdAtEpochMs = clock,
            mediaType = if (season == null) MediaType.movie else MediaType.tvshow,
            seasonNumber = season?.let(::SeasonNumber),
            isPrivate = isPrivate,
        ))
    }

    init {
        row(alice, "alice", 949, isPrivate = false)       // Heat, public
        row(alice, "alice", 603, isPrivate = true)        // The Matrix, private
        row(alice, "alice", 1396, isPrivate = true, season = 1) // Breaking Bad S1: the show is private
        users.toggleFollow(bob, alice)
    }

    private val community = CommunityHandler(feed, users)
    private val profiles = ProfileHandler(users, feed, InMemoryCustomListRepository())

    @Test
    fun `a follower's Activity leaves out the private ratings, and counts only what it shows`() {
        val result = community.handle(FeedQuery(bob, 10, Lang.en)).getOrElse { fail("expected a feed") }

        assertEquals(listOf(949), result.feed.map { it.tmdbId.value })
        assertFalse(result.hasMore)
        assertTrue(result.feed.none { it.isPrivate })
        assertEquals(listOf(alice), result.feed.map { it.userId })
    }

    @Test
    fun `the owner's own Activity keeps them, marked private`() {
        val result = community.handle(FeedQuery(alice, 10, Lang.en)).getOrElse { fail("expected a feed") }

        assertEquals(setOf(949, 603, 1396), result.feed.map { it.tmdbId.value }.toSet())
        assertEquals(setOf(603, 1396), result.feed.filter { it.isPrivate }.map { it.tmdbId.value }.toSet())
    }

    @Test
    fun `someone else's view of a profile leaves them out, the owner's view keeps them with the lock`() {
        val asBob = profiles.handle(GetProfile(bob, alice, 10, Lang.en, Lang.en)).getOrElse { fail("expected a profile") }
        assertEquals(listOf(949), asBob.feed.map { it.tmdbId })
        assertFalse(asBob.hasMore)
        assertTrue(asBob.feed.none { it.privateRating })

        val asAlice = profiles.handle(GetProfile(alice, alice, 10, Lang.en, Lang.en)).getOrElse { fail("expected a profile") }
        assertEquals(3, asAlice.feed.size)
        assertEquals(setOf(603, 1396), asAlice.feed.filter { it.privateRating }.map { it.tmdbId }.toSet())
    }

    @Test
    fun `the profile asks the feed as the signed-in account, never as the profile's owner`() {
        val repository: FeedRepository = mock()
        ProfileHandler(users, repository, InMemoryCustomListRepository()).handle(GetProfile(bob, alice, 10, Lang.en, Lang.en))

        verify(repository).findAll(eq(listOf(alice)), eq(bob), any(), any())
        verify(repository).count(listOf(alice), bob)
        verify(repository, never()).findAll(any(), eq(alice), any(), any())
    }

    @Test
    fun `People counts are whatever the repository counts as visible (private ones left out in SQL)`() {
        val people = InMemoryCommunityPeopleRepository(users, mutableMapOf(alice to 1L))
        val listed = ListCommunityPeopleHandler(users, people).handle(ListCommunityPeople(bob)).getOrElse { fail("expected people") }

        assertEquals(1L, listed.people.single { it.id == alice }.ratingCount)
        assertTrue(listed.people.none { it.id == bob }, "the viewer is never listed, so a count is always someone else's")
    }
}
