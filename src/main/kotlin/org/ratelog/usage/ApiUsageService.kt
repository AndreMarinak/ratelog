package org.ratelog.usage

import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

interface ApiUsageStore {
    /** Adds each count to the stored one (upsert). */
    fun add(rows: Map<UsageKey, Long>)
    fun since(day: LocalDate): Map<UsageKey, Long>
    fun deleteBefore(day: LocalDate): Int
}

@Component
class JdbcApiUsageStore(private val jdbc: JdbcTemplate) : ApiUsageStore {
    override fun add(rows: Map<UsageKey, Long>) {
        rows.forEach { (k, n) ->
            jdbc.update(
                "INSERT INTO api_usage_daily (day, source, metric, count) VALUES (?, ?, ?, ?) " +
                    "ON CONFLICT (day, source, metric) DO UPDATE SET count = api_usage_daily.count + EXCLUDED.count",
                java.sql.Date.valueOf(k.day), k.source.name, k.metric.name, n,
            )
        }
    }

    override fun since(day: LocalDate): Map<UsageKey, Long> {
        val out = HashMap<UsageKey, Long>()
        jdbc.query("SELECT day, source, metric, count FROM api_usage_daily WHERE day >= ?", { rs ->
            val source = runCatching { UsageSource.valueOf(rs.getString("source")) }.getOrNull()
            val metric = runCatching { UsageMetric.valueOf(rs.getString("metric")) }.getOrNull()
            if (source != null && metric != null) out[UsageKey(rs.getDate("day").toLocalDate(), source, metric)] = rs.getLong("count")
        }, java.sql.Date.valueOf(day))
        return out
    }

    override fun deleteBefore(day: LocalDate): Int = jdbc.update("DELETE FROM api_usage_daily WHERE day < ?", java.sql.Date.valueOf(day))
}

/** One day's numbers, 0 where nothing was counted. */
data class UsageDay(val day: LocalDate, val counts: Map<Pair<UsageSource, UsageMetric>, Long>) {
    operator fun get(source: UsageSource, metric: UsageMetric): Long = counts[source to metric] ?: 0L
}

/** Fork (2026-12-07): flushes the [ApiUsageMeter] to `api_usage_daily` every minute and on shutdown, keeps 90 days, builds the report. */
@Component
class ApiUsageService(
    private val store: ApiUsageStore,
    private val meter: ApiUsageMeter = ApiUsageMeter.shared,
    private val clock: Clock = Clock.systemUTC(),
    @Value("\${ratelog.mdblist.daily-limit:1000}") val mdblistDailyLimit: Int = 1000,
) {
    private val logger = LoggerFactory.getLogger(ApiUsageService::class.java)

    @Synchronized
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    fun flush() {
        val rows = meter.drain()
        if (rows.isEmpty()) return
        try {
            store.add(rows)
        } catch (e: Exception) {
            meter.restore(rows)
            logger.warn("API usage flush failed (will retry): {}", e.javaClass.simpleName)
        }
    }

    @PreDestroy
    fun flushOnShutdown() = flush()

    @Scheduled(cron = "0 15 0 * * *", zone = "UTC")
    fun cleanup() {
        try {
            val removed = store.deleteBefore(today().minusDays(KEEP_DAYS))
            if (removed > 0) logger.info("API usage: removed {} rows older than {} days", removed, KEEP_DAYS)
        } catch (e: Exception) {
            logger.warn("API usage cleanup failed: {}", e.javaClass.simpleName)
        }
    }

    fun today(): LocalDate = LocalDate.now(clock.withZone(ZoneOffset.UTC))

    /** The last [days] days (today first), stored counts plus the ones not yet flushed. */
    @Synchronized
    fun report(days: Int = 14): List<UsageDay> {
        val first = today().minusDays(days - 1L)
        val total = HashMap<UsageKey, Long>()
        runCatching { store.since(first) }.onFailure { logger.warn("API usage read failed: {}", it.javaClass.simpleName) }
            .getOrNull()?.forEach { (k, n) -> total.merge(k, n, Long::plus) }
        meter.pending().forEach { (k, n) -> total.merge(k, n, Long::plus) }
        return (0 until days).map { i ->
            val d = today().minusDays(i.toLong())
            UsageDay(d, total.filterKeys { it.day == d }.entries.associate { (it.key.source to it.key.metric) to it.value })
        }
    }

    companion object {
        const val KEEP_DAYS = 90L
    }
}
