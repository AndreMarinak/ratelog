package org.ratelog.security

import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * In-memory failed-login counter (single instance app; it resets on restart).
 *
 * Fork (2026-12-06): the hard lock is per username **and** client address, so failures sent from elsewhere never lock
 * the right password out from the owner's own address. Failures are counted in a fixed [window]:
 * - **username + address:** [maxFailuresPerUsername] failures lock that pair for [lockDuration] (refused before the
 *   password is checked, even a correct one);
 * - **address:** [maxFailuresPerIp] failures, whatever the usernames, lock that address the same way;
 * - **username, from every address:** a delay ([delayFor]) that grows with the failures sent from *other* addresses
 *   (none below [slowAfter], then 250 ms doubling up to [maxDelay]), and a ceiling: [maxFailuresPerUsernameEverywhere]
 *   failures lock the username for [lockDuration] **except for a browser holding a valid known-device cookie** of that
 *   account (set at each successful password sign-in, [KnownDevices]), so the owner's own devices still get in.
 * Sign-ins for one username run one at a time ([oneAtATime]), with the delay inside, so parallel requests can't dodge it.
 * IPv6 addresses count per /64 network ([ClientIpResolver.groupKey]). A lock always expires; attempts made while locked are not counted, so they don't extend it. Unknown usernames are
 * counted exactly like real ones, so the answers never reveal which accounts exist. Lock events are logged with a
 * masked username and a shortened address (never a password).
 */
class LoginThrottle(
    private val clock: Clock = Clock.systemUTC(),
    private val maxFailuresPerUsername: Int = MAX_FAILURES_PER_USERNAME,
    private val maxFailuresPerIp: Int = MAX_FAILURES_PER_IP,
    private val window: Duration = WINDOW,
    private val lockDuration: Duration = LOCK_DURATION,
    private val maxTrackedKeys: Int = MAX_TRACKED_KEYS,
    private val slowAfter: Int = SLOW_AFTER,
    private val maxDelay: Duration = MAX_DELAY,
    private val maxFailuresPerUsernameEverywhere: Int = MAX_FAILURES_PER_USERNAME_EVERYWHERE,
) {
    private val logger = LoggerFactory.getLogger(LoginThrottle::class.java)

    private class Counter(var windowStartMs: Long, var failures: Int = 0, var lockedUntilMs: Long = 0)

    private val counters = ConcurrentHashMap<String, Counter>()

    /** One sign-in at a time per username (striped by hash, so memory stays fixed whatever names are tried). */
    private val gates = Array(GATE_STRIPES) { Semaphore(1, true) }

    /**
     * True when a sign-in for [username] from [ip] is refused before the password check. [knownDevice] is asked only when
     * the username's ceiling is reached: a browser with a valid known-device cookie for it still gets through.
     */
    fun isLocked(username: String?, ip: String?, knownDevice: () -> Boolean = { false }): Boolean {
        val now = clock.millis()
        if (lockingKeys(username, ip).any { (key, _) -> isLockedKey(key, now) }) return true
        val user = usernameKey(username) ?: return false
        return isLockedKey(user, now) && !knownDevice()
    }

    /**
     * For a password check by the signed-in owner (the API token form, fork 2026-12-07): only the per-(account,
     * address) and per-address locks. The username-wide ceiling is left out, as for a known device, so outsiders'
     * failures elsewhere can't stop the owner; the delay, the one-at-a-time gate and failure counting still apply.
     */
    fun isLockedForOwner(username: String?, ip: String?): Boolean = isLocked(username, ip) { true }

    /**
     * Runs [block] while holding [username]'s gate, waiting at most [wait] for an earlier sign-in of the same username to
     * finish; null (and [block] not run) when the wait runs out.
     */
    fun <T> oneAtATime(username: String?, wait: Duration, block: () -> T): T? {
        val user = usernameKey(username) ?: return block()
        val gate = gates[Math.floorMod(user.hashCode(), GATE_STRIPES)]
        if (!gate.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) return null
        try {
            return block()
        } finally {
            gate.release()
        }
    }

    private fun isLockedKey(key: String, now: Long) = (counters[key]?.lockedUntilMs ?: 0) > now

    /** How long to hold a sign-in for [username] from [ip]: grows with that username's failures from other addresses. */
    fun delayFor(username: String?, ip: String?): Duration {
        val user = usernameKey(username) ?: return Duration.ZERO
        val fromOthers = failures(user) - failures(pairKey(user, ip))
        if (fromOthers < slowAfter) return Duration.ZERO
        val steps = min(fromOthers - slowAfter, 20)
        return Duration.ofMillis(min(BASE_DELAY_MS shl steps, maxDelay.toMillis()))
    }

    /**
     * Counts a failed sign-in for [username] from [ip]. [countAddress] false leaves the address's own counter alone (fork
     * 2026-12-28: a sign-in by email counts once against the address, under the account, and again under the typed
     * email for what that visitor is shown, see LoginThrottleFilter).
     */
    fun recordFailure(username: String?, ip: String?, countAddress: Boolean = true) {
        val now = clock.millis()
        lockingKeys(username, ip).filter { countAddress || !it.first.startsWith("ip:") }.forEach { (key, limit) ->
            if (count(key, limit, now)) logLock(key, limit)
        }
        usernameKey(username)?.let { user ->
            if (count(user, maxFailuresPerUsernameEverywhere, now)) {
                logger.warn("Sign-in locked for {} minutes for account {} on browsers it hasn't signed in from, after {} failed attempts from any address",
                    lockDuration.toMinutes(), maskUser(user), maxFailuresPerUsernameEverywhere)
            }
            val total = failures(user)
            if (total == slowAfter || (total > slowAfter && total % LOG_EVERY == 0)) {
                logger.warn("Sign-ins for account {} are slowed down: {} failed attempts in {} minutes", maskUser(user), total, window.toMinutes())
            }
        }
        if (counters.size > maxTrackedKeys) evict(now)
    }

    /** A correct password clears the username's failures (the address's own count is kept); running locks stay. */
    fun recordSuccess(username: String?) {
        val user = usernameKey(username) ?: return
        val now = clock.millis()
        counters.computeIfPresent(user) { _, c -> c.takeIf { it.lockedUntilMs > now } }
        val pairPrefix = PAIR_PREFIX + user.removePrefix(USER_PREFIX) + "|"
        counters.keys.filter { it.startsWith(pairPrefix) }.forEach { key ->
            counters.computeIfPresent(key) { _, c -> c.takeIf { it.lockedUntilMs > now } }
        }
    }

    internal fun trackedKeys(): Int = counters.size

    /** Adds one failure; true when this failure started a lock. */
    private fun count(key: String, limit: Int, now: Long): Boolean {
        var locked = false
        counters.compute(key) { _, existing ->
            val counter = existing?.takeIf { now - it.windowStartMs < window.toMillis() || it.lockedUntilMs > now }
                ?: Counter(windowStartMs = now)
            if (counter.lockedUntilMs <= now) {
                counter.failures++
                if (counter.failures >= limit) {
                    counter.lockedUntilMs = now + lockDuration.toMillis()
                    counter.failures = 0
                    counter.windowStartMs = now
                    locked = true
                }
            }
            counter
        }
        return locked
    }

    private fun failures(key: String): Int {
        val counter = counters[key] ?: return 0
        return if (clock.millis() - counter.windowStartMs < window.toMillis()) counter.failures else 0
    }

    private fun lockingKeys(username: String?, ip: String?): List<Pair<String, Int>> {
        val address = ipOf(ip)
        return listOfNotNull(
            usernameKey(username)?.let { pairKey(it, ip) to maxFailuresPerUsername },
            address?.let { "ip:$it" to maxFailuresPerIp },
        )
    }

    /** No address at all: the username alone (as before 2026-12-06). */
    private fun pairKey(userKey: String, ip: String?): String = PAIR_PREFIX + userKey.removePrefix(USER_PREFIX) + "|" + (ipOf(ip) ?: "")

    private fun ipOf(ip: String?): String? = ip?.trim()?.takeIf { it.isNotEmpty() }?.let(ClientIpResolver::groupKey)?.take(MAX_KEY_LENGTH)

    /** Fork (2026-12-07): every spelling that could reach one account shares its key ([LoginUsername.key]). */
    private fun usernameKey(username: String?): String? =
        LoginUsername.key(username)?.take(MAX_KEY_LENGTH)?.let { USER_PREFIX + it }

    private fun logLock(key: String, limit: Int) {
        val minutes = lockDuration.toMinutes()
        if (key.startsWith("ip:")) {
            logger.warn("Sign-in locked for {} minutes: address {} after {} failed attempts", minutes, maskIp(key.removePrefix("ip:")), limit)
        } else {
            val (user, ip) = key.removePrefix(PAIR_PREFIX).split("|", limit = 2)
            logger.warn("Sign-in locked for {} minutes: account {} from address {} after {} failed attempts", minutes, maskUser(user), maskIp(ip), limit)
        }
    }

    /** Drop expired entries; if a flood of distinct keys still exceeds the cap, drop the oldest unlocked ones. */
    private fun evict(now: Long) {
        counters.entries.removeIf { (_, c) -> c.lockedUntilMs <= now && now - c.windowStartMs >= window.toMillis() }
        if (counters.size <= maxTrackedKeys) return
        counters.entries
            .filter { it.value.lockedUntilMs <= now }
            .sortedBy { it.value.windowStartMs }
            .take(counters.size - maxTrackedKeys)
            .forEach { counters.remove(it.key) }
    }

    companion object {
        /** Failures for one username from one address before that pair is locked. */
        const val MAX_FAILURES_PER_USERNAME = 10
        const val MAX_FAILURES_PER_IP = 30
        /** Failures for one username from every address before it is locked for browsers without a known-device cookie. */
        const val MAX_FAILURES_PER_USERNAME_EVERYWHERE = 50
        private const val GATE_STRIPES = 1024
        val WINDOW: Duration = Duration.ofMinutes(15)
        val LOCK_DURATION: Duration = Duration.ofMinutes(15)
        const val MAX_TRACKED_KEYS = 10_000
        /** Failures for a username from other addresses before its sign-ins are slowed down. */
        const val SLOW_AFTER = 5
        val MAX_DELAY: Duration = Duration.ofSeconds(3)
        private const val BASE_DELAY_MS = 250L
        private const val LOG_EVERY = 50
        private const val MAX_KEY_LENGTH = 100
        private const val USER_PREFIX = "user:"
        private const val PAIR_PREFIX = "pair:"

        /** `admin` -> `ad…(5)`: enough to recognise an account, never a whole value typed into the name field. */
        internal fun maskUser(key: String): String {
            val name = key.removePrefix(USER_PREFIX)
            return name.take(2) + "…(" + name.length + ")"
        }

        /** IPv4 without its last part (`203.0.113.x`), IPv6 with its first three groups (`2001:db8:1::`). */
        internal fun maskIp(ip: String): String = when {
            ip.isEmpty() -> "unknown"
            ':' in ip -> ip.substringBefore("/").split(':').take(3).joinToString(":") + "::"
            '.' in ip -> ip.substringBeforeLast('.') + ".x"
            else -> "?"
        }
    }
}
