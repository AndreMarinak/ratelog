package org.ratelog.avatar

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import javax.imageio.ImageIO

/** Test pictures made in memory (no binary files in the repo). */
object AvatarTestImages {
    /** A landscape photo stand-in: top half red, bottom half blue, with some noise so it doesn't compress to nothing. */
    fun twoTone(width: Int, height: Int, alpha: Boolean = false, noise: Boolean = true): BufferedImage {
        val img = BufferedImage(width, height, if (alpha) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        val rnd = java.util.Random(7)
        val row = IntArray(width)
        for (y in 0 until height) {
            val base = if (y < height / 2) 0xD02020 else 0x2030D0
            for (x in 0 until width) {
                val n = if (noise) rnd.nextInt(24) else 0
                val r = ((base shr 16) and 0xFF) + n - 12
                val g = ((base shr 8) and 0xFF) + n - 12
                val b = (base and 0xFF) + n - 12
                row[x] = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
            }
            img.setRGB(0, y, width, 1, row, 0, width)
        }
        return img
    }

    fun jpeg(img: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(img, "jpeg", it) }.toByteArray()
    fun png(img: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()

    /** A transparent PNG with an opaque red square in the middle. */
    fun transparentPng(side: Int): ByteArray {
        val img = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
        for (y in side / 4 until side * 3 / 4) for (x in side / 4 until side * 3 / 4) img.setRGB(x, y, 0xFFD02020.toInt())
        return png(img)
    }

    /**
     * [jpeg] with an EXIF APP1 segment right after SOI: the [orientation] tag and a GPS-looking ASCII tag ("GPS 51.5N"),
     * so a test can check none of it survives.
     */
    fun withExif(jpeg: ByteArray, orientation: Int): ByteArray {
        val tiff = java.io.ByteArrayOutputStream()
        fun u16(v: Int) { tiff.write((v shr 8) and 0xFF); tiff.write(v and 0xFF) }
        fun u32(v: Int) { u16((v shr 16) and 0xFFFF); u16(v and 0xFFFF) }
        val secret = "GPS 51.5007N 0.1246W\u0000".toByteArray()
        tiff.write('M'.code); tiff.write('M'.code); u16(42); u32(8)
        u16(2)                                                      // two entries
        u16(0x0112); u16(3); u32(1); u16(orientation); u16(0)       // Orientation, SHORT
        u16(0x010E); u16(2); u32(secret.size); u32(8 + 2 + 24 + 4)  // ImageDescription, ASCII, at the offset below
        u32(0)                                                      // no next IFD
        tiff.write(secret)
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff.toByteArray()
        val length = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), (length and 0xFF).toByte()) + payload
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    /** Only a PNG signature and an IHDR claiming [width] x [height]: a header with no picture behind it. */
    fun pngHeaderOnly(width: Int, height: Int): ByteArray {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val data = java.nio.ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(6).put(0).put(0).put(0).array()
        val type = "IHDR".toByteArray()
        val crc = CRC32().apply { update(type); update(data) }.value.toInt()
        val chunk = java.nio.ByteBuffer.allocate(4 + 4 + 13 + 4).putInt(13).put(type).put(data).putInt(crc).array()
        return sig + chunk
    }

    fun color(rgb: Int) = Color(rgb)
}
