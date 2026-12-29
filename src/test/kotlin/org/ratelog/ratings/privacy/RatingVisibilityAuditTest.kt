package org.ratelog.ratings.privacy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.feed.FeedDAO
import org.ratelog.feed.community.people.CommunityPeopleDAO
import org.springframework.data.jdbc.repository.query.Query
import java.io.File

/**
 * Private ratings (2026-12-19): the audit of every query that reads ratings, kept as a test so a new one can't slip
 * past it (docs/decisions/ratings.md "Private ratings").
 * - The two queries that show one account's ratings to another (the Community feed and profiles, the People counts)
 *   must leave private ratings out for everyone but their owner, in every branch.
 * - Every other file that reads the rating tables is listed here with why it only ever reads the viewer's own ratings.
 *   A new file that reads them fails this test until it is classified (and, if it shows ratings to others, filtered).
 * The SQL itself runs against PostgreSQL in the `private-ratings` release gate (two accounts, feed / profile / People / API).
 */
class RatingVisibilityAuditTest {

    /** Reads only `:userId`'s own ratings, and every caller passes the signed-in account (or the token's). */
    private val ownerOnly = mapOf(
        "movie/rating/RatingDAO.kt" to "the viewer's own rating (title page, Ratings tab, API, tiles)",
        "tvshow/rating/TvRatingDAO.kt" to "the viewer's own show and season ratings",
        "tvshow/rating/TvRatingRepository.kt" to "doc comment only",
        "home/HomeDAO.kt" to "Home rows: the viewer's statuses, watchlist and recently rated",
        "browse/BrowseLibraryDAO.kt" to "the viewer's marks on Discover / browse tiles",
        "customlist/progress/ListProgressDAO.kt" to "the viewer's marks and seen count on any list, never the list owner's",
        "stats/StatsDAO.kt" to "/stats: the viewer's own (no other account's stats page exists)",
        "recommendations/foryou/ForYouSeedDAO.kt" to "For you / Recommended: seeds from the viewer's own ratings",
        "tile/TileMarksDAO.kt" to "the viewer's tile marks (detailed, by season, private lock)",
        "ratings/unrated/UnratedSeenDAO.kt" to "the viewer's seen-but-unrated titles",
        "watchlist/getwatchlist/LegacySeen.kt" to "the viewer's rated titles with no status (Seen tab)",
    )

    /** Shows one account's ratings to another: must keep private ratings for their owner only. */
    private val sharedWithOthers = setOf(
        "feed/FeedDAO.kt",
        "feed/community/people/CommunityPeopleDAO.kt",
    )

    private val ratingTables = Regex("""\b(movie_ratings|tv_ratings|season_ratings)\b""")

    @Test
    fun `every file that reads the rating tables is classified`() {
        val root = File("src/main/kotlin/org/ratelog")
        assertTrue(root.isDirectory, "run from the project folder: ${root.absolutePath}")
        val found = root.walkTopDown().filter { it.isFile && it.extension == "kt" && ratingTables.containsMatchIn(it.readText()) }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .toSortedSet()
        assertEquals((ownerOnly.keys + sharedWithOthers).toSortedSet(), found,
            "a file that reads ratings was added or removed: classify it here (owner only, or shown to others and filtered)")
    }

    private fun queries(type: Class<*>, method: String): List<String> =
        type.methods.filter { it.name == method }.map { it.getAnnotation(Query::class.java).value }
            .also { assertTrue(it.isNotEmpty(), "$method has a @Query") }

    /** The UNION ALL branches of a query (the subqueries of one SELECT for a COUNT). */
    private fun branches(sql: String): List<String> = sql.split(Regex("""\bUNION ALL\b""")).map { it.trim() }

    @Test
    fun `the feed keeps private ratings for their owner in every branch, rows and count`() {
        for (method in listOf("findAll", "count")) {
            val sql = queries(FeedDAO::class.java, method).single()
            val parts = branches(sql)
            assertEquals(3, parts.size, "movies, seasons, whole shows: $method")
            parts.forEach { part ->
                assertTrue(Regex("""NOT\s+(COALESCE\()?\w+\.is_private""").containsMatchIn(part), "$method branch filters private ratings:\n$part")
                assertTrue(Regex("""OR\s+\w+\.user_id\s*=\s*:viewerId""").containsMatchIn(part), "$method branch lets the owner see their own:\n$part")
            }
        }
        // A season takes its show's flag.
        val rows = queries(FeedDAO::class.java, "findAll").single()
        assertTrue(rows.contains("LEFT JOIN tv_ratings p ON p.user_id = sr.user_id AND p.tv_show_id = sr.tv_show_id"), rows)
    }

    @Test
    fun `every feed branch carries the poster's id (the Community feed links to their profile)`() {
        val parts = branches(queries(FeedDAO::class.java, "findAll").single())
        parts.forEach { assertTrue(it.contains("u.id AS user_id"), it) }
    }

    @Test
    fun `People counts leave out private ratings (the viewer is never listed)`() {
        val sql = queries(CommunityPeopleDAO::class.java, "findAllExcept").single()
        assertTrue(sql.contains("u.id <> :viewerId"), sql)
        assertTrue(sql.contains("mr.user_id = u.id AND NOT mr.is_private"), "movie ratings: $sql")
        assertTrue(Regex("""season_ratings sr WHERE sr.user_id = u.id\s+AND NOT EXISTS \(SELECT 1 FROM tv_ratings p WHERE p.user_id = sr.user_id\s+AND p.tv_show_id = sr.tv_show_id AND p.is_private\)""")
            .containsMatchIn(sql), "seasons of a private show: $sql")
    }
}
