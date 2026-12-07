package org.ratelog.customlist.share

import org.slf4j.LoggerFactory
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/**
 * Draws a shared list's link preview (fork, share links 2026-12-06): 1200x630 (the size Open Graph / iMessage / Slack
 * show large), the first five posters side by side on the app's dark background, then the list's name and
 * "30 movies · Ratelog". Missing posters are the app's empty cover slots, so a list with none still gets a plain card.
 * Text needs the JRE's fonts (DejaVu on the Alpine image); if they fail the image is drawn without text instead of failing.
 */
class PreviewImageRenderer {

    fun render(title: String, subtitle: String, posters: List<BufferedImage?>): ByteArray {
        val image = BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            background(g)
            posters(g, posters)
            try {
                text(g, title, subtitle)
            } catch (e: Throwable) {
                // No usable fonts in this JRE: the posters alone still make a fine preview.
                logger.warn("Preview text not drawn: {}", e.javaClass.simpleName)
            }
        } finally {
            g.dispose()
        }
        return ByteArrayOutputStream().use { out ->
            ImageIO.write(image, "png", out)
            out.toByteArray()
        }
    }

    private fun background(g: Graphics2D) {
        g.paint = GradientPaint(0f, 0f, BACKGROUND_TOP, 0f, HEIGHT.toFloat(), BACKGROUND)
        g.fillRect(0, 0, WIDTH, HEIGHT)
        // The app's accent as a thin bar along the bottom edge.
        g.color = ACCENT
        g.fillRect(0, HEIGHT - 8, WIDTH, 8)
    }

    private fun posters(g: Graphics2D, posters: List<BufferedImage?>) {
        val slots = (0 until POSTERS).map { posters.getOrNull(it) }
        val rowWidth = POSTERS * POSTER_W + (POSTERS - 1) * POSTER_GAP
        val left = (WIDTH - rowWidth) / 2
        slots.forEachIndexed { index, poster ->
            val x = left + index * (POSTER_W + POSTER_GAP)
            val shape = RoundRectangle2D.Float(x.toFloat(), POSTER_TOP.toFloat(), POSTER_W.toFloat(), POSTER_H.toFloat(), 18f, 18f)
            // Shadow, as on the app's list covers.
            g.color = Color(0, 0, 0, 110)
            g.fill(RoundRectangle2D.Float(x + 6f, POSTER_TOP + 10f, POSTER_W.toFloat(), POSTER_H.toFloat(), 18f, 18f))
            val clip = g.clip
            g.clip(shape)
            if (poster != null) {
                g.drawImage(poster, x, POSTER_TOP, POSTER_W, POSTER_H, null)
            } else {
                g.paint = GradientPaint(x.toFloat(), POSTER_TOP.toFloat(), EMPTY_LIGHT, (x + POSTER_W).toFloat(), (POSTER_TOP + POSTER_H).toFloat(), EMPTY_DARK)
                g.fill(shape)
            }
            g.clip = clip
            g.color = Color(255, 255, 255, 28)
            g.stroke = BasicStroke(2f)
            g.draw(shape)
        }
    }

    private fun text(g: Graphics2D, title: String, subtitle: String) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        val left = (WIDTH - (POSTERS * POSTER_W + (POSTERS - 1) * POSTER_GAP)) / 2
        val maxWidth = WIDTH - 2 * left
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 50)
        g.color = TEXT
        val lines = wrap(g, title, maxWidth, maxLines = 2)
        var y = POSTER_TOP + POSTER_H + 70
        lines.forEach { line ->
            g.drawString(line, left, y)
            y += 58
        }
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 28)
        g.color = TEXT_SOFT
        g.drawString(ellipsize(g, subtitle, maxWidth), left, y + 4)
    }

    /** Up to [maxLines] lines; the last one ends with "…" when the title is longer. */
    private fun wrap(g: Graphics2D, text: String, maxWidth: Int, maxLines: Int): List<String> {
        val metrics = g.fontMetrics
        val words = text.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var current = ""
        var index = 0
        while (index < words.size && lines.size < maxLines) {
            val candidate = if (current.isEmpty()) words[index] else "$current ${words[index]}"
            if (metrics.stringWidth(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
                index++
            } else {
                lines += current
                current = ""
            }
        }
        if (current.isNotEmpty() && lines.size < maxLines) lines += current
        if (index < words.size || lines.any { metrics.stringWidth(it) > maxWidth }) {
            val last = lines.removeAt(lines.lastIndex)
            lines += ellipsize(g, last + "…", maxWidth, force = true)
        }
        return lines
    }

    private fun ellipsize(g: Graphics2D, text: String, maxWidth: Int, force: Boolean = false): String {
        val metrics = g.fontMetrics
        if (!force && metrics.stringWidth(text) <= maxWidth) return text
        var cut = text.removeSuffix("…")
        while (cut.isNotEmpty() && metrics.stringWidth("$cut…") > maxWidth) cut = cut.dropLast(1)
        return cut.trimEnd() + "…"
    }

    companion object {
        const val WIDTH = 1200
        const val HEIGHT = 630
        const val POSTERS = 5
        private const val POSTER_W = 196
        private const val POSTER_H = 294
        private const val POSTER_GAP = 20
        private const val POSTER_TOP = 54

        private val BACKGROUND = Color(0x14, 0x12, 0x10) // --bg
        private val BACKGROUND_TOP = Color(0x22, 0x1d, 0x19)
        private val EMPTY_LIGHT = Color(0x31, 0x29, 0x24)
        private val EMPTY_DARK = Color(0x1e, 0x19, 0x16)
        private val ACCENT = Color(0xd9, 0x77, 0x57) // --accent, hsl(14.8 63.1% 59.6%)
        private val TEXT = Color(0xf5, 0xee, 0xe5) // --text
        private val TEXT_SOFT = Color(0xc5, 0xb3, 0xa2) // --text-soft

        private val logger = LoggerFactory.getLogger(PreviewImageRenderer::class.java)
    }
}
