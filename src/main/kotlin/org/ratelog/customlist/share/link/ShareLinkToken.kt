package org.ratelog.customlist.share.link

import org.ratelog.customlist.share.SharePaths
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The secret part of a list's share link `/s/{token}` (fork, private share links 2026-12-07): 128 random bits from
 * [SecureRandom], base64url without padding (22 characters, URL-safe). Visitors are looked up by its SHA-256
 * ([hash]) so the database never compares the token itself; the token is only ever written to the database and into
 * the owner's Share button / API answer, never logged.
 */
object ShareLinkToken {
    const val BYTES = 16
    const val LENGTH = 22
    private val SHAPE = Regex("^[A-Za-z0-9_-]{$LENGTH}$")
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    fun generate(): String = ByteArray(BYTES).also(random::nextBytes).let(encoder::encodeToString)

    /** A token we could have made: anything else is refused before any lookup. */
    fun isWellFormed(raw: String?): Boolean = raw != null && SHAPE.matches(raw)

    /** SHA-256, lower-case hex: the indexed column visitors are found by. */
    fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.US_ASCII)).joinToString("") { "%02x".format(it) }

    /** Constant-time equality (the found row's token against the one asked for). */
    fun sameToken(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.US_ASCII), b.toByteArray(Charsets.US_ASCII))
}

/** Where tokens come from: random in the app, fixed in tests. */
fun interface ShareLinkTokens {
    fun next(): String

    companion object {
        val RANDOM = ShareLinkTokens { ShareLinkToken.generate() }
    }
}

/** The absolute link (`https://host/s/{token}`) from the current request's public host (Railway's forwarded headers). */
object ShareLinkUrl {
    fun of(token: String): String = ServletUriComponentsBuilder.fromCurrentContextPath().path(SharePaths.link(token)).build().toUriString()
}
