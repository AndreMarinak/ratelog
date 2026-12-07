package org.ratelog.user.edit

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.Email
import org.ratelog.Password
import org.ratelog.Role
import org.ratelog.Username
import org.ratelog.apitoken.ApiToken
import org.ratelog.test.FakePasswordEncoder
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User

class EditUserHandlerTest {

    private lateinit var userRepository: InMemoryUserRepository
    private lateinit var passwordEncoder: FakePasswordEncoder
    private lateinit var handler: EditUserHandler
    private val apiTokens = InMemoryApiTokenRepository()

    private fun tokenOf(user: User, name: String = "t") =
        apiTokens.save(ApiToken(null, user.id!!, name, "hash-$name-${user.id!!.value}", "rl_abc", 0L, null))

    @BeforeEach
    fun setUp() {
        userRepository = InMemoryUserRepository()
        passwordEncoder = FakePasswordEncoder()
        handler = EditUserHandler(userRepository, passwordEncoder, apiTokens)
    }

    private fun command(
        current: User,
        target: User,
        username: Username = target.username,
        email: Email = target.email,
        currentPassword: Password? = null,
        newPassword: Password? = null,
        role: Role? = null,
    ) = EditUserCommand(
        currentUser = current,
        targetUserId = target.id!!,
        newUsername = username,
        newEmail = email,
        currentPassword = currentPassword,
        newPassword = newPassword,
        newRole = role,
    )

    @Test
    fun `given a user editing themselves with the right current password then data is updated`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "normal", email = "old@example.com"))

        // When
        val result = handler.handle(
            command(user, user, username = Username("renamed"), email = Email("new@example.com"), currentPassword = Password("password"))
        )

        // Then
        assertTrue(result.isRight())
        val persisted = userRepository.findById(user.id!!)!!
        assertEquals(Username("renamed"), persisted.username)
        assertEquals(Email("new@example.com"), persisted.email)
    }

    @Test
    fun `given a user editing themselves with the right current password then the new password is applied`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "normal"))

        // When
        val result = handler.handle(
            command(user, user, currentPassword = Password("password"), newPassword = Password("NewPass1!"))
        )

        // Then
        assertTrue(result.isRight())
        assertEquals("encoded_NewPass1!", userRepository.findById(user.id!!)!!.passwordHash)
    }

    @Test
    fun `given a user editing themselves with a wrong current password then returns InvalidCurrentPassword`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "normal"))

        // When
        val result = handler.handle(command(user, user, currentPassword = Password("wrongpassword")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.InvalidCurrentPassword, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a user editing themselves without current password then returns MissingCurrentPassword`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "normal"))

        // When
        val result = handler.handle(command(user, user, newPassword = Password("NewPass1!")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.MissingCurrentPassword, result.fold({ it }, { Unit }))
        assertEquals("encoded_password", userRepository.findById(user.id!!)!!.passwordHash)
    }

    @Test
    fun `given a user editing another user then returns Forbidden`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "normal"))
        val victim = userRepository.save(UserFactory.aUser(username = "victim"))

        // When
        val result = handler.handle(command(user, victim, currentPassword = Password("password")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.Forbidden, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a user editing themselves with a role change then returns CannotChangeRole`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "normal"))

        // When
        val result = handler.handle(
            command(user, user, currentPassword = Password("password"), role = Role.ADMIN)
        )

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.CannotChangeRole, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given an admin editing a user with the right current password then data is updated`() {
        // Given
        val admin = userRepository.save(UserFactory.aUser(username = "admin1", role = Role.ADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim", email = "old@example.com"))

        // When
        val result = handler.handle(
            command(admin, target, email = Email("new@example.com"), currentPassword = Password("password"))
        )

        // Then
        assertTrue(result.isRight())
        assertEquals(Email("new@example.com"), userRepository.findById(target.id!!)!!.email)
    }

    @Test
    fun `given an admin editing a user without current password then returns MissingCurrentPassword`() {
        // Given
        val admin = userRepository.save(UserFactory.aUser(username = "admin1", role = Role.ADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim"))

        // When
        val result = handler.handle(command(admin, target, newPassword = Password("NewPass1!")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.MissingCurrentPassword, result.fold({ it }, { Unit }))
        assertEquals("encoded_password", userRepository.findById(target.id!!)!!.passwordHash)
    }

    @Test
    fun `given an admin editing another admin then returns CannotEditAdmin`() {
        // Given
        val admin = userRepository.save(UserFactory.aUser(username = "admin1", role = Role.ADMIN))
        val otherAdmin = userRepository.save(UserFactory.aUser(username = "admin2", role = Role.ADMIN))

        // When
        val result = handler.handle(command(admin, otherAdmin, currentPassword = Password("password")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.CannotEditAdmin, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given an admin editing themselves then data is updated`() {
        // Given
        val admin = userRepository.save(UserFactory.aUser(username = "admin1", email = "old@example.com", role = Role.ADMIN))

        // When
        val result = handler.handle(
            command(admin, admin, email = Email("new@example.com"), currentPassword = Password("password"))
        )

        // Then
        assertTrue(result.isRight())
        assertEquals(Email("new@example.com"), userRepository.findById(admin.id!!)!!.email)
    }

    @Test
    fun `given a superadmin editing a user without current password then data is updated and role is preserved`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim", email = "old@example.com"))

        // When
        val result = handler.handle(
            command(superadmin, target, email = Email("new@example.com"), newPassword = Password("NewPass1!"))
        )

        // Then
        assertTrue(result.isRight())
        val persisted = userRepository.findById(target.id!!)!!
        assertEquals(Email("new@example.com"), persisted.email)
        assertEquals("encoded_NewPass1!", persisted.passwordHash)
        assertEquals(Role.USER, persisted.role)
    }

    @Test
    fun `given a superadmin editing themselves without current password then returns MissingCurrentPassword and nothing changes`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", email = "old@example.com", role = Role.SUPERADMIN))

        // When
        val result = handler.handle(
            command(superadmin, superadmin, email = Email("new@example.com"), newPassword = Password("NewPass1!"))
        )

        // Then
        assertEquals(EditUserHandlerError.MissingCurrentPassword, result.fold({ it }, { Unit }))
        val persisted = userRepository.findById(superadmin.id!!)!!
        assertEquals(Email("old@example.com"), persisted.email)
        assertEquals("encoded_password", persisted.passwordHash)
    }

    @Test
    fun `given a superadmin editing themselves with a wrong current password then returns InvalidCurrentPassword`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))

        // When
        val result = handler.handle(command(superadmin, superadmin, currentPassword = Password("wrong"), newPassword = Password("NewPass1!")))

        // Then
        assertEquals(EditUserHandlerError.InvalidCurrentPassword, result.fold({ it }, { Unit }))
        assertEquals("encoded_password", userRepository.findById(superadmin.id!!)!!.passwordHash)
    }

    @Test
    fun `given a superadmin editing another user without a current password then data is updated`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim"))

        // When
        val result = handler.handle(command(superadmin, target, newPassword = Password("NewPass1!")))

        // Then
        assertTrue(result.isRight())
        assertEquals("encoded_NewPass1!", userRepository.findById(target.id!!)!!.passwordHash)
    }

    @Test
    fun `given a superadmin editing themselves with the current password then data is updated and role is preserved`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", email = "old@example.com", role = Role.SUPERADMIN))

        // When
        val result = handler.handle(
            command(superadmin, superadmin, email = Email("new@example.com"), currentPassword = Password("password"), newPassword = Password("NewPass1!"))
        )

        // Then
        assertTrue(result.isRight())
        val persisted = userRepository.findById(superadmin.id!!)!!
        assertEquals(Email("new@example.com"), persisted.email)
        assertEquals("encoded_NewPass1!", persisted.passwordHash)
        assertEquals(Role.SUPERADMIN, persisted.role)
    }

    @Test
    fun `given a superadmin editing a user with a wrong current password then returns InvalidCurrentPassword`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim"))

        // When
        val result = handler.handle(command(superadmin, target, currentPassword = Password("wrongpassword")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.InvalidCurrentPassword, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a superadmin promoting a user to admin then target role becomes admin`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim"))

        // When
        val result = handler.handle(command(superadmin, target, role = Role.ADMIN))

        // Then
        assertTrue(result.isRight())
        assertEquals(Role.ADMIN, userRepository.findById(target.id!!)!!.role)
    }

    @Test
    fun `given a superadmin demoting an admin then target role becomes user`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim", role = Role.ADMIN))

        // When
        val result = handler.handle(command(superadmin, target, role = Role.USER))

        // Then
        assertTrue(result.isRight())
        assertEquals(Role.USER, userRepository.findById(target.id!!)!!.role)
    }

    @Test
    fun `given a superadmin promoting to superadmin then returns CannotPromoteToSuperadmin`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "victim"))

        // When
        val result = handler.handle(command(superadmin, target, role = Role.SUPERADMIN))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.CannotPromoteToSuperadmin, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a superadmin changing another superadmin role then returns CannotChangeSuperadminRole`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))
        val otherSuperadmin = userRepository.save(UserFactory.aUser(username = "root2", role = Role.SUPERADMIN))

        // When
        val result = handler.handle(command(superadmin, otherSuperadmin, role = Role.USER))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.CannotChangeSuperadminRole, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a superadmin demoting themselves then returns CannotChangeSuperadminRole`() {
        // Given
        val superadmin = userRepository.save(UserFactory.aUser(username = "root", role = Role.SUPERADMIN))

        // When
        val result = handler.handle(command(superadmin, superadmin, currentPassword = Password("password"), role = Role.ADMIN))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.CannotChangeSuperadminRole, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a username taken by another user then returns UsernameAlreadyExists`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "user1"))
        userRepository.save(UserFactory.aUser(username = "taken"))

        // When
        val result = handler.handle(
            command(user, user, username = Username("taken"), currentPassword = Password("password"))
        )

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.UsernameAlreadyExists, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given an email taken by another user then returns EmailAlreadyExists`() {
        // Given
        val user = userRepository.save(UserFactory.aUser(username = "user1"))
        userRepository.save(UserFactory.aUser(username = "user2", email = "taken@example.com"))

        // When
        val result = handler.handle(
            command(user, user, email = Email("taken@example.com"), currentPassword = Password("password"))
        )

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.EmailAlreadyExists, result.fold({ it }, { Unit }))
    }

    @Test
    fun `given a non existing user then returns UserNotFound`() {
        // Given
        val admin = userRepository.save(UserFactory.aUser(username = "admin1", role = Role.ADMIN))
        val ghost = User(
            id = User.Id(9999),
            username = Username("ghost"),
            email = Email("ghost@example.com"),
            passwordHash = "encoded_password",
            createdAtEpochMs = 0,
            lang = org.ratelog.Lang.en,
            metadataLang = org.ratelog.Lang.en,
            role = Role.USER,
        )

        // When
        val result = handler.handle(command(admin, ghost, currentPassword = Password("password")))

        // Then
        assertTrue(result.isLeft())
        assertEquals(EditUserHandlerError.UserNotFound, result.fold({ it }, { Unit }))
    }

    @Test
    fun `renaming to another account's name in different case is refused, changing your own name's case is fine`() {
        // Fork (2026-12-06): usernames are unique ignoring case.
        val user = userRepository.save(UserFactory.aUser(username = "user1"))
        userRepository.save(UserFactory.aUser(username = "admin", email = "admin@example.com"))

        val clash = handler.handle(command(user, user, username = Username("ADMIN"), currentPassword = Password("password")))
        assertEquals(EditUserHandlerError.UsernameAlreadyExists, clash.fold({ it }, { Unit }))

        assertTrue(handler.handle(command(user, user, username = Username("User1"), currentPassword = Password("password"))).isRight())
    }

    // --- Fork (2026-12-07): a new password revokes the account's API tokens ---

    @Test
    fun `changing your own password revokes all your API tokens, and only yours`() {
        val user = userRepository.save(UserFactory.aUser(username = "owner1"))
        val other = userRepository.save(UserFactory.aUser(username = "other1"))
        tokenOf(user, "a"); tokenOf(user, "b"); tokenOf(other, "c")

        val result = handler.handle(command(user, user, currentPassword = Password("password"), newPassword = Password("NewPass1!")))

        assertEquals(2, result.getOrNull()!!.revokedApiTokens)
        assertTrue(apiTokens.findByUserId(user.id!!).isEmpty())
        assertEquals(1, apiTokens.findByUserId(other.id!!).size)
    }

    @Test
    fun `an admin or superadmin password reset revokes the target's API tokens`() {
        val superadmin = userRepository.save(UserFactory.aUser(username = "root2", role = Role.SUPERADMIN))
        val admin = userRepository.save(UserFactory.aUser(username = "admin2", role = Role.ADMIN))
        val target = userRepository.save(UserFactory.aUser(username = "target2"))
        tokenOf(target, "a")
        assertEquals(1, handler.handle(command(superadmin, target, newPassword = Password("NewPass1!"))).getOrNull()!!.revokedApiTokens)

        tokenOf(target, "b")
        val byAdmin = handler.handle(command(admin, target, currentPassword = Password("password"), newPassword = Password("NewPass2!")))
        assertEquals(1, byAdmin.getOrNull()!!.revokedApiTokens)
        assertTrue(apiTokens.findByUserId(target.id!!).isEmpty())
        assertTrue(apiTokens.findByUserId(admin.id!!).isEmpty() && apiTokens.findByUserId(superadmin.id!!).isEmpty())
    }

    @Test
    fun `an edit without a new password, or a refused one, keeps the tokens`() {
        val user = userRepository.save(UserFactory.aUser(username = "keeper"))
        tokenOf(user)

        val edited = handler.handle(command(user, user, email = Email("keep@example.com"), currentPassword = Password("password")))
        assertEquals(0, edited.getOrNull()!!.revokedApiTokens)
        handler.handle(command(user, user, currentPassword = Password("wrong"), newPassword = Password("NewPass1!")))

        assertEquals(1, apiTokens.findByUserId(user.id!!).size)
    }
}
