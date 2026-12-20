package org.ratelog.user.search

import arrow.core.getOrElse
import org.ratelog.Username
import org.ratelog.annotations.CurrentUser
import org.ratelog.avatar.AvatarRepository
import org.ratelog.avatar.AvatarUrls
import org.ratelog.user.User
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody

data class UserSearchResponse(
    val id: Long,
    val username: String,
    /** Fork (profile pictures, 2026-12-19): `/avatar/{id}?v=...`, or null (usersearch.js shows the initial). */
    val avatarUrl: String? = null,
)

@Controller
class UserSearchController(
    private val userSearchHandler: UserSearchHandler,
    private val avatars: AvatarRepository,
) {
    @GetMapping("/users/search")
    @ResponseBody
    fun searchUsersApi(
        @CurrentUser user: User,
        @RequestParam("q") query: String?
    ): List<UserSearchResponse> {
        if (query.isNullOrBlank()) return emptyList()

        val parsedUsername = Username.parse(query).getOrElse { return emptyList() }
        return UserSearchQuery(
            username = parsedUsername,
            followerId = user.id
        )
            .let(userSearchHandler::handle)
            .fold(
                { emptyList() },
                { found ->
                    val pictures = if (found.isEmpty()) emptyMap() else avatars.versions().associateBy { it.userId }
                    found.map { toResponse(it, pictures[it.id]?.let { v -> AvatarUrls.of(v.userId, v.version) }) }
                }
            )
    }
    
    private fun toResponse(result: UserSearchResult, avatarUrl: String?) = UserSearchResponse(
        id = result.id,
        username = result.username.value,
        avatarUrl = avatarUrl,
    )
}
