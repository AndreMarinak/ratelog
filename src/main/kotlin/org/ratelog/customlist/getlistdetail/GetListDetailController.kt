package org.ratelog.customlist.getlistdetail

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.official.web.OfficialListOrigin
import org.ratelog.customlist.share.SharedListPage
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam

@Controller
class GetListDetailController(
    private val handler: GetListDetailHandler,
    private val sharedListPage: SharedListPage,
) {
    @GetMapping("/list/{id}")
    fun getListDetail(
        @PathVariable id: Long,
        @CurrentUser user: User?,
        model: Model,
        @RequestParam(OfficialListOrigin.FROM, required = false) from: String? = null,
        @RequestParam(OfficialListOrigin.CAT, required = false) cat: String? = null,
        @RequestParam(OfficialListOrigin.TYPE, required = false) ctype: String? = null,
    ): String {
        // Fork (share links, 2026-12-06): signed out = the lean read-only page of a shareable list (SecurityConfig only
        // lets those through), built from stored data only. An official list gets "← Official lists" (2026-12-22),
        // back to the tab it was opened from (`?from=official&cat=...`).
        if (user == null) return sharedListPage.render(CustomList.Id(id), model, OfficialListOrigin.of(from, cat, ctype))
        val query = GetListDetailQuery(CustomList.Id(id), user.id, user.metadataLang)
        return handler.handle(query).fold(
            { error ->
                val message = when (error) {
                    is GetListDetailError.ListNotFound -> "list.not.found"
                    is GetListDetailError.NotAuthorized -> "list.not.authorized"
                }
                model.addAttribute("error", message)
                "list-detail"
            },
            { list ->
                model.addAttribute("list", list)
                model.addAttribute("isOwner", user.id == list.userId)
                "list-detail"
            }
        )
    }
}
