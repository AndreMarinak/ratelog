package org.ratelog.surprise

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.ratelog.MediaType
import kotlin.random.Random

class SurprisePickerTest {

    private val random = Random(42)
    private fun key(id: Long, type: MediaType = MediaType.movie) = SurpriseKey(type, id)
    private fun title(key: SurpriseKey) = SurpriseTitle(key, tmdbId = key.mediaId.toInt(), title = "T${key.mediaId}", year = 2000, posterPath = null)

    @Test
    fun `nothing to pick from gives nothing`() {
        assertNull(SurprisePicker.pick(emptyList<Int>(), null, random))
        assertEquals(SurprisePick(null, 0), SurprisePicker.draw(emptyList(), null, random) { title(it) })
    }

    @Test
    fun `one title is picked every time, even right after itself`() {
        assertEquals(7, SurprisePicker.pick(listOf(7), previous = 7, random))
        val only = key(7)
        assertEquals(SurprisePick(title(only), 1), SurprisePicker.draw(listOf(only), only, random) { title(it) })
    }

    @Test
    fun `pick again never repeats the title just shown, and every other title comes up`() {
        val candidates = (1..5).toList()
        var previous: Int? = null
        val seen = mutableSetOf<Int>()
        repeat(300) {
            val next = SurprisePicker.pick(candidates, previous, random)!!
            assertNotEquals(previous, next)
            seen += next
            previous = next
        }
        assertEquals(candidates.toSet(), seen)
    }

    @Test
    fun `two titles alternate`() {
        var previous = 1
        repeat(20) {
            val next = SurprisePicker.pick(listOf(1, 2), previous, random)!!
            assertEquals(3 - previous, next)
            previous = next
        }
    }

    @Test
    fun `a previous title that is not in the set changes nothing`() {
        repeat(50) { assertEquals(3, SurprisePicker.pick(listOf(3), previous = 9, random)) }
    }

    @Test
    fun `the draw skips titles it can't load and counts the whole set`() {
        val gone = key(1)
        val there = key(2)
        repeat(30) {
            assertEquals(SurprisePick(title(there), 2), SurprisePicker.draw(listOf(gone, there), null, random) { if (it == gone) null else title(it) })
        }
        assertEquals(SurprisePick(null, 1), SurprisePicker.draw(listOf(gone), null, random) { null })
    }

    @Test
    fun `keys round-trip through the exclude parameter and bad values are ignored`() {
        assertEquals(key(12), SurpriseKey.parse("movie:12"))
        assertEquals(key(7, MediaType.tvshow), SurpriseKey.parse(key(7, MediaType.tvshow).token))
        assertEquals(key(7, MediaType.tvshow), SurpriseKey.parse("tv:7"))
        assertEquals("movie:12", key(12).token)
        listOf(null, "", "movie", "movie:", "movie:x", "movie:-3", "book:1", "movie:1:2").forEach {
            assertNull(SurpriseKey.parse(it), "$it")
        }
    }
}
