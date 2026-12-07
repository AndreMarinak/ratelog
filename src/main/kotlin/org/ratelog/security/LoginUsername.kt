package org.ratelog.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper

/**
 * How the sign-in lock, the login form and the known-device check read a typed username (fork, 2026-12-07). Usernames
 * are `[a-zA-Z0-9_-]` (`Username.parse`, on signup, account creation and rename), so a name with a control or invisible
 * character can't belong to anyone. Before, the lock keyed on the name with only whitespace trimmed while the form login
 * trimmed every character up to U+0020, so one account could be tried under many spellings, each with its own counters.
 * Now there is one reading: [key] (hidden characters dropped, trimmed, lowercased) for every counter and gate, and a name
 * with hidden characters is refused before the password check (counted as a failure under [key]).
 */
object LoginUsername {

    /** Invisible letters and marks that render as nothing (Hangul fillers, the combining grapheme joiner, selectors). */
    private val INVISIBLE = setOf(0x034F, 0x115F, 0x1160, 0x17B4, 0x17B5, 0x2800, 0x3164, 0xFFA0) +
        (0x180B..0x180F) + (0xFE00..0xFE0F) + (0xE0100..0xE01EF)

    /** Controls, format characters (zero-width, joiners, direction marks, BOM, tags), line / paragraph separators, fillers. */
    fun isHidden(codePoint: Int): Boolean = Character.isISOControl(codePoint) || codePoint in INVISIBLE ||
        when (Character.getType(codePoint)) {
            Character.FORMAT.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt(),
            Character.SURROGATE.toInt(), Character.PRIVATE_USE.toInt(), Character.UNASSIGNED.toInt() -> true
            else -> false
        }

    fun hasHidden(raw: String?): Boolean = raw != null && raw.codePoints().anyMatch(::isHidden)

    /** Trimmed at both ends of every whitespace and control character (Java's `trim` and Unicode spaces). */
    fun trimmed(raw: String?): String? = raw?.trim { it <= ' ' || it.isWhitespace() }

    /** The lock's key: hidden characters dropped, trimmed, lowercased; null when nothing is left. */
    fun key(raw: String?): String? {
        if (raw == null) return null
        val visible = StringBuilder(raw.length)
        raw.codePoints().forEach { if (!isHidden(it)) visible.appendCodePoint(it) }
        return trimmed(visible.toString())?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    /** [request] with its `username` parameter replaced by [username] (what authentication then looks up). */
    fun withUsername(request: HttpServletRequest, parameter: String, username: String): HttpServletRequest =
        object : HttpServletRequestWrapper(request) {
            override fun getParameter(name: String): String? = if (name == parameter) username else super.getParameter(name)
            override fun getParameterValues(name: String): Array<String>? =
                if (name == parameter) arrayOf(username) else super.getParameterValues(name)
            override fun getParameterMap(): Map<String, Array<String>> =
                super.getParameterMap().toMutableMap().apply { put(parameter, arrayOf(username)) }
        }
}
