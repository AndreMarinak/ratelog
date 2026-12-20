package org.ratelog.avatar.upload

import arrow.core.Either
import org.ratelog.avatar.AvatarImageError
import org.ratelog.avatar.AvatarImages
import org.ratelog.avatar.AvatarRepository
import org.ratelog.avatar.AvatarUrls
import org.ratelog.user.User
import org.springframework.stereotype.Service

class UploadAvatar(val userId: User.Id, val bytes: ByteArray)

/** The saved picture: its URL and how big the stored file is. */
data class UploadedAvatar(val url: String, val version: String, val storedBytes: Int)

/**
 * Fork (profile pictures, 2026-12-19): your own picture only (the user comes from the session or the API token, never
 * from the request). Processes the upload ([AvatarImages]: type by bytes, size from the header, centred square, 256 px
 * JPEG without EXIF) and replaces any earlier picture.
 */
@Service
class UploadAvatarHandler(private val avatars: AvatarRepository) {
    fun handle(command: UploadAvatar): Either<AvatarImageError, UploadedAvatar> =
        AvatarImages.process(command.bytes).map { image ->
            avatars.save(command.userId, image)
            UploadedAvatar(AvatarUrls.of(command.userId.value, image.version), image.version, image.bytes.size)
        }
}
