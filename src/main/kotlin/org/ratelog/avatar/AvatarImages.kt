package org.ratelog.avatar

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

/** Why an upload was refused. */
sealed interface AvatarImageError {
    data object Empty : AvatarImageError
    /** Not a JPEG or PNG by its bytes (whatever its name or declared type says): HEIC, GIF, SVG, WebP, anything else. */
    data object UnsupportedType : AvatarImageError
    /** Wider or taller than [AvatarImages.MAX_SIDE] pixels, read from the header before anything is decoded. */
    data class TooLarge(val width: Int, val height: Int) : AvatarImageError
    /** A JPEG or PNG header, but the picture could not be decoded (cut off, CMYK JPEG, corrupt). */
    data object Unreadable : AvatarImageError
    /** [AvatarImages.MAX_AT_ONCE] pictures are already being processed; try again in a moment. */
    data object Busy : AvatarImageError
}

/** A processed picture: always a [AvatarImages.SIZE]-pixel square JPEG, with [version] = a hash of its bytes. */
class AvatarImage(val bytes: ByteArray, val version: String)

/**
 * Fork (profile pictures, 2026-12-19): turns an uploaded photo into the stored avatar. Never trusts the browser:
 *
 * 1. The type comes from the first bytes (JPEG `FF D8 FF`, PNG signature); anything else is refused, so SVG, GIF
 *    animations, HEIC and HTML pretending to be a JPEG never reach a decoder.
 * 2. The pixel size is read from the header only; a side over [MAX_SIDE] is refused before decoding.
 * 3. Decoding is bounded: only the centred square is decoded, subsampled so it is at most about 2 x [DECODE_TARGET]
 *    pixels on a side (a 48 MP iPhone photo decodes to about 1000 x 1000, ~3-4 MB), once, and never cached.
 * 4. It is scaled to [SIZE] x [SIZE], turned upright by its EXIF orientation, drawn on white (PNG transparency) and
 *    re-encoded as a JPEG. Only that new file is stored, so EXIF (GPS position, camera, date) never survives.
 *
 * At most [MAX_AT_ONCE] uploads are processed at a time, so memory stays bounded under parallel uploads.
 */
object AvatarImages {
    const val SIZE = 256
    const val MAX_SIDE = 8000
    const val MAX_AT_ONCE = 2
    private const val DECODE_TARGET = 512
    private const val QUALITY = 0.85f

    private val slots = Semaphore(MAX_AT_ONCE)

    enum class Format(val readerName: String) { JPEG("jpeg"), PNG("png") }

    fun sniff(bytes: ByteArray): Format? = when {
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> Format.JPEG
        bytes.size >= 8 && PNG_SIGNATURE.indices.all { bytes[it] == PNG_SIGNATURE[it] } -> Format.PNG
        else -> null
    }

    fun process(bytes: ByteArray): Either<AvatarImageError, AvatarImage> {
        if (bytes.isEmpty()) return AvatarImageError.Empty.left()
        val format = sniff(bytes) ?: return AvatarImageError.UnsupportedType.left()
        if (!slots.tryAcquire(5, TimeUnit.SECONDS)) return AvatarImageError.Busy.left()
        try {
            val square = decodeCentredSquare(bytes, format).fold({ return it.left() }, { it })
            val small = scaleTo(square, SIZE)
            val upright = if (format == Format.JPEG) orient(small, ExifOrientation.read(bytes)) else small
            val jpeg = encodeJpeg(upright)
            return AvatarImage(jpeg, versionOf(jpeg)).right()
        } finally {
            slots.release()
        }
    }

    fun versionOf(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(16)

    private fun decodeCentredSquare(bytes: ByteArray, format: Format): Either<AvatarImageError, BufferedImage> {
        val reader: ImageReader = ImageIO.getImageReadersByFormatName(format.readerName).asSequence().firstOrNull()
            ?: return AvatarImageError.Unreadable.left()
        return try {
            MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                reader.setInput(input, true, true)
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                if (width > MAX_SIDE || height > MAX_SIDE) return AvatarImageError.TooLarge(width, height).left()
                if (width < 1 || height < 1) return AvatarImageError.Unreadable.left()
                val side = minOf(width, height)
                val step = maxOf(1, side / DECODE_TARGET)
                val param = reader.defaultReadParam.apply {
                    sourceRegion = java.awt.Rectangle((width - side) / 2, (height - side) / 2, side, side)
                    setSourceSubsampling(step, step, 0, 0)
                }
                reader.read(0, param).right()
            }
        } catch (e: Exception) {
            // IIOException (corrupt, cut off, CMYK), IllegalArgumentException, runtime errors inside the codec.
            AvatarImageError.Unreadable.left()
        } finally {
            reader.dispose()
        }
    }

    /** Halves (bilinear) while that stays at or above [size], then one last bicubic step; drawn on white, as RGB. */
    private fun scaleTo(source: BufferedImage, size: Int): BufferedImage {
        var current = source
        var side = minOf(source.width, source.height)
        while (side / 2 >= size) {
            side /= 2
            current = draw(current, side, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        }
        return draw(current, size, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
    }

    private fun draw(source: BufferedImage, side: Int, interpolation: Any): BufferedImage {
        val out = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.color = Color.WHITE
            g.fillRect(0, 0, side, side)
            g.drawImage(source, 0, 0, side, side, null)
        } finally {
            g.dispose()
        }
        return out
    }

    /** Applies an EXIF orientation (1-8) to a square image, so it shows the way the camera held it. */
    fun orient(image: BufferedImage, orientation: Int): BufferedImage {
        if (orientation !in 2..8) return image
        val n = image.width - 1
        val out = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0..n) for (x in 0..n) {
            val (sx, sy) = when (orientation) {
                2 -> n - x to y              // mirrored
                3 -> n - x to n - y          // upside down
                4 -> x to n - y              // mirrored vertically
                5 -> y to x                  // transposed
                6 -> y to n - x              // turned: show it rotated 90° clockwise
                7 -> n - y to n - x          // transverse
                else -> n - y to x           // 8: show it rotated 90° anticlockwise
            }
            out.setRGB(x, y, image.getRGB(sx, sy))
        }
        return out
    }

    private fun encodeJpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream(32 * 1024)
        try {
            MemoryCacheImageOutputStream(out).use { stream ->
                writer.output = stream
                val param = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = QUALITY
                }
                writer.write(null, IIOImage(image, null, null), param)
            }
        } finally {
            writer.dispose()
        }
        return out.toByteArray()
    }

    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
}

/** Reads the EXIF orientation tag (0x0112) of a JPEG from its raw bytes; 1 (upright) when there is none or it is odd. */
object ExifOrientation {
    fun read(jpeg: ByteArray): Int {
        var i = 2
        while (i + 4 <= jpeg.size) {
            if (jpeg[i] != 0xFF.toByte()) return 1
            val marker = jpeg[i + 1].toInt() and 0xFF
            if (marker == 0xD8 || marker in 0xD0..0xD7 || marker == 0x01) { i += 2; continue }
            if (marker == 0xFF) { i += 1; continue }
            if (marker == 0xDA || marker == 0xD9) return 1 // image data starts: no EXIF before it
            val length = u16(jpeg, i + 2, bigEndian = true)
            if (length < 2 || i + 2 + length > jpeg.size) return 1
            if (marker == 0xE1) {
                val found = fromApp1(jpeg, i + 4, length - 2)
                if (found != null) return found
            }
            i += 2 + length
        }
        return 1
    }

    private fun fromApp1(b: ByteArray, start: Int, length: Int): Int? {
        val end = start + length
        if (length < 14) return null
        val header = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0) // "Exif\0\0"
        if (header.indices.any { b[start + it] != header[it] }) return null
        val tiff = start + 6
        val bigEndian = when {
            b[tiff] == 0x4D.toByte() && b[tiff + 1] == 0x4D.toByte() -> true  // "MM"
            b[tiff] == 0x49.toByte() && b[tiff + 1] == 0x49.toByte() -> false // "II"
            else -> return null
        }
        if (u16(b, tiff + 2, bigEndian) != 42) return null
        val ifd = tiff + u32(b, tiff + 4, bigEndian)
        if (ifd < tiff || ifd + 2 > end) return null
        val count = u16(b, ifd, bigEndian)
        for (e in 0 until count) {
            val entry = ifd + 2 + e * 12
            if (entry + 12 > end) return null
            if (u16(b, entry, bigEndian) == 0x0112) {
                val value = u16(b, entry + 8, bigEndian)
                return if (value in 1..8) value else 1
            }
        }
        return null
    }

    private fun u16(b: ByteArray, at: Int, bigEndian: Boolean): Int {
        val x = b[at].toInt() and 0xFF
        val y = b[at + 1].toInt() and 0xFF
        return if (bigEndian) (x shl 8) or y else (y shl 8) or x
    }

    private fun u32(b: ByteArray, at: Int, bigEndian: Boolean): Int {
        if (at + 4 > b.size) return -1
        val v = (0..3).map { b[at + it].toLong() and 0xFF }
        val n = if (bigEndian) (v[0] shl 24) or (v[1] shl 16) or (v[2] shl 8) or v[3] else (v[3] shl 24) or (v[2] shl 16) or (v[1] shl 8) or v[0]
        return if (n > Int.MAX_VALUE) -1 else n.toInt()
    }
}
