package org.ratelog.customlist.official.web

import org.ratelog.annotations.CurrentUser
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.getlistdetail.GetListDetailController
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.OfficialCategoryRule
import org.ratelog.customlist.official.OfficialListRepository
import org.ratelog.customlist.official.effectiveCategory
import org.ratelog.user.User
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute
import org.springframework.web.bind.annotation.PathVariable

/** What `fragments/official-lists :: listHeader` renders under the list title. */
data class ListOfficialView(
    val official: Boolean,
    /** Admins (ADMIN / SUPERADMIN) see the toggle on any list they can open; nobody else does. */
    val canToggle: Boolean,
    /** POST target of the toggle (SetListOfficialController). */
    val toggleHref: String,
    /** The shown list's visibility, set by [OfficialListVisibilityInterceptor] once the list has loaded. */
    val listPublic: Boolean = true,
    /** Fork (2026-12-06): the category an admin picked (official lists only; null = derived from [listName]). */
    val storedCategory: OfficialCategory? = null,
    /** The shown list's name, set with [listPublic]: it decides the category when none was picked. */
    val listName: String = "",
) {
    /** The value the toggle sends: the opposite of the current state. */
    val nextValue: Boolean get() = !official

    /**
     * The tab of /lists/official the list sits under (or would, once marked): the picked one, else the one its name
     * suggests. Pre-selected in the "Make official" and "Category…" dialogs.
     */
    val category: OfficialCategory get() = effectiveCategory(storedCategory, listName)

    /** The one the name suggests, marked "Suggested" in the dialogs. */
    val suggested: OfficialCategory get() = OfficialCategoryRule.derive(listName)

    /** Every category, in tab order, for the dialogs' choices. */
    val categories: List<OfficialCategory> get() = OfficialCategory.entries

    /** POST target of the "Category…" dialog (SetOfficialCategoryController). */
    val categoryHref: String get() = "$toggleHref/category"

    /** Official but private: in no Official section, and only its owner can open it ("Official list · Hidden"). */
    val hidden: Boolean get() = official && !listPublic
}

/*
 * Adds `listOfficial` to /list/{id} without touching the upstream list controller and handler (same approach as
 * ListProgressModelAdvice). The template only renders it when the list itself is shown, so a private list's
 * state never reaches someone who can't open it.
 */
@ControllerAdvice(assignableTypes = [GetListDetailController::class])
class ListOfficialModelAdvice(
    private val officialLists: OfficialListRepository,
) {
    @ModelAttribute
    fun addListOfficial(
        @CurrentUser user: User?,
        @PathVariable("id") listId: Long,
        model: Model,
    ) {
        val id = CustomList.Id(listId)
        val official = officialLists.isOfficial(id)
        val canToggle = user?.role?.isAdminLike == true
        model.addAttribute(
            "listOfficial",
            ListOfficialView(
                official = official,
                canToggle = canToggle,
                toggleHref = "/list/$listId/official",
                // Only admins see the category (the dialogs); one more query for them only.
                storedCategory = if (official && canToggle) officialLists.storedCategory(id) else null,
            ),
        )
    }
}
