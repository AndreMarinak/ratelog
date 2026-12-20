package org.ratelog.avatar

import org.ratelog.user.User
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository

/** A stored picture's bytes (only ever read to serve one picture). */
class StoredAvatar(val bytes: ByteArray, val version: String)

/** Who has a picture, without the pictures: enough to build every avatar URL on a page. */
data class AvatarVersion(val userId: Long, val username: String, val version: String)

/** Fork (profile pictures, 2026-12-19): table `user_avatars` (V1157). */
interface AvatarRepository {
    fun find(userId: User.Id): StoredAvatar?
    fun version(userId: User.Id): String?
    fun versions(): List<AvatarVersion>
    fun save(userId: User.Id, image: AvatarImage)
    /** True when there was a picture to delete. */
    fun delete(userId: User.Id): Boolean
}

@Repository
class JdbcAvatarRepository(private val jdbc: JdbcTemplate) : AvatarRepository {
    override fun find(userId: User.Id): StoredAvatar? =
        jdbc.query("SELECT image, version FROM user_avatars WHERE user_id = ?", { rs, _ ->
            StoredAvatar(rs.getBytes("image"), rs.getString("version"))
        }, userId.value).firstOrNull()

    override fun version(userId: User.Id): String? =
        jdbc.query("SELECT version FROM user_avatars WHERE user_id = ?", { rs, _ -> rs.getString(1) }, userId.value).firstOrNull()

    override fun versions(): List<AvatarVersion> =
        jdbc.query(
            "SELECT a.user_id, u.username, a.version FROM user_avatars a JOIN users u ON u.id = a.user_id",
        ) { rs, _ -> AvatarVersion(rs.getLong(1), rs.getString(2), rs.getString(3)) }

    override fun save(userId: User.Id, image: AvatarImage) {
        jdbc.update(
            "INSERT INTO user_avatars (user_id, image, version, updated_at_epoch_ms) VALUES (?, ?, ?, ?) " +
                "ON CONFLICT (user_id) DO UPDATE SET image = EXCLUDED.image, version = EXCLUDED.version, " +
                "updated_at_epoch_ms = EXCLUDED.updated_at_epoch_ms",
            userId.value, image.bytes, image.version, System.currentTimeMillis(),
        )
    }

    override fun delete(userId: User.Id): Boolean =
        jdbc.update("DELETE FROM user_avatars WHERE user_id = ?", userId.value) > 0
}
