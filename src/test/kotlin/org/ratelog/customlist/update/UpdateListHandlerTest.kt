package org.ratelog.customlist.update

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.ListName
import org.ratelog.customlist.CustomList
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryOfficialListRepository
import org.ratelog.user.User

class UpdateListHandlerTest {

    private lateinit var customListRepository: InMemoryCustomListRepository
    private lateinit var handler: UpdateListHandler
    private lateinit var officialLists: InMemoryOfficialListRepository

    @BeforeEach
    fun setUp() {
        customListRepository = InMemoryCustomListRepository()
        officialLists = InMemoryOfficialListRepository(customListRepository)
        handler = UpdateListHandler(customListRepository, officialLists)
    }

    @Test
    fun `should update list successfully`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("Original Name"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val command = UpdateListCommand(
            listId = list.id!!,
            userId = User.Id(1),
            name = "Updated Name",
            isPublic = true
        )

        val result = handler.handle(command)

        assertTrue(result.isRight())
        val updatedList = customListRepository.findById(list.id!!)!!
        assertEquals("Updated Name", updatedList.name.value)
        assertTrue(updatedList.isPublic)
    }

    @Test
    fun `should return ListNotFound when list does not exist`() {
        val command = UpdateListCommand(
            listId = CustomList.Id(999),
            userId = User.Id(1),
            name = "Updated Name",
            isPublic = false
        )

        val result = handler.handle(command)

        assertTrue(result.isLeft())
        assertEquals(UpdateListError.ListNotFound, result.fold({ it }, { fail("Should not return success") }))
    }

    @Test
    fun `should return NotOwner when user is not the owner`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("My List"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val command = UpdateListCommand(
            listId = list.id!!,
            userId = User.Id(2),
            name = "Updated Name",
            isPublic = false
        )

        val result = handler.handle(command)

        assertTrue(result.isLeft())
        assertEquals(UpdateListError.NotOwner, result.fold({ it }, { fail("Should not return success") }))
    }

    @Test
    fun `should return InvalidListName when name is empty`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("My List"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val command = UpdateListCommand(
            listId = list.id!!,
            userId = User.Id(1),
            name = "",
            isPublic = false
        )

        val result = handler.handle(command)

        assertTrue(result.isLeft())
        assertEquals(UpdateListError.InvalidListName, result.fold({ it }, { fail("Should not return success") }))
    }

    // --- Fork (2026-12-07): official lists keep their name unless an admin renames them ---

    private fun officialList(owner: Long = 1, name: String = "Best Heist Films", isPublic: Boolean = true): CustomList {
        val list = customListRepository.save(CustomList(null, User.Id(owner), ListName(name), isPublic, System.currentTimeMillis()))
        officialLists.mark(list.id!!, System.currentTimeMillis())
        return list
    }

    private fun nameOf(list: CustomList) = customListRepository.findById(list.id!!)!!.name.value

    @Test
    fun `the owner can't rename an official list, but can still change its visibility`() {
        val list = officialList()

        val renamed = handler.handle(UpdateListCommand(list.id!!, User.Id(1), "Spam", isPublic = true))
        assertEquals(UpdateListError.OfficialNameLocked, renamed.leftOrNull())
        assertEquals("Best Heist Films", nameOf(list))

        assertTrue(handler.handle(UpdateListCommand(list.id!!, User.Id(1), "Best Heist Films", isPublic = false)).isRight())
        assertFalse(customListRepository.findById(list.id!!)!!.isPublic)
    }

    @Test
    fun `an admin renames an official list, its own or someone else's public one, and nothing else`() {
        val list = officialList(owner = 1)

        assertTrue(handler.handle(UpdateListCommand(list.id!!, User.Id(99), "Best Heist Movies", isPublic = true, isAdmin = true)).isRight())
        assertEquals("Best Heist Movies", nameOf(list))

        val hide = handler.handle(UpdateListCommand(list.id!!, User.Id(99), "Best Heist Movies", isPublic = false, isAdmin = true))
        assertEquals(UpdateListError.NotOwner, hide.leftOrNull(), "visibility stays the owner's")

        val own = officialList(owner = 99, name = "Admin list")
        assertTrue(handler.handle(UpdateListCommand(own.id!!, User.Id(99), "Admin list 2", isPublic = true, isAdmin = true)).isRight())
    }

    @Test
    fun `an admin can't rename someone else's ordinary or hidden official list, and other users never can`() {
        val ordinary = customListRepository.save(CustomList(null, User.Id(1), ListName("Mine"), true, 0L))
        val hidden = officialList(owner = 1, isPublic = false)
        val shown = officialList(owner = 1, name = "Shown")

        assertEquals(UpdateListError.NotOwner, handler.handle(UpdateListCommand(ordinary.id!!, User.Id(99), "X", true, isAdmin = true)).leftOrNull())
        assertEquals(UpdateListError.NotOwner, handler.handle(UpdateListCommand(hidden.id!!, User.Id(99), "X", false, isAdmin = true)).leftOrNull())
        assertEquals(UpdateListError.NotOwner, handler.handle(UpdateListCommand(shown.id!!, User.Id(2), "X", true)).leftOrNull())
    }

    @Test
    fun `un-marking lifts the lock`() {
        val list = officialList()
        officialLists.unmark(list.id!!)

        assertTrue(handler.handle(UpdateListCommand(list.id!!, User.Id(1), "Renamed", isPublic = true)).isRight())
        assertEquals("Renamed", nameOf(list))
    }
}
