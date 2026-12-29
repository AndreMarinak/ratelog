package org.ratelog.user.adminlist

import org.ratelog.annotations.CurrentUser
import org.ratelog.avatar.admin.AdminAvatarHandler
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam

/**
 * Fork (2026-12-28): Admin > Users (`templates/admin/users.html`), the accounts that used to sit under Configuration:
 * search, pages, create, edit, revoke API tokens, delete, change or remove a picture. The admin URL rule lets only
 * ADMIN / SUPERADMIN in (SecurityConfig); which buttons each card shows follows the handlers' rules.
 */
@Controller
class AdminUsersController(
    private val handler: AdminUsersHandler,
) {
    @GetMapping(AdminUsersLinks.PATH)
    fun users(
        @CurrentUser currentUser: User,
        @RequestParam("q", required = false) q: String?,
        @RequestParam("page", required = false) page: String?,
        model: Model,
    ): String {
        val result = handler.handle(AdminUsersQuery(currentUser, q, page?.trim()?.toIntOrNull()))
            .fold(
                {
                    if (!model.containsAttribute("error")) model.addAttribute("error", "admin.error.forbidden")
                    AdminUsersPage(emptyList(), 0, 1, 1, AdminUsersHandler.normalize(q))
                },
                { it },
            )
        model.addAttribute("users", result.users)
        model.addAttribute("result", result)
        model.addAttribute("q", result.text)
        model.addAttribute("pager", AdminUsersLinks.pager(result.text, result.page, result.pageCount))
        model.addAttribute("prevHref", if (result.page > 1) AdminUsersLinks.href(result.text, result.page - 1) else null)
        model.addAttribute("nextHref", if (result.page < result.pageCount) AdminUsersLinks.href(result.text, result.page + 1) else null)
        // Appended to every form's action on the page, so each action comes back here.
        model.addAttribute("returnQuery", AdminUsersLinks.query(result.text, result.page))
        model.addAttribute("currentUserId", currentUser.id!!.value)
        model.addAttribute("currentUserRole", currentUser.role.name)
        // The cards whose picture this account may change (AdminAvatarHandler's rule).
        model.addAttribute("pictureEditable", result.users
            .filter { AdminAvatarHandler.canChange(currentUser.role, currentUser.id!!.value, it) }
            .map { it.id!!.value }.toSet())
        return "admin/users"
    }
}
