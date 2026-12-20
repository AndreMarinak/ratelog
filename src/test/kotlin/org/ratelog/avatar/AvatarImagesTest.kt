package org.ratelog.avatar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.ratelog.avatar.AvatarTestImages.jpeg
import org.ratelog.avatar.AvatarTestImages.png
import org.ratelog.avatar.AvatarTestImages.twoTone
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.lang.management.ManagementFactory
import javax.imageio.ImageIO

/**
 * Profile pictures (fork, 2026-12-19): the server side of "we auto size it down". Whatever comes in, what is stored is a
 * 256 px square JPEG the server wrote itself (no EXIF), and nothing but a JPEG or PNG of sane dimensions is decoded.
 */
class AvatarImagesTest {

    private fun ok(bytes: ByteArray): AvatarImage = AvatarImages.process(bytes).fold({ error("refused: $it") }, { it })
    private fun refused(bytes: ByteArray): AvatarImageError = AvatarImages.process(bytes).fold({ it }, { error("accepted") })
    private fun decode(bytes: ByteArray): BufferedImage = ImageIO.read(ByteArrayInputStream(bytes))
    private fun red(rgb: Int) = (rgb shr 16) and 0xFF
    private fun blue(rgb: Int) = rgb and 0xFF
    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean =
        (0..haystack.size - needle.size).any { i -> needle.indices.all { haystack[i + it] == needle[it] } }

    @Test
    fun `a big phone photo becomes a 256 px square JPEG of a few KB`() {
        val photo = jpeg(twoTone(4032, 3024))
        assertTrue(photo.size > 1_000_000, "the test photo is big: ${photo.size} bytes")

        val image = ok(photo)

        assertEquals(AvatarImages.Format.JPEG, AvatarImages.sniff(image.bytes))
        val stored = decode(image.bytes)
        assertEquals(256, stored.width)
        assertEquals(256, stored.height)
        assertTrue(image.bytes.size < 40_000, "stored ${image.bytes.size} bytes")
        assertTrue(image.version.matches(Regex("[0-9a-f]{16}")), image.version)
        // The centred square of a top-red / bottom-blue landscape: red on top, blue below.
        assertTrue(red(stored.getRGB(128, 20)) > 150 && blue(stored.getRGB(128, 235)) > 150)
    }

    @Test
    fun `the same picture gets the same version and a different one another`() {
        val a = jpeg(twoTone(600, 600))
        assertEquals(ok(a).version, ok(a).version)
        assertFalse(ok(a).version == ok(png(twoTone(600, 400, noise = false))).version)
    }

    @Test
    fun `a PNG with transparency is drawn on white`() {
        val image = ok(AvatarTestImages.transparentPng(400))

        val stored = decode(image.bytes)
        assertEquals(256, stored.width)
        val corner = stored.getRGB(5, 5)
        assertTrue(red(corner) > 240 && blue(corner) > 240 && ((corner shr 8) and 0xFF) > 240, "corner is white: ${Integer.toHexString(corner)}")
        val middle = stored.getRGB(128, 128)
        assertTrue(red(middle) > 180 && blue(middle) < 80, "middle stays red: ${Integer.toHexString(middle)}")
    }

    @Test
    fun `a file pretending to be a JPEG is refused by its bytes`() {
        // An SVG, a GIF and an HTML page, whatever name or type the browser gave them.
        assertEquals(AvatarImageError.UnsupportedType, refused("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".toByteArray()))
        assertEquals(AvatarImageError.UnsupportedType, refused("GIF89a".toByteArray() + ByteArray(100)))
        assertEquals(AvatarImageError.UnsupportedType, refused("<!DOCTYPE html><html></html>".toByteArray()))
        // HEIC (an iPhone original without the browser's conversion): an ISO box, not a JPEG.
        assertEquals(AvatarImageError.UnsupportedType, refused(byteArrayOf(0, 0, 0, 0x18) + "ftypheic".toByteArray() + ByteArray(64)))
        // A JPEG start followed by junk: sniffed as JPEG, then it can't be decoded.
        assertEquals(AvatarImageError.Unreadable, refused(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(500) { 0x41 }))
        // A real JPEG cut in half.
        val whole = jpeg(twoTone(800, 600))
        assertEquals(AvatarImageError.Unreadable, refused(whole.copyOfRange(0, 600)))
        assertEquals(AvatarImageError.Empty, refused(ByteArray(0)))
    }

    @Test
    fun `huge dimensions are refused from the header, before anything is decoded`() {
        // A header with no picture behind it: refused as too large, not as unreadable, so nothing was decoded.
        assertEquals(AvatarImageError.TooLarge(9000, 20), refused(AvatarTestImages.pngHeaderOnly(9000, 20)))
        assertEquals(AvatarImageError.TooLarge(20_000, 20_000), refused(AvatarTestImages.pngHeaderOnly(20_000, 20_000)))
        assertEquals(AvatarImageError.TooLarge(8001, 8001), refused(AvatarTestImages.pngHeaderOnly(8001, 8001)))
    }

    @Test
    fun `EXIF is stripped, GPS included`() {
        val photo = AvatarTestImages.withExif(jpeg(twoTone(1200, 900)), orientation = 1)
        assertTrue(containsBytes(photo, "Exif".toByteArray()) && containsBytes(photo, "GPS 51.5007N".toByteArray()))

        val image = ok(photo)

        assertFalse(containsBytes(image.bytes, "Exif".toByteArray()), "no EXIF header")
        assertFalse(containsBytes(image.bytes, "GPS".toByteArray()), "no GPS text")
        assertFalse(containsBytes(image.bytes, byteArrayOf(0xFF.toByte(), 0xE1.toByte())), "no APP1 segment")
    }

    @Test
    fun `a sideways phone photo is turned upright by its EXIF orientation`() {
        // Stored landscape, top red; orientation 6 = show it turned 90° clockwise, so the red top ends up on the right.
        val photo = AvatarTestImages.withExif(jpeg(twoTone(1200, 900)), orientation = 6)
        assertEquals(6, ExifOrientation.read(photo))

        val stored = decode(ok(photo).bytes)

        assertTrue(red(stored.getRGB(235, 128)) > 150, "right side red")
        assertTrue(blue(stored.getRGB(20, 128)) > 150, "left side blue")
    }

    @Test
    fun `orientations 1 to 8 map the corners the EXIF way`() {
        val src = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB).apply {
            setRGB(0, 0, 1); setRGB(1, 0, 2); setRGB(0, 1, 3); setRGB(1, 1, 4)
        }
        fun corners(o: Int) = AvatarImages.orient(src, o).let { listOf(it.getRGB(0, 0), it.getRGB(1, 0), it.getRGB(0, 1), it.getRGB(1, 1)).map { v -> v and 0xFF } }
        assertEquals(listOf(1, 2, 3, 4), corners(1))
        assertEquals(listOf(2, 1, 4, 3), corners(2))
        assertEquals(listOf(4, 3, 2, 1), corners(3))
        assertEquals(listOf(3, 4, 1, 2), corners(4))
        assertEquals(listOf(1, 3, 2, 4), corners(5))
        assertEquals(listOf(3, 1, 4, 2), corners(6))
        assertEquals(listOf(4, 2, 3, 1), corners(7))
        assertEquals(listOf(2, 4, 1, 3), corners(8))
    }

    @Test
    fun `odd EXIF never breaks an upload`() {
        assertEquals(1, ExifOrientation.read(jpeg(twoTone(50, 50))))
        val truncated = AvatarTestImages.withExif(jpeg(twoTone(50, 50)), 6).let { it.copyOfRange(0, 30) }
        assertEquals(1, ExifOrientation.read(truncated))
        assertEquals(1, ExifOrientation.read(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }

    @Test
    fun `small and odd shaped pictures still come out as a 256 px square`() {
        listOf(twoTone(40, 40), twoTone(3000, 200), twoTone(10, 900)).forEach {
            val stored = decode(ok(png(it)).bytes)
            assertEquals(256, stored.width)
            assertEquals(256, stored.height)
        }
    }

    /**
     * Memory: a 7999 x 6000 (48 MP) photo is decoded subsampled, about 1000 x 1000. Prints what processing allocated on
     * this thread (all allocations, garbage included; the live peak is smaller) and how long it took.
     */
    @Test
    fun `a 48 MP photo is processed within a bounded allocation`() {
        val photo = jpeg(twoTone(7999, 6000))
        val threads = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().id
        ok(jpeg(twoTone(600, 600))) // warm up the codecs
        val before = threads.getThreadAllocatedBytes(id)
        val started = System.nanoTime()
        val image = ok(photo)
        val ms = (System.nanoTime() - started) / 1_000_000
        val allocated = threads.getThreadAllocatedBytes(id) - before
        println("avatar memory: ${photo.size} byte 48 MP JPEG -> ${image.bytes.size} bytes stored; " +
            "allocated ${allocated / 1024 / 1024} MB on the thread, $ms ms (a full decode alone would be ${7999L * 6000 * 4 / 1024 / 1024} MB)")
        assertTrue(allocated < 64L * 1024 * 1024, "allocated ${allocated / 1024 / 1024} MB")
    }
}
