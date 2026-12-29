package org.ratelog.user

import org.ratelog.Email
import org.ratelog.Lang
import org.ratelog.Role
import org.ratelog.Username

data class User(
    val id: Id?,
    val username: Username,
    val email: Email,
    val passwordHash: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val lang: Lang,
    val metadataLang: Lang,
    val role: Role,
) {
    data class Id(val value: Long)
}

interface UserRepository {
    fun findById(id: User.Id): User?
    fun findByUsername(username: Username): User?
    /** Fork (2026-12-06): `Admin` finds `admin`. Sign-in stays an exact match; this is for "is the name taken". */
    fun findByUsernameIgnoringCase(username: Username): User?
    fun findByEmail(email: Email): User?
    /** Fork (2026-12-28): sign-in accepts the email in any capitals (security/LoginName). */
    fun findByEmailIgnoringCase(email: Email): User?
    /** Every account whose email matches ignoring case, at most two (enough to tell one from several). */
    fun findUpToTwoByEmailIgnoringCase(email: Email): List<User>
    /** Every account whose username matches ignoring case, at most two (enough to tell one from several). */
    fun findUpToTwoByUsernameIgnoringCase(username: Username): List<User>
    fun save(user: User): User
    fun findByUsernameContaining(username: Username): List<User>
    fun findByUsernameContaining(username: Username, followerId: User.Id): List<User>

    fun findFollowingByUserId(userId: User.Id): List<User>
    fun isFollowing(followerId: User.Id, followedId: User.Id): Boolean
    fun toggleFollow(followerId: User.Id, followedId: User.Id)

    fun findAll(): List<User>
    /** Fork (2026-12-28): Admin > Users. Accounts whose name or email contains [text] (any capitals), newest first. */
    fun findPageMatching(text: String, limit: Int, offset: Long): List<User>
    /** How many accounts [findPageMatching] can page through. */
    fun countMatching(text: String): Long
    fun deleteById(id: User.Id)
    fun updateRole(id: User.Id, role: Role)
    fun updateCredentials(id: User.Id, username: Username, email: Email, passwordHash: String)
}
