package org.ratelog.user.delete

import org.ratelog.annotations.CurrentUser
import org.ratelog.user.User
import org.ratelog.user.adminlist.AdminUsersLinks
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

@Controller
class DeleteUserController(
    private val handler: DeleteUserHandler,
) {

    @PostMapping("/admin/users/{id}/delete")
    fun delete(
        @CurrentUser currentUser: User,
        @PathVariable("id") id: Long,
        @RequestParam("q", required = false) q: String?,
        @RequestParam("page", required = false) page: String?,
        redirectAttributes: RedirectAttributes,
    ): String {
        return DeleteUserCommand(currentUser, User.Id(id))
            .let(handler::handle)
            .mapLeft(::mapError)
            .fold(
                { msg ->
                    redirectAttributes.addFlashAttribute("error", msg)
                    AdminUsersLinks.redirect(q, page)
                },
                {
                    if (currentUser.id!!.value == id) {
                        SecurityContextHolder.clearContext()
                        redirectAttributes.addFlashAttribute("success", "admin.success.user.deleted.self")
                        "redirect:/login?deleted=true"
                    } else {
                        redirectAttributes.addFlashAttribute("success", "admin.success.user.deleted")
                        AdminUsersLinks.redirect(q, page)
                    }
                }
            )
    }

    private fun mapError(error: DeleteUserHandlerError): String = when (error) {
        DeleteUserHandlerError.Forbidden -> "admin.error.forbidden"
        DeleteUserHandlerError.UserNotFound -> "admin.error.user.not.found"
        DeleteUserHandlerError.CannotDeleteYourself -> "admin.error.cannot.delete.self"
        DeleteUserHandlerError.CannotDeleteSuperadmin -> "admin.error.cannot.delete.superadmin"
        DeleteUserHandlerError.CannotDeleteAdmin -> "admin.error.cannot.delete.admin"
    }
}