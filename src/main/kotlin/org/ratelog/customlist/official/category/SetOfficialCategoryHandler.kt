package org.ratelog.customlist.official.category

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListRepository
import org.ratelog.customlist.official.OfficialCategory
import org.ratelog.customlist.official.OfficialListRepository
import org.ratelog.customlist.official.effectiveCategory
import org.ratelog.user.User
import org.ratelog.user.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

sealed interface SetOfficialCategoryError {
    data object ListNotFound : SetOfficialCategoryError
    /** Only ADMIN / SUPERADMIN accounts pick categories, like marking lists official. */
    data object NotAdmin : SetOfficialCategoryError
    /** Only official lists have a category. */
    data object NotOfficial : SetOfficialCategoryError
}

data class SetOfficialCategory(
    val listId: CustomList.Id,
    val actorId: User.Id,
    /** Null: forget the pick, so the list's name decides again (`officialCategory: "auto"` in the API). */
    val category: OfficialCategory?,
)

data class OfficialCategoryChange(
    val listId: CustomList.Id,
    /** The category the list is shown under now (picked, else derived from its name). */
    val category: OfficialCategory,
    /** True when an admin picked it; false when it comes from the name. */
    val picked: Boolean,
)

/**
 * Moves an official list to another tab of `/lists/official` (fork, 2026-12-06). The actor's role is read from the
 * database, as for marking lists official; the owner's other rights (name, titles, visibility) are untouched.
 */
@Service
class SetOfficialCategoryHandler(
    private val customListRepository: CustomListRepository,
    private val officialLists: OfficialListRepository,
    private val userRepository: UserRepository,
) {
    @Transactional
    fun handle(command: SetOfficialCategory): Either<SetOfficialCategoryError, OfficialCategoryChange> = either {
        val actor = userRepository.findById(command.actorId)
        ensure(actor != null && actor.role.isAdminLike) { SetOfficialCategoryError.NotAdmin }
        val list = customListRepository.findById(command.listId) ?: raise(SetOfficialCategoryError.ListNotFound)
        ensure(officialLists.setCategory(command.listId, command.category)) { SetOfficialCategoryError.NotOfficial }
        OfficialCategoryChange(command.listId, effectiveCategory(command.category, list.name.value), picked = command.category != null)
    }
}
