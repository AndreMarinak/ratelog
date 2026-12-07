package org.ratelog.assets

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpServletResponseWrapper
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * Fork (2026-12-07, speed pass): a static file asked for by its content-hashed URL (`/styles-<md5>.css`, see
 * [AssetUrlDialect]) is cached by the browser for a year (`immutable`): a new build changes the hash, so the URL of a
 * changed file changes too. Everything else keeps its own headers: plain static URLs are revalidated (`no-cache`,
 * `spring.web.resources.cache`), pages and personal responses stay `no-store` (Spring Security's default).
 * A hashed URL that fails (an old hash after a deploy: 404) is `no-store`, so the failure is never cached.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class AssetCacheFilter : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.method !in setOf("GET", "HEAD") || !isVersioned(request.requestURI)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, LONG_CACHE)
        chain.doFilter(request, LongCacheResponse(response))
    }

    /** Keeps [LONG_CACHE]: later Cache-Control / Pragma / Expires writes (the resource handler's no-cache) are dropped. */
    private class LongCacheResponse(response: HttpServletResponse) : HttpServletResponseWrapper(response) {
        private var failed = false

        override fun setHeader(name: String, value: String?) {
            if (!overrides(name)) super.setHeader(name, value)
        }

        override fun addHeader(name: String, value: String?) {
            if (!overrides(name)) super.addHeader(name, value)
        }

        override fun setDateHeader(name: String, date: Long) {
            if (!overrides(name)) super.setDateHeader(name, date)
        }

        override fun addDateHeader(name: String, date: Long) {
            if (!overrides(name)) super.addDateHeader(name, date)
        }

        override fun setStatus(sc: Int) {
            if (sc >= 400) noStore()
            super.setStatus(sc)
        }

        override fun sendError(sc: Int) {
            noStore()
            super.sendError(sc)
        }

        override fun sendError(sc: Int, msg: String?) {
            noStore()
            super.sendError(sc, msg)
        }

        private fun noStore() {
            failed = true
            super.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
        }

        private fun overrides(name: String): Boolean = !failed && name.lowercase() in CACHE_HEADERS
    }

    companion object {
        const val LONG_CACHE = "public, max-age=31536000, immutable"
        private val CACHE_HEADERS = setOf("cache-control", "pragma", "expires")

        /** `name-<32 hex>.ext` under the static types: the file names Spring's content version strategy produces. */
        private val VERSIONED = Regex("^/(?:[A-Za-z0-9_.-]+/)*[A-Za-z0-9_.-]+-[0-9a-f]{32}\\.(?:css|js|woff2|png|svg|ico|webmanifest)$")

        fun isVersioned(path: String): Boolean = VERSIONED.matches(path)
    }
}
