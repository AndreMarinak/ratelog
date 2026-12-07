package org.ratelog.user.login

import org.ratelog.watchlist.seen.BackPath
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Where to go after signing in (fork, share links 2026-12-06): a logged-out visitor of a shared list who taps a title
 * goes to `/login?next=/list/12`, and lands back on the list once signed in. Only a same-app path is ever used
 * ([BackPath.local]), never the login or logout pages, so it can't redirect off-site or loop.
 */
object LoginNext {
    const val PARAMETER = "next"
    private const val MAX_LENGTH = 512

    fun safe(raw: String?): String? {
        if (raw == null || raw.length > MAX_LENGTH) return null
        val path = BackPath.local(raw, keepFragment = false) ?: return null
        val bare = path.substringBefore('?')
        if (bare == "/login" || bare.startsWith("/login/") || bare == "/logout") return null
        return path
    }

    /** `/login?next=...` for a page; plain `/login` when the page isn't a safe target. */
    fun loginHref(next: String?): String =
        safe(next)?.let { "/login?$PARAMETER=" + URLEncoder.encode(it, StandardCharsets.UTF_8) } ?: "/login"
}
