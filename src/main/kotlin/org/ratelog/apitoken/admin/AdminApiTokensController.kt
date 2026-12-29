package org.ratelog.apitoken.admin

import org.ratelog.annotations.CurrentUser
import org.ratelog.apitoken.ApiTokenRepository
import org.ratelog.user.User
import org.ratelog.user.adminlist.AdminUsersController
import org.ratelog.user.adminlist.AdminUsersLinks
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/** Fork (2026-12-07): Admin > Users' "Revoke API tokens" button. */
@Controller
class AdminApiTokensController(
    private val handler: RevokeAllApiTokensHandler,
) {
    @PostMapping("/admin/users/{id}/api-tokens/revoke")
    fun revokeAll(
        @CurrentUser currentUser: User,
        @PathVariable("id") id: Long,
        @RequestParam("q", required = false) q: String?,
        @RequestParam("page", required = false) page: String?,
        redirectAttributes: RedirectAttributes,
    ): String {
        handler.handle(RevokeAllApiTokensCommand(currentUser, User.Id(id))).fold(
            { error ->
                redirectAttributes.addFlashAttribute("error", when (error) {
                    RevokeAllApiTokensError.Forbidden -> "admin.error.forbidden"
                    RevokeAllApiTokensError.UserNotFound -> "admin.error.user.not.found"
                })
            },
            { redirectAttributes.addFlashAttribute("success", "admin.api.tokens.revoked") }
        )
        return AdminUsersLinks.redirect(q, page)
    }
}

/** Adds `apiTokenCounts` (account id -> number of API tokens) to Admin > Users, one grouped query. */
@ControllerAdvice(assignableTypes = [AdminUsersController::class])
class AdminApiTokenCountsAdvice(
    private val apiTokenRepository: ApiTokenRepository,
) {
    @ModelAttribute
    fun addApiTokenCounts(@CurrentUser currentUser: User?, model: Model) {
        if (currentUser?.role?.isAdminLike != true) return
        model.addAttribute("apiTokenCounts", apiTokenRepository.countByUser().mapKeys { it.key.value })
    }
}
