package org.ratelog.customlist.additem

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.ListName
import org.ratelog.customlist.CustomList
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.user.User

class AddToListHandlerTest {

    private lateinit var customListRepository: InMemoryCustomListRepository
    private lateinit var handler: AddToListHandler

    @BeforeEach
    fun setUp() {
        customListRepository = InMemoryCustomListRepository()
        handler = AddToListHandler(customListRepository)
    }

    @Test
    fun `should add item to list successfully`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("My List"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val command = AddToListCommand(
            listId = list.id!!,
            userId = User.Id(1),
            mediaId = 550L,
            mediaType = "movie"
        )

        val result = handler.handle(command)

        assertTrue(result.isRight())
        val updatedList = customListRepository.findById(list.id)!!
        assertEquals(1, updatedList.items.size)
        assertEquals(550L, updatedList.items[0].mediaId)
    }

    @Test
    fun `should return ListNotFound when list does not exist`() {
        val command = AddToListCommand(
            listId = CustomList.Id(999),
            userId = User.Id(1),
            mediaId = 550L,
            mediaType = "movie"
        )

        val result = handler.handle(command)

        assertTrue(result.isLeft())
        assertEquals(AddToListError.ListNotFound, result.fold({ it }, { fail("Should not return success") }))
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

        val command = AddToListCommand(
            listId = list.id!!,
            userId = User.Id(2),
            mediaId = 550L,
            mediaType = "movie"
        )

        val result = handler.handle(command)

        assertTrue(result.isLeft())
        assertEquals(AddToListError.NotOwner, result.fold({ it }, { fail("Should not return success") }))
    }

    @Test
    fun `should return ItemAlreadyInList when item already exists`() {
        val list = customListRepository.save(
            CustomList(
                id = null,
                userId = User.Id(1),
                name = ListName("My List"),
                isPublic = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )

        val command1 = AddToListCommand(
            listId = list.id!!,
            userId = User.Id(1),
            mediaId = 550L,
            mediaType = "movie"
        )
        handler.handle(command1)

        val command2 = AddToListCommand(
            listId = list.id,
            userId = User.Id(1),
            mediaId = 550L,
            mediaType = "movie"
        )

        val result = handler.handle(command2)

        assertTrue(result.isLeft())
        assertEquals(AddToListError.ItemAlreadyInList, result.fold({ it }, { fail("Should not return success") }))
    }

    @Test
    fun `a list holds at most 1,000 titles`() {
        // Fork (2026-12-06): the cap keeps every list page quick.
        val list = customListRepository.save(CustomList(id = null, userId = User.Id(1), name = ListName("Big"), isPublic = false, createdAtEpochMs = 0L))
        (1..AddToListHandler.MAX_ITEMS).forEach { id ->
            assertTrue(handler.handle(AddToListCommand(list.id!!, User.Id(1), id.toLong(), "movie")).isRight())
        }

        val result = handler.handle(AddToListCommand(list.id!!, User.Id(1), 5000L, "movie"))

        assertEquals(AddToListError.ListFull, result.leftOrNull())
        assertEquals(AddToListHandler.MAX_ITEMS, customListRepository.findById(list.id!!)!!.items.size)
        assertEquals(AddToListError.ItemAlreadyInList, handler.handle(AddToListCommand(list.id!!, User.Id(1), 7L, "movie")).leftOrNull(),
            "a title already in it still says so")
    }
}
