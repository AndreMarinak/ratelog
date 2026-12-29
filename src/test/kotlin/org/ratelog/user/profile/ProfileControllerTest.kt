package org.ratelog.user.profile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.ratelog.feed.FeedRepository
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.springframework.ui.ExtendedModelMap
import java.nio.file.Files
import java.nio.file.Path

/** Bug sweep 2026-12-28: every profile page carried the owner's email (in the hidden edit form) for any signed-in viewer. */
class ProfileControllerTest {

    private lateinit var users: InMemoryUserRepository
    private lateinit var controller: ProfileController
    private lateinit var me: User
    private lateinit var friend: User

    @BeforeEach
    fun setUp() {
        users = InMemoryUserRepository()
        val feed: FeedRepository = mock()
        controller = ProfileController(ProfileHandler(users, feed, InMemoryCustomListRepository()))
        me = users.save(UserFactory.aUser(username = "me", email = "me@example.com"))
        friend = users.save(UserFactory.aUser(username = "friend", email = "friend@example.com"))
    }

    @Test
    fun `someone else's profile never puts their email in the page`() {
        val model = ExtendedModelMap()

        val view = controller.profilePage(me, friend.id!!.value, 10, model)

        assertEquals("profile", view)
        assertFalse(model.containsAttribute("email"), "email must not reach another user's page: $model")
        assertFalse(model.values.any { it.toString().contains("friend@example.com") }, "$model")
    }

    @Test
    fun `your own profile still shows your email`() {
        val model = ExtendedModelMap()

        controller.profilePage(me, me.id!!.value, 10, model)

        assertEquals("me@example.com", model.getAttribute("email"))
    }

    @Test
    fun `the edit-profile form is only included on your own profile`() {
        val template = Files.readString(Path.of("src/main/resources/templates/profile.html"))
        val include = template.lines().single { "editUserModal('/edit-profile'" in it }

        assertTrue("th:if=\"\${isLoggedUser}\"" in include, include)
    }
}
