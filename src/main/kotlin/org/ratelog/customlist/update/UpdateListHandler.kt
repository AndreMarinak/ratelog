package org.ratelog.customlist.update

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.ListName
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListRepository
import org.ratelog.customlist.official.OfficialListRepository
import org.ratelog.user.User
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

sealed interface UpdateListError {
    data object ListNotFound : UpdateListError
    data object NotOwner : UpdateListError
    data object InvalidListName : UpdateListError
    /** Fork (2026-12-07): an official list keeps its name unless an admin renames it. */
    data object OfficialNameLocked : UpdateListError
}

data class UpdateListCommand(
    val listId: CustomList.Id,
    val userId: User.Id,
    val name: String,
    val isPublic: Boolean,
    /** Fork (2026-12-07): the caller is an ADMIN or SUPERADMIN (may rename official lists). */
    val isAdmin: Boolean = false,
)

@Service
class UpdateListHandler(
    private val customListRepository: CustomListRepository,
    private val officialLists: OfficialListRepository,
) {
    @Transactional
    fun handle(command: UpdateListCommand): Either<UpdateListError, Unit> = either {
        val list = customListRepository.findById(command.listId)
            ?: raise(UpdateListError.ListNotFound)

        // Fork (2026-12-07): once a list is official, only an admin renames it (its name is shown to every account);
        // un-marking it lifts the lock. An admin may rename someone else's public official list, and change nothing else.
        val official = officialLists.isOfficial(list.id!!)
        if (list.userId != command.userId) {
            ensure(command.isAdmin && official && list.isPublic && command.isPublic == list.isPublic) { UpdateListError.NotOwner }
        }

        val listName = ListName.parse(command.name).mapLeft { UpdateListError.InvalidListName }.bind()
        ensure(!official || command.isAdmin || listName.value == list.name.value) { UpdateListError.OfficialNameLocked }

        list.copy(
            name = listName,
            isPublic = command.isPublic
        ).let(customListRepository::save)
    }
}
