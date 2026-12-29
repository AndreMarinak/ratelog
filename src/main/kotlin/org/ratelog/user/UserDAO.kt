package org.ratelog.user

import org.springframework.data.annotation.Id
import org.springframework.data.jdbc.repository.query.Query
import org.springframework.data.relational.core.mapping.Column
import org.springframework.data.relational.core.mapping.Table
import org.springframework.data.repository.CrudRepository
import org.springframework.stereotype.Repository
import java.util.Optional

@Table("users")
data class UserEntity(
    @Id val id: Long? = null,
    val username: String,
    val email: String,
    @Column("password_hash") val passwordHash: String,
    @Column("created_at_epoch_ms") val createdAtEpochMs: Long,
    val lang: String,
    @Column("metadata_lang") val metadataLang: String = "en",
    val role: String,
)

@Table("users_follows")
data class UserFollowEntity(
    @Id val id: Long? = null,
    @Column("follower_id") val followerId: Long,
    @Column("followed_id") val followedId: Long,
    @Column("created_at_epoch_ms") val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Repository
interface UserDAO : CrudRepository<UserEntity, Long> {
    fun findByUsername(username: String): Optional<UserEntity>

    // Fork (2026-12-06): for the "username taken" check, so `Admin` can't sit next to `admin`.
    @Query("SELECT * FROM users WHERE LOWER(username) = LOWER(:username) ORDER BY id LIMIT 1")
    fun findByUsernameIgnoringCase(username: String): Optional<UserEntity>
    fun findByEmail(email: String): Optional<UserEntity>

    // Fork (2026-12-28): sign-in by email, whatever the capitals (LoginName).
    @Query("SELECT * FROM users WHERE LOWER(email) = LOWER(:email) ORDER BY id LIMIT 1")
    fun findByEmailIgnoringCase(email: String): Optional<UserEntity>

    // Fork (2026-12-28): sign-in resolves a name or email only when exactly one account matches (LoginName).
    @Query("SELECT * FROM users WHERE LOWER(email) = LOWER(:email) ORDER BY id LIMIT 2")
    fun findUpToTwoByEmailIgnoringCase(email: String): List<UserEntity>

    @Query("SELECT * FROM users WHERE LOWER(username) = LOWER(:username) ORDER BY id LIMIT 2")
    fun findUpToTwoByUsernameIgnoringCase(username: String): List<UserEntity>

    // Fork: case-insensitive, and `_` / `%` typed by the user match only themselves (see UsernameSearch.likePattern).
    @Query("SELECT * FROM users WHERE LOWER(username) LIKE LOWER(:pattern) ESCAPE '!' ORDER BY LOWER(username), id")
    fun findByUsernameContaining(pattern: String): List<UserEntity>

    @Query("SELECT * FROM users ORDER BY created_at_epoch_ms DESC, id DESC")
    fun findAllOrdered(): List<UserEntity>

    // Fork (2026-12-28): Admin > Users' search and pages (user/adminlist). `:pattern` comes from UsernameSearch.likePattern
    // ("%%" when nothing is typed), so the name or email contains the text, any capitals, `_` / `%` only themselves.
    @Query("""SELECT * FROM users
        WHERE LOWER(username) LIKE LOWER(:pattern) ESCAPE '!' OR LOWER(email) LIKE LOWER(:pattern) ESCAPE '!'
        ORDER BY created_at_epoch_ms DESC, id DESC LIMIT :limit OFFSET :offset""")
    fun findPageMatching(pattern: String, limit: Int, offset: Long): List<UserEntity>

    @Query("SELECT COUNT(*) FROM users WHERE LOWER(username) LIKE LOWER(:pattern) ESCAPE '!' OR LOWER(email) LIKE LOWER(:pattern) ESCAPE '!'")
    fun countMatching(pattern: String): Long

    @org.springframework.data.jdbc.repository.query.Modifying
    @Query("DELETE FROM users WHERE id = :id")
    fun deleteByIdRaw(id: Long)

    @org.springframework.data.jdbc.repository.query.Modifying
    @Query("UPDATE users SET role = :role WHERE id = :id")
    fun updateRoleRaw(id: Long, role: String)

    @org.springframework.data.jdbc.repository.query.Modifying
    @Query("UPDATE users SET username = :username, email = :email, password_hash = :passwordHash WHERE id = :id")
    fun updateCredentialsRaw(id: Long, username: String, email: String, passwordHash: String)
}

@Repository
interface UserFollowDAO : CrudRepository<UserFollowEntity, Long> {
    fun findByFollowerIdAndFollowedId(followerId: Long, followedId: Long): Optional<UserFollowEntity>

    @Query("SELECT u.* FROM users u INNER JOIN users_follows uf ON u.id = uf.followed_id WHERE uf.follower_id = :userId ORDER BY uf.created_at_epoch_ms DESC")
    fun findFollowingUsers(userId: Long): List<UserEntity>
}
