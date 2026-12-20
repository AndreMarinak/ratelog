package org.ratelog.avatar.web

import org.ratelog.avatar.AvatarRepository
import org.ratelog.avatar.AvatarUrls
import org.ratelog.avatar.AvatarVersion
import org.ratelog.user.AppUserDetails
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ModelAttribute

/**
 * Fork (profile pictures, 2026-12-19): avatar URLs for one page render, as the model attribute `avatars` (used by
 * `fragments/avatar.html` and the nav). The first call loads who has a picture (user id, username, version; never the
 * pictures) in one small query; a page that shows no avatar runs none. Lookup by id, or by username where a view only
 * has the name (the Community feed). No picture: `null`, and the template shows the initial (or the nav's icon).
 */
class AvatarLookup(private val load: () -> List<AvatarVersion>) {
    private val all: List<AvatarVersion> by lazy(LazyThreadSafetyMode.NONE) { load() }
    private val byId by lazy(LazyThreadSafetyMode.NONE) { all.associateBy { it.userId } }
    private val byName by lazy(LazyThreadSafetyMode.NONE) { all.associateBy { it.username } }

    /** The picture's URL for this user (by id, else by username), or null. */
    fun url(userId: Long?, username: String?): String? = find(userId, username)?.let { AvatarUrls.of(it.userId, it.version) }

    /** The user's id when known (for `data-avatar-user`, which the profile page's in-place update looks for). */
    fun idOf(userId: Long?, username: String?): Long? = userId ?: find(null, username)?.userId

    /** The signed-in user's id, or null (error pages, signed out). */
    fun myId(): Long? = (SecurityContextHolder.getContext().authentication?.principal as? AppUserDetails)?.id?.value

    /** The signed-in user's picture URL, or null. */
    fun mine(): String? = myId()?.let { url(it, null) }

    private fun find(userId: Long?, username: String?): AvatarVersion? =
        if (userId != null) byId[userId] else username?.let { byName[it] }
}

@ControllerAdvice
class AvatarsAdvice(private val avatars: AvatarRepository) {
    @ModelAttribute("avatars")
    fun avatars(): AvatarLookup = AvatarLookup(avatars::versions)
}
