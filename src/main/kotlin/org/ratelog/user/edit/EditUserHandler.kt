package org.ratelog.user.edit

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.Email
import org.ratelog.Password
import org.ratelog.Role
import org.ratelog.Username
import org.ratelog.apitoken.ApiTokenRepository
import org.ratelog.user.User
import org.ratelog.user.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

data class EditUserCommand(
    val currentUser: User,
    val targetUserId: User.Id,
    val newUsername: Username,
    val newEmail: Email,
    val currentPassword: Password?,
    val newPassword: Password?,
    val newRole: Role?,
)

/** Fork (2026-12-07): the saved account, and how many API tokens a new password revoked. */
data class EditedUser(val user: User, val revokedApiTokens: Int = 0)

@Component
class EditUserHandler(
    private val userRepository: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val apiTokenRepository: ApiTokenRepository,
) {
    private val logger = LoggerFactory.getLogger(EditUserHandler::class.java)

    @Transactional
    fun handle(command: EditUserCommand): Either<EditUserHandlerError, EditedUser> = either {
        val isSelfEdit = command.currentUser.id == command.targetUserId
        ensure(isSelfEdit || command.currentUser.role.isAdminLike) { EditUserHandlerError.Forbidden }

        val target = userRepository.findById(command.targetUserId)
            ?: raise(EditUserHandlerError.UserNotFound)

        if (!isSelfEdit && command.currentUser.role == Role.ADMIN) {
            ensure(target.role in ADMIN_MANAGED_ROLES) { EditUserHandlerError.CannotEditAdmin }
        }

        val actingUser = (if (isSelfEdit) target else command.currentUser.id?.let { userRepository.findById(it) })
            ?: raise(EditUserHandlerError.Forbidden)

        // Fork: your own account always needs your current password; only a superadmin editing someone else skips it.
        if (isSelfEdit || command.currentUser.role != Role.SUPERADMIN) {
            ensure(command.currentPassword != null) { EditUserHandlerError.MissingCurrentPassword }
        }

        command.currentPassword?.let { currentPassword ->
            ensure(passwordEncoder.matches(currentPassword.value, actingUser.passwordHash)) {
                EditUserHandlerError.InvalidCurrentPassword
            }
        }

        // Fork (2026-12-06): taken case-insensitively; changing only the case of your own name is fine.
        val existingByUsername = userRepository.findByUsernameIgnoringCase(command.newUsername)
        ensure(existingByUsername == null || existingByUsername.id == command.targetUserId) {
            EditUserHandlerError.UsernameAlreadyExists
        }

        // Fork (2026-12-28): taken ignoring case, like usernames (sign-in accepts the email in any capitals).
        ensure(userRepository.findUpToTwoByEmailIgnoringCase(command.newEmail).all { it.id == command.targetUserId }) {
            EditUserHandlerError.EmailAlreadyExists
        }

        val newRole = command.newRole ?: target.role

        if (newRole != target.role) {
            ensure(command.currentUser.role.isAdminLike) { EditUserHandlerError.CannotChangeRole }
            ensure(newRole != Role.SUPERADMIN) { EditUserHandlerError.CannotPromoteToSuperadmin }
            ensure(target.role != Role.SUPERADMIN) { EditUserHandlerError.CannotChangeSuperadminRole }
            ensure(!isSelfEdit) { EditUserHandlerError.CannotDemoteYourself }
            // Fork: an ADMIN may give or take away MANAGER (USER <-> MANAGER); other role changes stay SUPERADMIN-only.
            if (command.currentUser.role != Role.SUPERADMIN) {
                ensure(target.role in ADMIN_MANAGED_ROLES && newRole in ADMIN_MANAGED_ROLES) { EditUserHandlerError.CannotChangeRole }
            }
        }

        val newHash = command.newPassword?.value?.let(passwordEncoder::encode) ?: target.passwordHash

        userRepository.updateCredentials(command.targetUserId, command.newUsername, command.newEmail, newHash)
        if (newRole != target.role) {
            userRepository.updateRole(command.targetUserId, newRole)
        }

        // Fork (2026-12-07): a new password, set by the owner or reset by an admin, also revokes every API token of the
        // account, so a token that leaked stops working along with the old password. Tokens made afterwards work.
        val revoked = if (command.newPassword != null) apiTokenRepository.deleteByUserId(command.targetUserId) else 0
        if (revoked > 0) {
            logger.info("Password of account {} changed by account {}: {} API token(s) revoked",
                command.targetUserId.value, command.currentUser.id?.value, revoked)
        }

        EditedUser(userRepository.findById(command.targetUserId)!!, revoked)
    }

    companion object {
        /** Fork: the accounts an ADMIN may edit, and the roles an ADMIN may switch them between. */
        val ADMIN_MANAGED_ROLES = setOf(Role.USER, Role.MANAGER)
    }
}
