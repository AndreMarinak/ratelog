package org.ratelog.customlist.official.category

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/**
 * The admin's "Category…" dialog on an official list page (fork, 2026-12-06; CSRF form, saved in place with
 * `data-inplace="#listRegion"`). Always returns to the list with a flash message.
 */
@Controller
class SetOfficialCategoryController(
    private val handler: SetOfficialCategoryHandler,
) {
    @PostMapping("/list/{id}/official/category")
    fun setCategory(
        @PathVariable id: Long,
        @RequestParam("category") category: String,
        @CurrentUser user: User,
        redirectAttributes: RedirectAttributes,
    ): String {
        val picked = OfficialCategory.parse(category)
        if (picked == null) {
            redirectAttributes.addFlashAttribute("error", "list.official.category.error.unknown")
            return "redirect:/list/$id"
        }
        handler.handle(SetOfficialCategory(CustomList.Id(id), user.id!!, picked)).fold(
            { error ->
                val message = when (error) {
                    SetOfficialCategoryError.ListNotFound -> "list.not.found"
                    SetOfficialCategoryError.NotAdmin -> "list.official.error.forbidden"
                    SetOfficialCategoryError.NotOfficial -> "list.official.category.error.not.official"
                }
                redirectAttributes.addFlashAttribute("error", message)
            },
            { change -> redirectAttributes.addFlashAttribute("success", "list.official.category.saved.${change.category.key}") },
        )
        return "redirect:/list/$id"
    }
}
