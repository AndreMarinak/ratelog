package org.ratelog.security

import org.ratelog.user.login.LoginNext
import org.springframework.security.web.DefaultRedirectStrategy
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.Authentication
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.authentication.AuthenticationFailureHandler
import org.springframework.security.web.authentication.AuthenticationSuccessHandler
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler
import org.springframework.web.filter.OncePerRequestFilter
import java.time.Duration

/**
 * In front of the form login (`POST /login/process`): a locked username-and-address pair, or a locked address, gets the
 * "too many attempts" page without the password being checked; a username with failures from other addresses is slowed. Not a Spring bean on purpose (it belongs to the browser security chain only).
 */
class LoginThrottleFilter(
    private val throttle: LoginThrottle,
    private val clientIp: ClientIpResolver,
    private val loginProcessingUrl: String,
    private val lockedUrl: String,
    private val pause: (Duration) -> Unit = { Thread.sleep(it.toMillis()) },
    private val knownDevice: (HttpServletRequest, String?) -> Boolean = { _, _ -> false },
    private val busyUrl: String = "/login?error=busy",
    private val failureUrl: String = "/login?error=true",
    /** Fork (2026-12-28): the typed name or email to the account's username, null if none ([LoginName]). */
    private val resolve: (String) -> String? = { null },
) : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.method != "POST" || SessionRevalidationFilter.pathOf(request) != loginProcessingUrl

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val raw = request.getParameter(USERNAME_PARAMETER)
        val ip = clientIp.resolve(request)
        // Fork (2026-12-28): an email or other capitals become the account's username first (LoginName), so the lock,
        // the known-device check and authentication all see one name per account. Names with hidden characters aren't
        // resolved: they are refused below.
        val resolved = if (LoginUsername.hasHidden(raw)) null else LoginUsername.trimmed(raw)?.takeIf { it.isNotEmpty() }?.let(resolve)
        val name = resolved ?: raw
        val locked = { throttle.isLocked(name, ip) { knownDevice(request, name) } }
        if (locked()) {
            response.sendRedirect(request.contextPath + lockedUrl)
            return
        }
        // Fork (2026-12-07): no username has a control or invisible character, so such a name is refused before the
        // password check and counted against the name it spells (LoginUsername.key), like any wrong password.
        if (LoginUsername.hasHidden(raw)) {
            throttle.recordFailure(raw, ip)
            val next = LoginNext.safe(request.getParameter(LoginNext.PARAMETER))
            val target = when {
                throttle.isLocked(raw, ip) -> lockedUrl
                next != null -> failureUrl + "&" + LoginNext.PARAMETER + "=" + URLEncoder.encode(next, StandardCharsets.UTF_8)
                else -> failureUrl
            }
            response.sendRedirect(request.contextPath + target)
            return
        }
        // Authentication, the success / failure handlers and the lock all read the same trimmed name.
        val username = resolved ?: LoginUsername.trimmed(raw)
        val normalized = if (username == null || username == raw) request else LoginUsername.withUsername(request, USERNAME_PARAMETER, username)
        // Fork (2026-12-06): one sign-in per username at a time, the delay (failures from other addresses) inside it, so
        // parallel requests wait their turn instead of each paying the delay at once.
        val ran = throttle.oneAtATime(username, GATE_WAIT) {
            if (locked()) {
                response.sendRedirect(request.contextPath + lockedUrl)
            } else {
                throttle.delayFor(username, ip).takeIf { !it.isZero }?.let(pause)
                chain.doFilter(normalized, response)
            }
        }
        if (ran == null) response.sendRedirect(request.contextPath + busyUrl)
    }

    companion object {
        const val USERNAME_PARAMETER = "username"
        /** How long a sign-in waits for an earlier one of the same username (longer than the largest delay). */
        val GATE_WAIT: Duration = Duration.ofSeconds(6)
    }
}

/** Counts a failed sign-in, then shows the usual error (or the lock notice if this failure triggered a lock). */
class ThrottlingFailureHandler(
    private val throttle: LoginThrottle,
    private val clientIp: ClientIpResolver,
    private val failureUrl: String,
    private val lockedUrl: String,
) : AuthenticationFailureHandler {
    private val failure = SimpleUrlAuthenticationFailureHandler(failureUrl)
    private val locked = SimpleUrlAuthenticationFailureHandler(lockedUrl)

    override fun onAuthenticationFailure(request: HttpServletRequest, response: HttpServletResponse, exception: AuthenticationException) {
        val username = request.getParameter(LoginThrottleFilter.USERNAME_PARAMETER)
        val ip = clientIp.resolve(request)
        throttle.recordFailure(username, ip)
        if (throttle.isLocked(username, ip)) {
            locked.onAuthenticationFailure(request, response, exception)
            return
        }
        // Fork (share links, 2026-12-06): a wrong password keeps the page to return to.
        val next = LoginNext.safe(request.getParameter(LoginNext.PARAMETER))
        if (next == null) failure.onAuthenticationFailure(request, response, exception)
        else redirects.sendRedirect(request, response, failureUrl + "&" + LoginNext.PARAMETER + "=" + URLEncoder.encode(next, StandardCharsets.UTF_8))
    }

    private val redirects = DefaultRedirectStrategy()
}

/** Clears the username's failure count after a correct password, then goes to [targetUrl] as before. */
class ThrottlingSuccessHandler(
    private val throttle: LoginThrottle,
    targetUrl: String,
) : AuthenticationSuccessHandler {
    private val delegate = SimpleUrlAuthenticationSuccessHandler(targetUrl).apply { setAlwaysUseDefaultTargetUrl(true) }

    override fun onAuthenticationSuccess(request: HttpServletRequest, response: HttpServletResponse, authentication: Authentication) {
        throttle.recordSuccess(request.getParameter(LoginThrottleFilter.USERNAME_PARAMETER))
        // Fork (share links, 2026-12-06): back to the shared list the visitor came from (a same-app path only).
        val next = LoginNext.safe(request.getParameter(LoginNext.PARAMETER))
        if (next != null) {
            request.getSession(false)?.removeAttribute(org.springframework.security.web.WebAttributes.AUTHENTICATION_EXCEPTION)
            redirects.sendRedirect(request, response, next)
            return
        }
        delegate.onAuthenticationSuccess(request, response, authentication)
    }

    private val redirects = DefaultRedirectStrategy()
}
