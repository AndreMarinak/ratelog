package org.ratelog.test

import org.ratelog.avatar.AvatarImage
import org.ratelog.avatar.AvatarRepository
import org.ratelog.avatar.AvatarVersion
import org.ratelog.avatar.StoredAvatar
import org.ratelog.user.User
import java.util.concurrent.ConcurrentHashMap

/** Fake of the `user_avatars` table; [usernames] stands in for the join with `users` (id -> username). */
class InMemoryAvatarRepository(private val usernames: (Long) -> String? = { "user$it" }) : AvatarRepository {
    private val store = ConcurrentHashMap<Long, StoredAvatar>()
    var versionsCalls = 0
        private set

    override fun find(userId: User.Id): StoredAvatar? = store[userId.value]
    override fun version(userId: User.Id): String? = store[userId.value]?.version
    override fun versions(): List<AvatarVersion> {
        versionsCalls += 1
        return store.mapNotNull { (id, a) -> usernames(id)?.let { AvatarVersion(id, it, a.version) } }
    }
    override fun save(userId: User.Id, image: AvatarImage) { store[userId.value] = StoredAvatar(image.bytes, image.version) }
    override fun delete(userId: User.Id): Boolean = store.remove(userId.value) != null
}
