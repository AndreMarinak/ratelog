package org.ratelog.apitoken.admin

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.Role
import org.ratelog.apitoken.ApiTokenRepository
import org.ratelog.user.User
import org.ratelog.user.UserRepository
import org.ratelog.user.edit.EditUserHandler
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

sealed interface RevokeAllApiTokensError {
    data object Forbidden : RevokeAllApiTokensError
    data object UserNotFound : RevokeAllApiTokensError
}

data class RevokeAllApiTokensCommand(
    val currentUser: User,
    val targetUserId: User.Id,
)

/**
 * Fork (2026-12-07): an admin revokes every API token of an account at once (Admin > Users, the key button). Same reach
 * as editing the account: a superadmin any account, an admin users and managers (and itself). Logged with account ids.
 */
@Service
class RevokeAllApiTokensHandler(
    private val userRepository: UserRepository,
    private val apiTokenRepository: ApiTokenRepository,
) {
    private val logger = LoggerFactory.getLogger(RevokeAllApiTokensHandler::class.java)

    @Transactional
    fun handle(command: RevokeAllApiTokensCommand): Either<RevokeAllApiTokensError, Int> = either {
        val actor = command.currentUser
        ensure(actor.role.isAdminLike) { RevokeAllApiTokensError.Forbidden }
        val target = userRepository.findById(command.targetUserId) ?: raise(RevokeAllApiTokensError.UserNotFound)
        if (actor.role != Role.SUPERADMIN && target.id != actor.id) {
            ensure(target.role in EditUserHandler.ADMIN_MANAGED_ROLES) { RevokeAllApiTokensError.Forbidden }
        }
        val revoked = apiTokenRepository.deleteByUserId(command.targetUserId)
        logger.info("Admin account {} revoked all API tokens of account {}: {} revoked", actor.id?.value, command.targetUserId.value, revoked)
        revoked
    }
}
