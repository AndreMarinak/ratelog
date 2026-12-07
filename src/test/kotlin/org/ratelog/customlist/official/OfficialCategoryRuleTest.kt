package org.ratelog.customlist.official

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.ratelog.customlist.official.OfficialCategory.BEST
import org.ratelog.customlist.official.OfficialCategory.GENRES
import org.ratelog.customlist.official.OfficialCategory.PEOPLE
import org.ratelog.customlist.official.OfficialCategory.SERIES
import org.ratelog.customlist.official.OfficialCategory.TV

/** The category a list gets from its name when no admin picked one (the real official list names, 2026-12-06). */
class OfficialCategoryRuleTest {

    private fun assertCategory(expected: OfficialCategory, vararg names: String) =
        names.forEach { assertEquals(expected, OfficialCategoryRule.derive(it), it) }

    @Test
    fun `series lists, whatever the order is called`() = assertCategory(
        SERIES,
        "Star Wars Movies in Order",
        "Harry Potter & Wizarding World Movies in Order",
        "The Lord of the Rings & The Hobbit Movies in Order",
        "The Hunger Games Movies in Release Order",
        "MCU Movies in Chronological (Timeline) Order",
        "MCU Chronological Order - Films + Series",
        "Star Wars Chronological Order - Films + Live-Action Series",
        "The Godfather Trilogy in Order",
        "The Dark Knight Trilogy",
        "Disney Animated Classics in Order (WDAS 1-64)",
        "Mission: Impossible Movies in Order",
        "toy story movies in order",
    )

    @Test
    fun `tv lists`() = assertCategory(
        TV,
        "Best TV Shows of All Time — Consensus Top 50 (3 lists)",
        "Best Sitcoms of All Time — Consensus Top 30 (3 lists)",
        "Best Limited Series",
        "Television's Greatest Dramas",
    )

    @Test
    fun `genre and theme lists`() = assertCategory(
        GENRES,
        "Top 30 Horror Movies",
        "Best Comedies of All Time — Consensus Top 50 (5 lists)",
        "Best Christmas Movies - Top 30",
        "Best Hallmark Christmas Movies - Top 50",
        "Best Disney & Pixar Movies - Top 100",
        "Best Disney Movies - Top 25",
        "Every Pixar Movie, Ranked",
        "AFI's 100 Years...100 Laughs (2000)",
        "BBC Culture: The 100 Greatest Comedies of All Time (2017)",
        "Great Heist Films",
    )

    @Test
    fun `a person's best movies`() = assertCategory(
        PEOPLE,
        "Best Tom Hanks Movies - Top 25",
        "Best Robin Williams Movies",
        "Top 10 Meryl Streep Films",
        "Tom Hanks' Best Movies",
        "Every Nicolas Cage Movie, Ranked",
        "Essential Denzel Washington Performances",
    )

    @Test
    fun `everything else is best of all time`() = assertCategory(
        BEST,
        "AFI 100",
        "AFI's 100 Years...100 Movies (10th Anniversary Edition, 2007)",
        "IMDb Top 250 (as of 2026-11-23)",
        "IMDb Top 50",
        "50 Best Movies (Rotten Tomatoes)",
        "Best Movies of All Time — Consensus Top 50 (5 lists)",
        "Movies Every Guy Needs to See - Top 50",
        "Movies Every Girl Needs to See - Top 50",
        "Letterboxd Top 250 Films With the Most Fans — Top 100",
        "Sight and Sound Greatest Films of All Time 2022 (Critics' Poll) Top 100",
        "Academy Award for Best Picture — All Winners (1929–2026)",
        "Best Classic Hollywood Movies",
        "Best New York Movies",
        "",
    )

    @Test
    fun `words inside other words don't count`() {
        // "Star Wars" isn't "war", "Live-Action" isn't "action", "Showtime" isn't "shows".
        assertEquals(BEST, OfficialCategoryRule.derive("Star Wars: The Best Moments"))
        assertEquals(BEST, OfficialCategoryRule.derive("Live-Action Remakes Ranked"))
        assertEquals(BEST, OfficialCategoryRule.derive("Showtime Classics"))
    }

    @Test
    fun `a picked category wins over the name`() {
        assertEquals(BEST, effectiveCategory(BEST, "Star Wars Movies in Order"))
        assertEquals(SERIES, effectiveCategory(null, "Star Wars Movies in Order"))
    }

    @Test
    fun `categories parse from their keys only`() {
        assertEquals(SERIES, OfficialCategory.parse("series"))
        assertEquals(TV, OfficialCategory.parse(" TV "))
        assertNull(OfficialCategory.parse("auto"))
        assertNull(OfficialCategory.parse(""))
        assertNull(OfficialCategory.parse(null))
        assertEquals(listOf("best", "genres", "people", "series", "tv"), OfficialCategory.entries.map { it.key }, "tab order")
    }
}
