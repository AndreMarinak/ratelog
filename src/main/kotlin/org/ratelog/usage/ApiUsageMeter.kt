package org.ratelog.usage

import org.slf4j.LoggerFactory
import org.springframework.http.HttpRequest
import org.springframework.http.client.ClientHttpRequestExecution
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.http.client.ClientHttpResponse
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class UsageSource { tmdb, mdblist }

enum class UsageMetric { sent, busy, error, rate_limited, skipped_paused }

data class UsageKey(val day: LocalDate, val source: UsageSource, val metric: UsageMetric)

/**
 * Fork (2026-12-07, internal usage meter): in-memory per-UTC-day counters for calls to TMDB and MDBList. Counting is one
 * atomic increment and never throws, so it cannot slow down or break a call. [ApiUsageService] flushes it to the database.
 * One process-wide instance ([shared]) is used by the rate limiter, the HTTP interceptors and the MDBList client.
 */
class ApiUsageMeter(private val clock: Clock = Clock.systemUTC()) {
    private val counts = ConcurrentHashMap<UsageKey, AtomicLong>()

    fun record(source: UsageSource, metric: UsageMetric) {
        try {
            val key = UsageKey(LocalDate.now(clock.withZone(ZoneOffset.UTC)), source, metric)
            counts.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()
        } catch (_: Exception) {
            // never let the meter affect a call
        }
    }

    /** Takes the counts not yet stored (and resets them). */
    fun drain(): Map<UsageKey, Long> {
        val out = HashMap<UsageKey, Long>()
        for ((key, n) in counts) {
            val v = n.getAndSet(0)
            if (v > 0) out[key] = v
        }
        counts.entries.removeIf { it.value.get() == 0L && it.key.day.isBefore(LocalDate.now(clock.withZone(ZoneOffset.UTC))) }
        return out
    }

    /** Puts counts back after a failed flush. */
    fun restore(rows: Map<UsageKey, Long>) {
        rows.forEach { (key, n) -> counts.computeIfAbsent(key) { AtomicLong() }.addAndGet(n) }
    }

    /** Counts not yet stored. */
    fun pending(): Map<UsageKey, Long> = counts.mapValues { it.value.get() }.filterValues { it > 0 }

    companion object {
        val shared = ApiUsageMeter()
    }
}

/**
 * Counts every real HTTP request of a TMDB or MDBList RestClient (so all six TMDB clients and the MDBList client are
 * covered by one line each in their builder): sent, plus error responses (4xx/5xx and I/O failures) or MDBList 429s.
 * A 404 from MDBList is a normal "no scores" answer, not an error.
 */
class ApiUsageInterceptor(private val source: UsageSource, private val meter: ApiUsageMeter = ApiUsageMeter.shared) : ClientHttpRequestInterceptor {
    private val logger = LoggerFactory.getLogger(ApiUsageInterceptor::class.java)

    override fun intercept(request: HttpRequest, body: ByteArray, execution: ClientHttpRequestExecution): ClientHttpResponse {
        meter.record(source, UsageMetric.sent)
        val response = try {
            execution.execute(request, body)
        } catch (e: Exception) {
            meter.record(source, UsageMetric.error)
            throw e
        }
        try {
            val status = response.statusCode.value()
            when {
                source == UsageSource.mdblist && status == 429 -> meter.record(source, UsageMetric.rate_limited)
                source == UsageSource.mdblist && status == 404 -> Unit
                status >= 400 -> meter.record(source, UsageMetric.error)
            }
        } catch (e: Exception) {
            logger.debug("usage meter could not read a status: {}", e.javaClass.simpleName)
        }
        return response
    }
}
