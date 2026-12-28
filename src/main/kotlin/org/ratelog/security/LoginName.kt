package org.ratelog.security

import org.ratelog.Email
import org.ratelog.Username
import org.ratelog.user.UserRepository

/**
 * Fork (2026-12-28): what someone types in the sign-in box, turned into the account's username. The box has always said
 * "Username or Email", but sign-in matched the username exactly: `nicholas` (or the iPhone's `Nicholas` for `nicholas`)
 * and the email address both failed. Now:
 * - text with an `@` is an email address (no username can hold one): the exact address first, then the same letters
 *   in other capitals;
 * - anything else is a username: the exact name first, then the same letters in other capitals.
 * A match ignoring case counts only when exactly one account has it (both are unique ignoring case on create and edit,
 * and migrations V1148 / V1158 enforce it unless older data already holds such a pair): two accounts that differ only
 * in capitals resolve to neither, so one can never be signed into with the other's spelling.
 *
 * [LoginThrottleFilter] swaps the typed text for this name before the lock check and the password check, so every way of
 * writing one account counts against one lock, and authentication still looks up the exact username.
 */
class LoginName(private val users: UserRepository) {

    /** The account's username for [typed] (already trimmed), or null when no account matches. */
    fun canonical(typed: String): String? {
        if (typed.isEmpty() || typed.length > MAX_LENGTH) return null
        val user = if ('@' in typed) {
            users.findByEmail(Email(typed)) ?: users.findUpToTwoByEmailIgnoringCase(Email(typed)).singleOrNull()
        } else {
            users.findByUsername(Username(typed)) ?: users.findUpToTwoByUsernameIgnoringCase(Username(typed)).singleOrNull()
        }
        return user?.username?.value
    }

    companion object {
        /** The email column's width; anything longer can't match and isn't looked up. */
        const val MAX_LENGTH = 255
    }
}
