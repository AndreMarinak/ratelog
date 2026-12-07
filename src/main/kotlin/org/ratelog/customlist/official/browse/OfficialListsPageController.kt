package org.ratelog.customlist.official.browse

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.web.OfficialListsType
import org.ratelog.customlist.share.ListSharePolicy
import org.ratelog.customlist.share.OfficialPreview
import org.ratelog.customlist.share.ShareMetaFactory
import org.ratelog.user.User
import org.ratelog.user.login.LoginNext
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam

/**
 * `/lists/official`: every official list with the viewer's progress (the rows' "See all"), in category tabs
 * (`?category=series`, fork 2026-12-06; [OfficialListsPageView]). Discover's row links here with its mode
 * (`?type=movie` / `?type=tv`): only lists with that type of title, as in the row, on every tab.
 * Share links (2026-12-06): the page is public. Logged out it shows the same tabs and rows read-only (no progress, no
 * Save), each card opening the list's own public page; it carries the link preview tags and the Share button either way.
 */
@Controller
class OfficialListsPageController(
    private val handler: GetOfficialListsHandler,
    private val shareMeta: ShareMetaFactory? = null,
) {
    @GetMapping("/lists/official")
    fun officialLists(
        @CurrentUser user: User?,
        @RequestParam("type", required = false) type: String?,
        @RequestParam("category", required = false) category: String?,
        model: Model,
        @RequestParam("view", required = false) view: String? = null,
    ): String {
        val mode = OfficialListsType.parse(type)
        val lists = handler.handle(user?.id, containing = mode)
        model.addAttribute(
            "officialPage",
            OfficialListsPageView.of(
                lists, OfficialCategory.parse(category), mode, readOnly = user == null,
                savedRequested = category?.trim()?.lowercase() == OfficialTab.SAVED_KEY,
                gridRequested = view?.trim()?.lowercase() == "grid",
            ),
        )
        model.addAttribute("signedOut", user == null)
        if (user == null) {
            // "Log in" comes back to this tab.
            model.addAttribute("officialLoginHref", LoginNext.loginHref(OfficialListsPageView.href(OfficialCategory.parse(category), mode, grid = view?.trim()?.lowercase() == "grid")))
        }
        if (ListSharePolicy.OFFICIAL_PAGE_SHAREABLE && shareMeta != null) {
            // The preview always shows every official list (a link is the same for everyone), whatever the tab.
            val all = (if (mode == null) lists else handler.handle(null)).sortedBy { it.baseOrder }.map { it.list }
            model.addAttribute("shareMeta", shareMeta.forOfficialPage(all.size, OfficialPreview.version(all)))
        }
        return "lists-official"
    }
}
