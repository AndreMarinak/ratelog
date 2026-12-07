package org.ratelog.api

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Fork (2026-12-07): the `/api/v1` body cap, declared and chunked, and how much it reads. */
class ApiBodyLimitFilterTest {
    private val limit = 1_000L
    private val filter = ApiBodyLimitFilter(limit)

    /** A request whose stream counts what was read; [declared] -1 = no Content-Length (chunked). */
    private class CountingRequest(private val body: ByteArray, private val declared: Long, method: String = "POST") :
        MockHttpServletRequest(method, "/api/v1/lists") {
        val bytesRead = AtomicLong()
        override fun getContentLengthLong(): Long = declared
        override fun getContentLength(): Int = declared.toInt()
        override fun getInputStream(): ServletInputStream {
            val source = body.inputStream()
            return object : ServletInputStream() {
                override fun read(): Int = source.read().also { if (it >= 0) bytesRead.incrementAndGet() }
                override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len).also { if (it > 0) bytesRead.addAndGet(it.toLong()) }
                override fun isFinished() = source.available() == 0
                override fun isReady() = true
                override fun setReadListener(listener: ReadListener?) = Unit
            }
        }
    }

    private class Run(val response: MockHttpServletResponse, val passedBody: ByteArray?)

    private fun run(request: CountingRequest): Run {
        val response = MockHttpServletResponse()
        var passed: ByteArray? = null
        filter.doFilter(request, response, FilterChain { req, _ -> passed = req.inputStream.readAllBytes() })
        return Run(response, passed)
    }

    @Test
    fun `a declared body over the cap is refused with 413 body_too_large, unread`() {
        val request = CountingRequest(ByteArray(5_000) { 'a'.code.toByte() }, declared = 5_000)
        val run = run(request)
        assertEquals(413, run.response.status)
        assertEquals("""{"error":"body_too_large","message":"Request body is larger than 1000 bytes"}""", run.response.contentAsString)
        assertEquals(null, run.passedBody, "the controller never runs")
        assertEquals(0, request.bytesRead.get(), "nothing was read")
    }

    @Test
    fun `a chunked body is read at most one byte past the cap, then refused`() {
        val request = CountingRequest(ByteArray(50_000), declared = -1)
        val run = run(request)
        assertEquals(413, run.response.status)
        assertTrue(request.bytesRead.get() <= limit + 1, "read ${request.bytesRead.get()} bytes")
    }

    @Test
    fun `bodies within the cap pass whole, chunked or not, and GETs are untouched`() {
        val body = """{"name":"Heist films"}""".toByteArray()
        assertEquals(String(body), String(run(CountingRequest(body, declared = -1)).passedBody!!))
        assertEquals(String(body), String(run(CountingRequest(body, declared = body.size.toLong())).passedBody!!))
        val exact = ByteArray(limit.toInt()) { 'x'.code.toByte() }
        assertEquals(limit.toInt(), run(CountingRequest(exact, declared = -1)).passedBody!!.size, "exactly the cap is fine")
        assertEquals(0, run(CountingRequest(ByteArray(0), declared = -1, method = "GET")).passedBody!!.size)
    }

    @Test
    fun `many oversized requests at once are each refused after a bounded read`() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val requests = (1..32).map { i -> CountingRequest(ByteArray(200_000), declared = if (i % 2 == 0) 200_000 else -1) }
            val statuses = pool.invokeAll(requests.map { r -> Callable { run(r).response.status } }).map { it.get(10, TimeUnit.SECONDS) }
            assertTrue(statuses.all { it == 413 }, "statuses $statuses")
            assertTrue(requests.all { it.bytesRead.get() <= limit + 1 }, "a request read more than the cap")
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `the message names the cap in MB when it is whole megabytes`() {
        assertEquals("1 MB", ApiBodyLimitFilter.describe(ApiBodyLimitFilter.DEFAULT_MAX_BYTES))
        assertEquals("1500 bytes", ApiBodyLimitFilter.describe(1_500))
    }
}
