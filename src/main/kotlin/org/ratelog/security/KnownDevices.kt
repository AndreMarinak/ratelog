package org.ratelog.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.ratelog.user.AppUserDetails
import org.ratelog.user.User
import org.ratelog.user.UserRepository
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseCookie
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.AuthenticationSuccessHandler
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Fork (2026-12-06): a "known device" cookie, set at each successful password sign-in, that lets the browser past the
 * username-wide sign-in ceiling ([LoginThrottle]) while others are locked out of that account.
 *
 * One cookie per account (`ratelog_device_<id>`), `HttpOnly`, `Secure` (like the session cookie), `SameSite=Lax`, kept for
 * a year. Its value is `<id>.<expires>.<signature>`, the signature an HMAC-SHA256 over the id, the expiry and the
 * account's current password hash, keyed by the app's remember-me key: it can't be forged, it names nothing secret,
 * and a password change invalidates every one of them.
 */
class KnownDevices(
    private val users: UserRepository,
    key: String,
    private val secure: Boolean,
    private val clock: Clock = Clock.systemUTC(),
) {
    private val signingKey = SecretKeySpec(("known-device:$key").toByteArray(), HMAC)

    fun issue(response: HttpServletResponse, userId: User.Id) {
        val user = users.findById(userId) ?: return
        val expires = clock.instant().plus(LIFETIME).epochSecond
        val value = "${userId.value}.$expires.${sign(userId.value, expires, user.passwordHash)}"
        val cookie = ResponseCookie.from(COOKIE_PREFIX + userId.value, value)
            .httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(LIFETIME).build()
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString())
    }

    /** True when the request carries a valid, unexpired known-device cookie of the account named [username]. */
    fun isKnown(request: HttpServletRequest, username: String?): Boolean {
        // Fork (2026-12-07): the login form's reading of the name (LoginUsername); hidden characters never match.
        if (LoginUsername.hasHidden(username)) return false
        val name = LoginUsername.trimmed(username)?.takeIf { it.isNotEmpty() } ?: return false
        val now = clock.instant().epochSecond
        return request.cookies.orEmpty().filter { it.name.startsWith(COOKIE_PREFIX) }.take(MAX_COOKIES).any { cookie ->
            val parts = cookie.value.split('.')
            val id = parts.getOrNull(0)?.toLongOrNull()
            val expires = parts.getOrNull(1)?.toLongOrNull()
            if (parts.size != 3 || id == null || expires == null || expires <= now || cookie.name != COOKIE_PREFIX + id) return@any false
            val user = users.findById(User.Id(id)) ?: return@any false
            user.username.value.equals(name, ignoreCase = true) &&
                MessageDigest.isEqual(sign(id, expires, user.passwordHash).toByteArray(), parts[2].toByteArray())
        }
    }

    private fun sign(id: Long, expires: Long, passwordHash: String): String {
        val mac = Mac.getInstance(HMAC).apply { init(signingKey) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal("$id:$expires:$passwordHash".toByteArray()))
    }

    companion object {
        const val COOKIE_PREFIX = "ratelog_device_"
        val LIFETIME: Duration = Duration.ofDays(365)
        private const val MAX_COOKIES = 10
        private const val HMAC = "HmacSHA256"
    }
}

/** Sets the known-device cookie after a successful password sign-in, then hands over to [delegate]. */
class KnownDeviceSuccessHandler(
    private val knownDevices: KnownDevices,
    private val delegate: AuthenticationSuccessHandler,
) : AuthenticationSuccessHandler {
    override fun onAuthenticationSuccess(request: HttpServletRequest, response: HttpServletResponse, authentication: Authentication) {
        (authentication.principal as? AppUserDetails)?.let { knownDevices.issue(response, it.id) }
        delegate.onAuthenticationSuccess(request, response, authentication)
    }
}
