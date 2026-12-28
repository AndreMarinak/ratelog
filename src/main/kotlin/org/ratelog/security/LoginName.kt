package org.ratelog.security

import org.ratelog.Email
import org.ratelog.Username
import org.ratelog.user.UserRepository

/**
 * Fork (2026-12-28): what someone types in the sign-in box, turned into the account's username. The box has always said
 * "Username or Email", but sign-in matched the username exactly: `nicholas` (or the iPhone's `Nicholas` for `nicholas`)
 * and the email address both failed. Now:
 * - text with an `@` is an email address (no username can hold one), matched whatever the capitals;
 * - anything else is a username: the exact name first, then the same letters in other capitals (names are already
 *   unique ignoring case, see CreateUserHandler).
 *
 * [LoginThrottleFilter] swaps the typed text for this name before the lock check and the password check, so every way of
 * writing one account counts against one lock, and authentication still looks up the exact username.
 */
class LoginName(private val users: UserRepository) {

    /** The account's username for [typed] (already trimmed), or null when no account matches. */
    fun canonical(typed: String): String? {
        if (typed.isEmpty() || typed.length > MAX_LENGTH) return null
        val user = if ('@' in typed) {
            users.findByEmailIgnoringCase(Email(typed))
        } else {
            users.findByUsername(Username(typed)) ?: users.findByUsernameIgnoringCase(Username(typed))
        }
        return user?.username?.value
    }

    companion object {
        /** The email column's width; anything longer can't match and isn't looked up. */
        const val MAX_LENGTH = 255
    }
}
