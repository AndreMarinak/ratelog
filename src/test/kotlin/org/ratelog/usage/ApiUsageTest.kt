package org.ratelog.usage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.ratelog.MediaType
import org.ratelog.TmdbId
import org.ratelog.test.FakeHttpServer
import org.ratelog.test.FakeHttpServer.Reply
import org.ratelog.test.MutableClock
import org.ratelog.extras.mdblist.MdbListClient
import org.ratelog.tmdb.TmdbBusyException
import org.ratelog.tmdb.TmdbRateLimiter
import org.springframework.web.client.RestClient
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

class ApiUsageTest {

    private class FakeStore : ApiUsageStore {
        val rows = HashMap<UsageKey, Long>()
        var failing = false
        override fun add(rows: Map<UsageKey, Long>) {
            if (failing) error("db down")
            rows.forEach { (k, n) -> this.rows.merge(k, n, Long::plus) }
        }
        override fun since(day: LocalDate) = rows.filterKeys { !it.day.isBefore(day) }
        override fun deleteBefore(day: LocalDate): Int {
            val old = rows.keys.filter { it.day.isBefore(day) }
            old.forEach { rows.remove(it) }
            return old.size
        }
    }

    private fun shared(source: UsageSource, metric: UsageMetric): Long = ApiUsageMeter.shared.pending().filterKeys { it.source == source && it.metric == metric }.values.sum()

    @Test
    fun `TMDB requests and error responses are counted by the interceptor`() {
        FakeHttpServer().use { server ->
            server.reply = { path -> if (path == "/ok") Reply(200, "{}") else Reply(500, "{}") }
            val client = RestClient.builder().baseUrl(server.baseUrl).requestInterceptor(ApiUsageInterceptor(UsageSource.tmdb)).build()
            val sent = shared(UsageSource.tmdb, UsageMetric.sent)
            val errors = shared(UsageSource.tmdb, UsageMetric.error)

            client.get().uri("/ok").retrieve().body(String::class.java)
            runCatching { client.get().uri("/bad").retrieve().body(String::class.java) }

            assertEquals(sent + 2, shared(UsageSource.tmdb, UsageMetric.sent))
            assertEquals(errors + 1, shared(UsageSource.tmdb, UsageMetric.error))
        }
    }

    @Test
    fun `a TMDB busy refusal is counted at the shared limiter`() {
        val limiter = TmdbRateLimiter(maxRequestsPerSecond = 1000, maxWait = Duration.ofMillis(30))
        repeat(1000) { limiter.acquire() }
        val busy = shared(UsageSource.tmdb, UsageMetric.busy)

        assertThrows<TmdbBusyException> { limiter.acquire() }

        assertEquals(busy + 1, shared(UsageSource.tmdb, UsageMetric.busy))
    }

    @Test
    fun `MDBList sent, 429, other errors and skipped-while-paused are counted, a 404 is not an error`() {
        FakeHttpServer().use { server ->
            val clock = MutableClock()
            val client = MdbListClient({ "k" }, baseUrl = server.baseUrl, clock = clock)
            val sent = shared(UsageSource.mdblist, UsageMetric.sent)
            val limited = shared(UsageSource.mdblist, UsageMetric.rate_limited)
            val errors = shared(UsageSource.mdblist, UsageMetric.error)
            val skipped = shared(UsageSource.mdblist, UsageMetric.skipped_paused)

            server.reply = { Reply(404, "{}") }
            client.fetch(MediaType.movie, TmdbId(1))
            server.reply = { Reply(500, "{}") }
            client.fetch(MediaType.movie, TmdbId(2))
            server.reply = { Reply(429, "{}", mapOf("Retry-After" to "60")) }
            client.fetch(MediaType.movie, TmdbId(3))
            client.fetch(MediaType.movie, TmdbId(4)) // paused: no request
            client.fetch(MediaType.movie, TmdbId(5))

            assertEquals(sent + 3, shared(UsageSource.mdblist, UsageMetric.sent))
            assertEquals(limited + 1, shared(UsageSource.mdblist, UsageMetric.rate_limited))
            assertEquals(errors + 1, shared(UsageSource.mdblist, UsageMetric.error))
            assertEquals(skipped + 2, shared(UsageSource.mdblist, UsageMetric.skipped_paused))
            assertEquals(3, server.requests.size)
        }
    }

    @Test
    fun `every RestClient in the app is built with the usage interceptor`() {
        val offenders = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .filter { f -> f.readText().contains("RestClient.builder()") && !f.readText().contains("ApiUsageInterceptor") }
            .map { it.name }.toList()
        assertTrue(offenders.isEmpty(), "RestClient without the usage meter: $offenders")
    }

    @Test
    fun `flush adds the counts to the stored ones and resets the meter`() {
        val clock = MutableClock()
        val meter = ApiUsageMeter(clock)
        val store = FakeStore()
        val service = ApiUsageService(store, meter, clock)
        repeat(3) { meter.record(UsageSource.tmdb, UsageMetric.sent) }

        service.flush()
        repeat(2) { meter.record(UsageSource.tmdb, UsageMetric.sent) }
        service.flush()

        assertEquals(5L, store.rows.values.single())
        assertTrue(meter.pending().isEmpty())
    }

    @Test
    fun `a failed flush keeps the counts for the next try and never throws`() {
        val clock = MutableClock()
        val meter = ApiUsageMeter(clock)
        val store = FakeStore().also { it.failing = true }
        val service = ApiUsageService(store, meter, clock)
        meter.record(UsageSource.mdblist, UsageMetric.sent)

        service.flush()
        assertEquals(1L, meter.pending().values.single())

        store.failing = false
        service.flush()
        assertEquals(1L, store.rows.values.single())
    }

    @Test
    fun `the report adds unflushed counts and lists 14 days newest first`() {
        val clock = MutableClock()
        val meter = ApiUsageMeter(clock)
        val store = FakeStore()
        val service = ApiUsageService(store, meter, clock)
        meter.record(UsageSource.mdblist, UsageMetric.sent)
        service.flush()
        meter.record(UsageSource.mdblist, UsageMetric.sent)

        val report = service.report(14)

        assertEquals(14, report.size)
        assertEquals(service.today(), report.first().day)
        assertEquals(2L, report.first()[UsageSource.mdblist, UsageMetric.sent])
        assertEquals(0L, report.last()[UsageSource.tmdb, UsageMetric.sent])
    }

    @Test
    fun `cleanup deletes rows older than 90 days`() {
        val clock = MutableClock()
        val store = FakeStore()
        val service = ApiUsageService(store, ApiUsageMeter(clock), clock)
        val today = service.today()
        store.rows[UsageKey(today.minusDays(91), UsageSource.tmdb, UsageMetric.sent)] = 1
        store.rows[UsageKey(today.minusDays(90), UsageSource.tmdb, UsageMetric.sent)] = 1
        store.rows[UsageKey(today, UsageSource.tmdb, UsageMetric.sent)] = 1

        service.cleanup()

        assertEquals(2, store.rows.size)
        assertTrue(store.rows.keys.none { it.day == today.minusDays(91) })
    }

    @Test
    fun `days roll over at UTC midnight`() {
        val clock = MutableClock()
        val meter = ApiUsageMeter(clock)
        clock.now = Instant.parse("2026-12-07T23:59:59Z")
        meter.record(UsageSource.tmdb, UsageMetric.sent)
        clock.now = Instant.parse("2026-12-08T00:00:01Z")
        meter.record(UsageSource.tmdb, UsageMetric.sent)

        assertEquals(setOf(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 8)), meter.pending().keys.map { it.day }.toSet())
    }
}
