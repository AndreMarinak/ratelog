package org.ratelog.user.edit

import arrow.core.Either
import arrow.core.getOrElse
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.Email
import org.ratelog.Password
import org.ratelog.passwordErrorKey
import org.ratelog.Role
import org.ratelog.Username
import org.ratelog.annotations.CurrentUser
import org.ratelog.user.AppUserDetails
import org.ratelog.user.User
import org.ratelog.user.adminlist.AdminUsersLinks
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

private data class EditUserInput(
    val username: Username,
    val email: Email,
    val currentPassword: Password?,
    val newPassword: Password?,
    val role: Role?,
)

@Controller
class EditUserController(
    private val handler: EditUserHandler,
) {

    @PostMapping("/edit-profile")
    fun editProfile(
        @CurrentUser user: User,
        @RequestParam("username") username: String,
        @RequestParam("email") email: String,
        @RequestParam("currentPassword", required = false) currentPassword: String?,
        @RequestParam("newPassword", required = false) newPassword: String?,
        redirectAttributes: RedirectAttributes,
    ): String {
        val profilePath = "/profile/${user.id!!.value}"

        val input = parseInput(username, email, currentPassword, newPassword, null).getOrElse { errorKey ->
            redirectAttributes.addFlashAttribute("error", errorKey)
            return "redirect:$profilePath"
        }

        return EditUserCommand(
            currentUser = user,
            targetUserId = user.id!!,
            newUsername = input.username,
            newEmail = input.email,
            currentPassword = input.currentPassword,
            newPassword = input.newPassword,
            newRole = null,
        ).let(handler::handle)
            .mapLeft(::mapError)
            .fold(
                { errorKey ->
                    redirectAttributes.addFlashAttribute("error", errorKey)
                    "redirect:$profilePath"
                },
                { edited ->
                    refreshCurrentUserDetails(edited.user)
                    // Fork (2026-12-07): say so when the new password revoked API tokens.
                    redirectAttributes.addFlashAttribute("success",
                        if (edited.revokedApiTokens > 0) "edit.success.user.updated.tokens.revoked" else "edit.success.user.updated")
                    "redirect:$profilePath"
                }
            )
    }

    @PostMapping("/admin/users/{id}")
    fun editUser(
        @CurrentUser user: User,
        @PathVariable("id") id: Long,
        @RequestParam("username") username: String,
        @RequestParam("email") email: String,
        @RequestParam("currentPassword", required = false) currentPassword: String?,
        @RequestParam("newPassword", required = false) newPassword: String?,
        @RequestParam("role", required = false) role: String?,
        // Fork (2026-12-28): Admin > Users' search and page, so the save comes back to the same place.
        @RequestParam("q", required = false) q: String?,
        @RequestParam("page", required = false) page: String?,
        redirectAttributes: RedirectAttributes,
    ): String {
        val input = parseInput(username, email, currentPassword, newPassword, role).getOrElse { errorKey ->
            redirectAttributes.addFlashAttribute("error", errorKey)
            return AdminUsersLinks.redirect(q, page)
        }

        return EditUserCommand(
            currentUser = user,
            targetUserId = User.Id(id),
            newUsername = input.username,
            newEmail = input.email,
            currentPassword = input.currentPassword,
            newPassword = input.newPassword,
            newRole = input.role,
        ).let(handler::handle)
            .mapLeft(::mapError)
            .fold(
                { errorKey ->
                    redirectAttributes.addFlashAttribute("error", errorKey)
                    AdminUsersLinks.redirect(q, page)
                },
                { edited ->
                    if (user.id!!.value == id) {
                        refreshCurrentUserDetails(edited.user)
                    }
                    redirectAttributes.addFlashAttribute("success",
                        if (edited.revokedApiTokens > 0) "admin.success.user.updated.tokens.revoked" else "admin.success.user.updated")
                    AdminUsersLinks.redirect(q, page)
                }
            )
    }

    private fun parseInput(
        username: String,
        email: String,
        currentPassword: String?,
        newPassword: String?,
        role: String?,
    ): Either<String, EditUserInput> = either {
        val parsedUsername = Username.parse(username).getOrElse {
            raise("edit.error.invalid.username.format")
        }

        val parsedEmail = Email.parse(email).getOrElse {
            raise("edit.error.invalid.email.format")
        }

        // Fork (2026-12-28, bug sweep): passwords are not trimmed. Sign-in and account creation use them exactly as
        // typed, so trimming here saved a password that then failed at sign-in (a space at either end). Blank still
        // means "not filled in".
        val parsedCurrentPassword = currentPassword?.takeIf { it.isNotBlank() }?.let {
            Password(it)
        }

        val parsedNewPassword = newPassword?.takeIf { it.isNotBlank() }?.let {
            Password.parse(it).getOrElse { error ->
                raise(passwordErrorKey(error, "edit.error.invalid.new.password"))
            }
        }

        val parsedRole = role?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Role.parse(it).getOrElse {
                raise("admin.error.invalid.role")
            }
        }

        EditUserInput(
            username = parsedUsername,
            email = parsedEmail,
            currentPassword = parsedCurrentPassword,
            newPassword = parsedNewPassword,
            role = parsedRole,
        )
    }

    private fun refreshCurrentUserDetails(updated: User) {
        val auth = SecurityContextHolder.getContext().authentication
        val currentDetails = auth?.principal as? AppUserDetails ?: return
        val authorities: Collection<GrantedAuthority> = AppUserDetails.from(updated).authorities
        val newAuth = UsernamePasswordAuthenticationToken(
            AppUserDetails(
                id = currentDetails.id,
                username = updated.username.value,
                email = updated.email.value,
                password = updated.passwordHash,
                lang = updated.lang,
                metadataLang = updated.metadataLang,
                role = updated.role,
            ),
            auth.credentials,
            authorities
        )
        SecurityContextHolder.getContext().authentication = newAuth
    }

    private fun mapError(error: EditUserHandlerError): String = when (error) {
        EditUserHandlerError.Forbidden -> "admin.error.forbidden"
        EditUserHandlerError.UserNotFound -> "edit.error.user.not.found"
        EditUserHandlerError.UsernameAlreadyExists -> "edit.error.username.already.exists"
        EditUserHandlerError.EmailAlreadyExists -> "edit.error.email.already.exists"
        EditUserHandlerError.MissingCurrentPassword -> "edit.error.missing.current.password"
        EditUserHandlerError.InvalidCurrentPassword -> "edit.error.invalid.current.password"
        EditUserHandlerError.CannotEditAdmin -> "admin.error.cannot.edit.admin"
        EditUserHandlerError.CannotChangeRole -> "admin.error.cannot.change.role"
        EditUserHandlerError.CannotPromoteToSuperadmin -> "admin.error.cannot.promote.superadmin"
        EditUserHandlerError.CannotChangeSuperadminRole -> "admin.error.cannot.change.superadmin.role"
        EditUserHandlerError.CannotDemoteYourself -> "admin.error.cannot.demote.self"
    }
}
