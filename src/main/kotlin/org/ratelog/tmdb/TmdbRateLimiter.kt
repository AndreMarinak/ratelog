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
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.HandlerMapping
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
 *
 * Fork (2026-12-07, speed pass): a page's lazily loaded rows ([LazyTmdbRow] endpoints: related titles, For you, list
 * suggestions, Discover rows) take slots from a pool of their own ([perAccountLazyInFlight]), so rows still running when
 * TMDB is slow can no longer leave the page itself or a search waiting for a slot and then "TMDB is busy". With two pools
 * one account can have more requests running, so each account also gets at most [perAccountPerSecond] of the app's
 * [maxRequestsPerSecond] permits a second: one account can never use the whole budget, and other accounts always find
 * permits left.
 *
 * Fork (2026-12-27, live search): suggestions while typing run inside [quickly], which waits at most [QUICK_WAIT] for a
 * permit or a slot: when TMDB's budget is in use the dropdown answers "busy" at once instead of holding the typist 5 s.
 */
class TmdbRateLimiter(
    private val maxRequestsPerSecond: Int,
    private val maxWait: Duration = DEFAULT_WAIT,
    private val perAccountInFlight: Int = 0,
    private val perAccountLazyInFlight: Int = perAccountInFlight,
    /** 0 = no per-account share (only the app's budget). */
    private val perAccountPerSecond: Int = 0,
) {
    private val semaphore = Semaphore(maxRequestsPerSecond)
    private val windowMillis = 1000L
    private val accountSlots = ConcurrentHashMap<Long, Semaphore>()
    private val lazySlots = ConcurrentHashMap<Long, Semaphore>()
    private val accountShares = ConcurrentHashMap<Long, Semaphore>()

    init {
        Thread.ofVirtual().start {
            while (!Thread.interrupted()) {
                Thread.sleep(windowMillis)
                semaphore.release(maxRequestsPerSecond - semaphore.availablePermits())
                accountShares.values.forEach { share ->
                    share.drainPermits()
                    share.release(perAccountPerSecond)
                }
            }
        }
    }

    /** Waits for a permit (and the request's account slot); throws [TmdbBusyException] when the wait runs out. */
    fun acquire() {
        val wait = when {
            patientThread.get() == true -> PATIENT_WAIT
            quickThread.get() == true -> minOf(QUICK_WAIT, maxWait)
            else -> maxWait
        }
        val deadline = System.nanoTime() + wait.toNanos()
        val accountId = enterAccountSlot(wait)
        if (accountId != null && perAccountPerSecond > 0) {
            val share = accountShares.computeIfAbsent(accountId) { Semaphore(perAccountPerSecond) }
            if (!share.tryAcquire(remainingMillis(deadline), TimeUnit.MILLISECONDS)) throw busy()
        }
        if (!semaphore.tryAcquire(remainingMillis(deadline), TimeUnit.MILLISECONDS)) throw busy()
        val delay = max(0L, windowMillis / maxRequestsPerSecond - 1)
        Thread.sleep(delay)
    }

    private fun remainingMillis(deadline: Long): Long = max(0L, (deadline - System.nanoTime()) / 1_000_000)

    private fun busy(): TmdbBusyException {
        ApiUsageMeter.shared.record(UsageSource.tmdb, UsageMetric.busy)
        return TmdbBusyException()
    }

    /** Page slots in use for [accountId] (tests). */
    internal fun slotsInUse(accountId: Long): Int = accountSlots[accountId]?.let { perAccountInFlight - it.availablePermits() } ?: 0

    /** Lazy-row slots in use for [accountId] (tests). */
    internal fun lazySlotsInUse(accountId: Long): Int = lazySlots[accountId]?.let { perAccountLazyInFlight - it.availablePermits() } ?: 0

    /**
     * Takes the request's account slot on its first TMDB call (from the lazy-row pool for a [LazyTmdbRow] endpoint) and
     * returns the account, or null when no slot applies (no limit, no request, signed out).
     */
    private fun enterAccountSlot(wait: Duration): Long? {
        if (perAccountInFlight <= 0) return null
        val attributes = RequestContextHolder.getRequestAttributes() ?: return null
        val accountId = (SecurityContextHolder.getContext().authentication?.principal as? AppUserDetails)?.id?.value ?: return null
        if (attributes.getAttribute(SLOT_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) != null) return accountId
        val lazy = isLazyRow(attributes)
        val pool = if (lazy) lazySlots else accountSlots
        val slots = pool.computeIfAbsent(accountId) { Semaphore(if (lazy) perAccountLazyInFlight else perAccountInFlight) }
        if (!slots.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) throw busy()
        attributes.setAttribute(SLOT_ATTRIBUTE, true, RequestAttributes.SCOPE_REQUEST)
        attributes.registerDestructionCallback(SLOT_ATTRIBUTE, { slots.release() }, RequestAttributes.SCOPE_REQUEST)
        return accountId
    }

    /** The request is handled by a [LazyTmdbRow] controller method (Spring MVC records the matched handler). */
    private fun isLazyRow(attributes: RequestAttributes): Boolean {
        val handler = attributes.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) as? HandlerMethod
            ?: return false
        return handler.hasMethodAnnotation(LazyTmdbRow::class.java) || handler.beanType.isAnnotationPresent(LazyTmdbRow::class.java)
    }

    companion object {
        val DEFAULT_WAIT: Duration = Duration.ofSeconds(5)
        val PATIENT_WAIT: Duration = Duration.ofMinutes(2)
        private const val SLOT_ATTRIBUTE = "org.ratelog.tmdb.accountSlot"
        private val patientThread = ThreadLocal<Boolean>()
        private val quickThread = ThreadLocal<Boolean>()

        /** The longest a [quickly] block waits for a permit or a slot. */
        val QUICK_WAIT: Duration = Duration.ofMillis(250)

        /**
         * Runs [block] with the short [QUICK_WAIT] for TMDB permits and slots (live search suggestions: a busy budget
         * answers at once, the next keystroke tries again). Only the calling thread.
         */
        fun <T> quickly(block: () -> T): T {
            val previous = quickThread.get()
            quickThread.set(true)
            try {
                return block()
            } finally {
                if (previous == null) quickThread.remove() else quickThread.set(previous)
            }
        }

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
        @Value("\${ratelog.tmdb.per-account-in-flight:4}") perAccountInFlight: Int,
        @Value("\${ratelog.tmdb.per-account-lazy-in-flight:4}") perAccountLazyInFlight: Int,
        @Value("\${ratelog.tmdb.per-account-requests-per-second:20}") perAccountPerSecond: Int,
    ): TmdbRateLimiter = TmdbRateLimiter(
        requestsPerSecond, Duration.ofSeconds(maxWaitSeconds), perAccountInFlight, perAccountLazyInFlight,
        perAccountPerSecond.coerceAtMost(requestsPerSecond),
    )
}

/**
 * Fork (2026-12-07): a controller method that serves a row a page fetches after it has loaded (related titles, For you,
 * list suggestions, Discover rows). Its TMDB calls take a slot from the account's lazy-row pool
 * ([TmdbRateLimiter]), never one a page or a search needs.
 */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class LazyTmdbRow
