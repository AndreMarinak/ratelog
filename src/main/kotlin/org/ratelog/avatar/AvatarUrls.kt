package org.ratelog.avatar

/** The one place avatar URLs are built: `/avatar/{userId}?v=<version>` (a new picture gets a new URL). */
object AvatarUrls {
    fun of(userId: Long, version: String): String = "/avatar/$userId?v=$version"
}
