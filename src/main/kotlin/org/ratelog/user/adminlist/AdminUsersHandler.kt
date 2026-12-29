package org.ratelog.user.adminlist

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import org.ratelog.user.User
import org.ratelog.user.UserRepository
import org.springframework.stereotype.Component

/** [text]: what was typed in the search box (blank: everyone); [page]: 1-based, anything out of range is clamped. */
data class AdminUsersQuery(
    val currentUser: User,
    val text: String?,
    val page: Int?,
)

/** One page of Admin > Users: [users] (newest first), how many match in all, and where this page sits. */
data class AdminUsersPage(
    val users: List<User>,
    val total: Long,
    val page: Int,
    val pageCount: Int,
    val text: String,
) {
    /** 1-based position of the first and last account shown ("21-40 of 57"); 0 when nothing matches. */
    val from: Long get() = if (users.isEmpty()) 0 else (page - 1L) * AdminUsersHandler.PAGE_SIZE + 1
    val to: Long get() = if (users.isEmpty()) 0 else from + users.size - 1
}

sealed interface AdminUsersError {
    data object Forbidden : AdminUsersError
}

/**
 * Fork (2026-12-28; user: "have user settings be under its own button users, with search bar and pagination for users"):
 * Admin > Users. Searches name and email (contains, any capitals) in the database and loads only the page shown
 * ([PAGE_SIZE] accounts, LIMIT/OFFSET) plus one count, never every account.
 */
@Component
class AdminUsersHandler(
    private val userRepository: UserRepository,
) {
    fun handle(query: AdminUsersQuery): Either<AdminUsersError, AdminUsersPage> = either {
        ensure(query.currentUser.role.isAdminLike) { AdminUsersError.Forbidden }
        val text = normalize(query.text)
        val total = userRepository.countMatching(text)
        val pageCount = maxOf(1L, (total + PAGE_SIZE - 1) / PAGE_SIZE).toInt()
        val page = (query.page ?: 1).coerceIn(1, pageCount)
        val users = if (total == 0L) emptyList()
        else userRepository.findPageMatching(text, PAGE_SIZE, (page - 1L) * PAGE_SIZE)
        AdminUsersPage(users, total, page, pageCount, text)
    }

    companion object {
        const val PAGE_SIZE = 20

        /** Longer than any username or email field; a longer paste is cut, not refused. */
        const val MAX_QUERY_LENGTH = 100

        fun normalize(text: String?): String = text?.trim()?.take(MAX_QUERY_LENGTH)?.trim().orEmpty()
    }
}
