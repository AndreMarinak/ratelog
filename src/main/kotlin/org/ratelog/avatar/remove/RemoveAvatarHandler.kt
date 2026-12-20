package org.ratelog.avatar.remove

import org.ratelog.avatar.AvatarRepository
import org.ratelog.user.User
import org.springframework.stereotype.Service

class RemoveAvatar(val userId: User.Id)

/** Fork (profile pictures, 2026-12-19): deletes your own picture; true when there was one. Initials show again. */
@Service
class RemoveAvatarHandler(private val avatars: AvatarRepository) {
    fun handle(command: RemoveAvatar): Boolean = avatars.delete(command.userId)
}
