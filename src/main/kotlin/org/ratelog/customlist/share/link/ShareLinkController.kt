package org.ratelog.customlist.share.link

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.share.ShareMetaFactory
import org.ratelog.user.User
import org.springframework.context.MessageSource
import org.springframework.context.i18n.LocaleContextHolder
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.servlet.mvc.support.RedirectAttributes

/** The Share button's answer (`static/share.js`): the link to send, absolute. */
data class ShareLinkResponse(
    val ok: Boolean,
    val url: String?,
    val message: String,
)

/**
 * The owner's link controls on `/list/{id}` (fork, private share links 2026-12-07), owner only (anyone else: not found):
 * - `POST /list/{id}/share-link`: the Share button's first tap turns link sharing on (an existing link is kept). `fetch`
 *   with `X-Requested-With: fetch` gets [ShareLinkResponse]; a plain form post goes back to the list.
 * - `POST /list/{id}/share-link/new` ("New link") and `.../off` ("Turn off"): in-place forms (`data-inplace`) in the list's
 *   "⋯" menu; the old link stops working at once. "New link" sets no flash: share.js copies the new link and says so.
 */
@Controller
class ShareLinkController(
    private val handler: ShareLinkHandler,
    private val meta: ShareMetaFactory,
    private val messages: MessageSource,
) {
    @PostMapping("/list/{id}/share-link")
    fun enable(@PathVariable id: Long, @CurrentUser user: User, redirectAttributes: RedirectAttributes): String {
        handler.enable(CustomList.Id(id), user.id!!).fold(
            { redirectAttributes.addFlashAttribute("error", NOT_FOUND_KEY) },
            { redirectAttributes.addFlashAttribute("success", "share.link.on.done") },
        )
        return "redirect:/list/$id"
    }

    @PostMapping("/list/{id}/share-link", headers = ["X-Requested-With=fetch"])
    @ResponseBody
    fun enableJson(@PathVariable id: Long, @CurrentUser user: User): ResponseEntity<ShareLinkResponse> =
        handler.enable(CustomList.Id(id), user.id!!).fold(
            { ResponseEntity.status(HttpStatus.NOT_FOUND).body(ShareLinkResponse(false, null, text(NOT_FOUND_KEY))) },
            { ResponseEntity.ok(ShareLinkResponse(true, meta.linkUrl(it.token!!), text("share.link.on.done"))) },
        )

    @PostMapping("/list/{id}/share-link/new")
    fun renew(@PathVariable id: Long, @CurrentUser user: User, redirectAttributes: RedirectAttributes): String {
        handler.renew(CustomList.Id(id), user.id!!).onLeft { redirectAttributes.addFlashAttribute("error", NOT_FOUND_KEY) }
        return "redirect:/list/$id"
    }

    @PostMapping("/list/{id}/share-link/off")
    fun turnOff(@PathVariable id: Long, @CurrentUser user: User, redirectAttributes: RedirectAttributes): String {
        handler.turnOff(CustomList.Id(id), user.id!!).fold(
            { redirectAttributes.addFlashAttribute("error", NOT_FOUND_KEY) },
            { redirectAttributes.addFlashAttribute("success", "share.link.off.done") },
        )
        return "redirect:/list/$id"
    }

    private fun text(key: String): String = messages.getMessage(key, null, LocaleContextHolder.getLocale())

    companion object {
        private const val NOT_FOUND_KEY = "list.not.found"
    }
}
