package org.ratelog.avatar.admin

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.Role
import org.ratelog.avatar.AvatarImageError
import org.ratelog.avatar.remove.RemoveAvatar
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.upload.UploadAvatar
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.avatar.upload.UploadedAvatar
import org.ratelog.user.User
import org.ratelog.user.UserRepository
import org.ratelog.user.edit.EditUserHandler
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

class AdminSetAvatar(val currentUser: User, val targetUserId: User.Id, val bytes: ByteArray)
class AdminRemoveAvatar(val currentUser: User, val targetUserId: User.Id)

sealed interface AdminAvatarError {
    data object Forbidden : AdminAvatarError
    data object UserNotFound : AdminAvatarError
    data class Image(val error: AvatarImageError) : AdminAvatarError
}

/**
 * Fork (2026-12-28; user: "user settings under admin should also allow changing users photo"): an admin changes or
 * removes someone else's picture from Admin > Users. Who may: the same as editing that account (EditUserHandler) — a
 * superadmin anyone, an admin themself and the roles in [EditUserHandler.ADMIN_MANAGED_ROLES] (not another admin or a
 * superadmin), a manager or user nobody (the admin URL rule already stops them). The picture goes through the same
 * [UploadAvatarHandler] / [RemoveAvatarHandler] as your own (type by bytes, 256 px square, no EXIF).
 */
@Service
class AdminAvatarHandler(
    private val userRepository: UserRepository,
    private val upload: UploadAvatarHandler,
    private val remove: RemoveAvatarHandler,
) {
    private val logger = LoggerFactory.getLogger(AdminAvatarHandler::class.java)

    fun upload(command: AdminSetAvatar): Either<AdminAvatarError, UploadedAvatar> = either {
        val target = authorize(command.currentUser, command.targetUserId).bind()
        val saved = upload.handle(UploadAvatar(target.id!!, command.bytes)).mapLeft { AdminAvatarError.Image(it) }.bind()
        logger.info("Admin account {} changed the picture of account {}", command.currentUser.id?.value, target.id.value)
        saved
    }

    /** True when there was a picture to remove. */
    fun remove(command: AdminRemoveAvatar): Either<AdminAvatarError, Boolean> = either {
        val target = authorize(command.currentUser, command.targetUserId).bind()
        val removed = remove.handle(RemoveAvatar(target.id!!))
        if (removed) logger.info("Admin account {} removed the picture of account {}", command.currentUser.id?.value, target.id.value)
        removed
    }

    private fun authorize(actor: User, targetId: User.Id): Either<AdminAvatarError, User> = either {
        ensure(actor.role.isAdminLike) { AdminAvatarError.Forbidden }
        val target = userRepository.findById(targetId) ?: raise(AdminAvatarError.UserNotFound)
        if (actor.role != Role.SUPERADMIN && target.id != actor.id) {
            ensure(target.role in EditUserHandler.ADMIN_MANAGED_ROLES) { AdminAvatarError.Forbidden }
        }
        target
    }

    companion object {
        /** For the template: whether [actorRole] (with [actorId]) may change [target]'s picture. Mirrors [authorize]. */
        fun canChange(actorRole: Role, actorId: Long?, target: User): Boolean =
            actorRole.isAdminLike && (actorRole == Role.SUPERADMIN || target.id?.value == actorId || target.role in EditUserHandler.ADMIN_MANAGED_ROLES)
    }
}
