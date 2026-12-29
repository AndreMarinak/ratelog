package org.ratelog.user.create

import arrow.core.getOrElse
import jakarta.servlet.http.HttpServletRequest
import org.ratelog.Email
import org.ratelog.Lang
import org.ratelog.Password
import org.ratelog.passwordErrorKey
import org.ratelog.Role
import org.ratelog.Username
import org.ratelog.annotations.CurrentUser
import org.ratelog.user.User
import org.ratelog.user.UserDetailsService
import org.ratelog.user.adminlist.AdminUsersLinks
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

@Controller
class CreateUserController(
    private val handler: CreateUserHandler,
) {

    @PostMapping("/admin/users/create")
    fun create(
        @CurrentUser currentUser: User,
        @RequestParam("username") username: String,
        @RequestParam("email") email: String,
        @RequestParam("password") password: String,
        @RequestParam("lang", required = false) lang: String?,
        @RequestParam("role") role: String,
        request: HttpServletRequest,
        redirectAttributes: RedirectAttributes,
    ): String {
        val parsedUsername = Username.parse(username).getOrElse {
            redirectAttributes.addFlashAttribute("error", "admin.error.invalid.username")
            return BACK
        }
        val parsedEmail = Email.parse(email).getOrElse {
            redirectAttributes.addFlashAttribute("error", "admin.error.invalid.email")
            return BACK
        }
        val parsedPassword = Password.parse(password).getOrElse { error ->
            redirectAttributes.addFlashAttribute("error", passwordErrorKey(error, "admin.error.invalid.password"))
            return BACK
        }
        val parsedRole = Role.parse(role).getOrElse {
            redirectAttributes.addFlashAttribute("error", "admin.error.invalid.role")
            return BACK
        }
        val resolvedLang = lang?.let { runCatching { Lang.valueOf(it) }.getOrNull() }
            ?: UserDetailsService.resolve(request)

        return CreateUserCommand(
            currentUser = currentUser,
            username = parsedUsername,
            email = parsedEmail,
            password = parsedPassword,
            lang = resolvedLang,
            role = parsedRole,
        ).let(handler::handle)
            .mapLeft(::mapError)
            .fold(
                { msg ->
                    redirectAttributes.addFlashAttribute("error", msg)
                    BACK
                },
                {
                    redirectAttributes.addFlashAttribute("success", "admin.success.user.created")
                    BACK
                }
            )
    }

    private companion object {
        /** Fork (2026-12-28): Admin > Users, where the new account is the first card. */
        const val BACK = "redirect:" + AdminUsersLinks.PATH
    }

    private fun mapError(error: CreateUserHandlerError): String = when (error) {
        CreateUserHandlerError.Forbidden -> "admin.error.forbidden"
        CreateUserHandlerError.UsernameAlreadyExists -> "admin.error.username.exists"
        CreateUserHandlerError.EmailAlreadyExists -> "admin.error.email.exists"
        CreateUserHandlerError.CannotPromoteToSuperadmin -> "admin.error.cannot.promote.superadmin"
        CreateUserHandlerError.CannotCreateAdmin -> "admin.error.cannot.create.admin"
        CreateUserHandlerError.ManagerCanOnlyCreateUsers -> "admin.error.forbidden"
    }
}