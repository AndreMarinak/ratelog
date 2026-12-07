package org.ratelog.api

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.web.filter.OncePerRequestFilter
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset

/**
 * Fork (2026-12-07): a size cap on `/api/v1` request bodies, first in the API chain. A declared `Content-Length` over
 * [maxBytes] is refused before anything is read; a body without one (chunked) is read up to [maxBytes] + 1 bytes and
 * refused when it goes past, otherwise replayed from that buffer. So each request holds at most [maxBytes] in memory,
 * however many run at once. The answer is `413 body_too_large` in the API's usual error JSON. The largest real body
 * (100 list items with titles) is a few kilobytes. Not a Spring bean on purpose (it belongs to the API chain only).
 */
class ApiBodyLimitFilter(private val maxBytes: Long) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val declared = request.contentLengthLong
        when {
            declared > maxBytes -> reject(response)
            declared < 0 && request.method.uppercase() in BODY_METHODS -> {
                val body = readAtMost(request.inputStream, maxBytes + 1)
                if (body.size > maxBytes) reject(response) else chain.doFilter(BufferedBodyRequest(request, body), response)
            }
            else -> chain.doFilter(request, response)
        }
    }

    private fun reject(response: HttpServletResponse) =
        writeJsonError(response, HttpStatus.PAYLOAD_TOO_LARGE, CODE, "Request body is larger than ${describe(maxBytes)}")

    private fun readAtMost(input: InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        var total = 0L
        while (total < limit) {
            val read = input.read(chunk, 0, minOf(chunk.size.toLong(), limit - total).toInt())
            if (read < 0) break
            out.write(chunk, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    /** The request with its (already read, bounded) body served from memory. */
    private class BufferedBodyRequest(request: HttpServletRequest, private val body: ByteArray) : HttpServletRequestWrapper(request) {
        override fun getContentLength(): Int = body.size
        override fun getContentLengthLong(): Long = body.size.toLong()
        override fun getInputStream(): ServletInputStream {
            val source = ByteArrayInputStream(body)
            return object : ServletInputStream() {
                override fun read(): Int = source.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len)
                override fun isFinished(): Boolean = source.available() == 0
                override fun isReady(): Boolean = true
                override fun setReadListener(listener: ReadListener?) = throw UnsupportedOperationException()
            }
        }
        override fun getReader(): BufferedReader =
            BufferedReader(InputStreamReader(inputStream, characterEncoding?.let(Charset::forName) ?: Charsets.UTF_8))
    }

    companion object {
        const val CODE = "body_too_large"
        const val DEFAULT_MAX_BYTES = 1_048_576L
        private val BODY_METHODS = setOf("POST", "PUT", "PATCH", "DELETE")

        fun describe(bytes: Long): String =
            if (bytes >= 1_048_576 && bytes % 1_048_576 == 0L) "${bytes / 1_048_576} MB" else "$bytes bytes"
    }
}
