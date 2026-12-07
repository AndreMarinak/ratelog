package org.ratelog.customlist.share

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/** Poster images by their stored TMDB path ("/abc.jpg"). Null for a path that is missing, invalid or failed to load. */
fun interface PosterImages {
    fun load(posterPaths: List<String?>): List<BufferedImage?>
}

/**
 * Posters straight from TMDB's image CDN (`image.tmdb.org/t/p/w342...`), the same files the pages show: no TMDB API
 * call and no API key (user 2026-12-06: anonymous visitors must not use API quota). Only stored poster paths of the
 * expected shape are fetched, in parallel, with short timeouts.
 */
@Component
class TmdbPosterImages : PosterImages {
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(3))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    override fun load(posterPaths: List<String?>): List<BufferedImage?> {
        val futures = posterPaths.map { path ->
            if (path == null || !POSTER_PATH.matches(path)) CompletableFuture.completedFuture(null)
            else client.sendAsync(
                HttpRequest.newBuilder(URI.create(IMAGE_BASE + path)).timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray(),
            ).thenApply { response ->
                if (response.statusCode() != 200 || response.body().size > MAX_BYTES) null
                else ImageIO.read(ByteArrayInputStream(response.body()))
            }.exceptionally { null }
        }
        return futures.map { future ->
            try {
                future.get(8, TimeUnit.SECONDS)
            } catch (e: Exception) {
                logger.debug("Poster not loaded: {}", e.javaClass.simpleName)
                null
            }
        }
    }

    companion object {
        const val IMAGE_BASE = "https://image.tmdb.org/t/p/w342"
        private val POSTER_PATH = Regex("""^/[A-Za-z0-9_-]{1,100}\.(jpg|jpeg|png)$""")
        private const val MAX_BYTES = 2_000_000
        private val logger = LoggerFactory.getLogger(TmdbPosterImages::class.java)
    }
}

/**
 * Preview PNGs, made once per version and kept in memory (link unfurlers ask for the same image again and again).
 * The key includes [PreviewVersion], so a list that changes (name, size, first posters) gets a new image and the old
 * one ages out. At most [MAX_ENTRIES] images (~100-200 KB each) and [MAX_RENDERS] renders at once.
 */
@Component
class SharePreviewImages(
    private val posters: PosterImages,
) {
    private val renderer = PreviewImageRenderer()
    private val renders = Semaphore(MAX_RENDERS)
    private val cache = object : LinkedHashMap<String, ByteArray>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean = size > MAX_ENTRIES
    }

    fun image(key: String, title: String, subtitle: String, posterPaths: List<String?>): ByteArray {
        synchronized(cache) { cache[key] }?.let { return it }
        if (!renders.tryAcquire(10, TimeUnit.SECONDS)) {
            // Busy: a plain card now, not cached, so the next request gets the real one.
            return renderer.render(title, subtitle, emptyList())
        }
        try {
            synchronized(cache) { cache[key] }?.let { return it }
            val images = posters.load(posterPaths.take(PreviewImageRenderer.POSTERS))
            val png = renderer.render(title, subtitle, images)
            // A preview whose posters all failed (CDN hiccup) isn't kept: the next unfurl tries again.
            val wanted = posterPaths.take(PreviewImageRenderer.POSTERS).count { it != null }
            if (wanted == 0 || images.any { it != null }) synchronized(cache) { cache[key] = png }
            return png
        } finally {
            renders.release()
        }
    }

    companion object {
        const val MAX_ENTRIES = 64
        const val MAX_RENDERS = 2
    }
}
