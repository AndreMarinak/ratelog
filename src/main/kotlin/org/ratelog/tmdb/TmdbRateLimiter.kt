package org.ratelog.tmdb

import org.ratelog.usage.ApiUsageMeter
import org.ratelog.usage.UsageMetric
import org.ratelog.usage.UsageSource
import org.ratelog.user.AppUserDetails
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.client.RestClientException
import org.springframework.web.context.request.RequestAttributes
import org.springframework.web.context.request.RequestContextHolder
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * The app's TMDB request budget: [maxRequestsPerSecond] permits, refilled every second.
 *
 * Fork (2026-12-06): one shared bean ([TmdbLimitsConfig]) for every TMDB client, so the whole app stays under one
 * budget. Waiting for a permit is bounded by [maxWait] (then [TmdbBusyException]: the tmdb-error page, or a `503` on the
 * API) instead of queueing without end. Background work (the Letterboxd import, the daily sync) runs inside [patiently]
 * and waits up to [PATIENT_WAIT]. With [perAccountInFlight] > 0, a signed-in account has at most that many web requests
 * using TMDB at once: a request takes one of its account's slots at its first TMDB call (waiting at most [maxWait]) and
 * gives it back when the request ends. Worker threads and background jobs take no slot.
 */
class TmdbRateLimiter(
    private val maxRequestsPerSecond: Int,
    private val maxWait: Duration = DEFAULT_WAIT,
    private val perAccountInFlight: Int = 0,
) {
    private val semaphore = Semaphore(maxRequestsPerSecond)
    private val windowMillis = 1000L
    private val accountSlots = ConcurrentHashMap<Long, Semaphore>()

    init {
        Thread.ofVirtual().start {
            while (!Thread.interrupted()) {
                Thread.sleep(windowMillis)
                semaphore.release(maxRequestsPerSecond - semaphore.availablePermits())
            }
        }
    }

    /** Waits for a permit (and the request's account slot); throws [TmdbBusyException] when the wait runs out. */
    fun acquire() {
        val wait = if (patientThread.get() == true) PATIENT_WAIT else maxWait
        enterAccountSlot(wait)
        if (!semaphore.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) throw busy()
        val delay = max(0L, windowMillis / maxRequestsPerSecond - 1)
        Thread.sleep(delay)
    }

    private fun busy(): TmdbBusyException {
        ApiUsageMeter.shared.record(UsageSource.tmdb, UsageMetric.busy)
        return TmdbBusyException()
    }

    /** Slots in use for [accountId] (tests). */
    internal fun slotsInUse(accountId: Long): Int = accountSlots[accountId]?.let { perAccountInFlight - it.availablePermits() } ?: 0

    private fun enterAccountSlot(wait: Duration) {
        if (perAccountInFlight <= 0) return
        val attributes = RequestContextHolder.getRequestAttributes() ?: return
        if (attributes.getAttribute(SLOT_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) != null) return
        val accountId = (SecurityContextHolder.getContext().authentication?.principal as? AppUserDetails)?.id?.value ?: return
        val slots = accountSlots.computeIfAbsent(accountId) { Semaphore(perAccountInFlight) }
        if (!slots.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) throw busy()
        attributes.setAttribute(SLOT_ATTRIBUTE, true, RequestAttributes.SCOPE_REQUEST)
        attributes.registerDestructionCallback(SLOT_ATTRIBUTE, { slots.release() }, RequestAttributes.SCOPE_REQUEST)
    }

    companion object {
        val DEFAULT_WAIT: Duration = Duration.ofSeconds(5)
        val PATIENT_WAIT: Duration = Duration.ofMinutes(2)
        private const val SLOT_ATTRIBUTE = "org.ratelog.tmdb.accountSlot"
        private val patientThread = ThreadLocal<Boolean>()

        /** Runs [block] with the long [PATIENT_WAIT] for TMDB permits (background work nobody waits on). */
        fun <T> patiently(block: () -> T): T {
            val previous = patientThread.get()
            patientThread.set(true)
            try {
                return block()
            } finally {
                if (previous == null) patientThread.remove() else patientThread.set(previous)
            }
        }
    }
}

/** No TMDB permit within the wait: the app's TMDB budget is in use. A [RestClientException], like other TMDB failures. */
class TmdbBusyException : RestClientException("TMDB request budget busy")

/** The shared limiter, configured by `ratelog.tmdb.*` in application.yml. */
@Configuration
class TmdbLimitsConfig {
    @Bean
    fun tmdbRateLimiter(
        @Value("\${ratelog.tmdb.requests-per-second:40}") requestsPerSecond: Int,
        @Value("\${ratelog.tmdb.max-wait-seconds:5}") maxWaitSeconds: Long,
        @Value("\${ratelog.tmdb.per-account-in-flight:3}") perAccountInFlight: Int,
    ): TmdbRateLimiter = TmdbRateLimiter(requestsPerSecond, Duration.ofSeconds(maxWaitSeconds), perAccountInFlight)
}
