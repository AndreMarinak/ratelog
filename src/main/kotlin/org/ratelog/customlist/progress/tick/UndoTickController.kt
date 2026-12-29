package org.ratelog.customlist.progress.tick

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.progress.GetListProgressError
import org.ratelog.user.User
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody

/** The tick-off bar's Cancel (CSRF-protected form, sent with `fetch` by list-tick.js): one `item` per changed title. */
@Controller
class UndoTickController(
    private val handler: UndoTickHandler,
) {
    @PostMapping("/list/{id}/tick-undo")
    @ResponseBody
    fun undo(
        @PathVariable id: Long,
        @RequestParam("item", required = false) items: Array<String>?,
        @CurrentUser user: User,
    ): ResponseEntity<Map<String, Any>> {
        val states = items.orEmpty().map { TickState.parse(it) ?: return ResponseEntity.badRequest().body(mapOf("ok" to false)) }
        return handler.handle(UndoTick(CustomList.Id(id), user.id!!, states)).fold(
            { error ->
                val status = when (error) {
                    GetListProgressError.ListNotFound -> HttpStatus.NOT_FOUND
                    GetListProgressError.NotAuthorized -> HttpStatus.FORBIDDEN
                }
                ResponseEntity.status(status).body(mapOf("ok" to false))
            },
            { restored -> ResponseEntity.ok(mapOf("ok" to true, "restored" to restored)) },
        )
    }
}
