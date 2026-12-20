package org.ratelog.api.avatar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.ratelog.api.ApiController
import org.ratelog.api.ApiException
import org.ratelog.api.media.TitleResolver
import org.ratelog.avatar.AvatarImages
import org.ratelog.avatar.AvatarTestImages
import org.ratelog.avatar.remove.RemoveAvatarHandler
import org.ratelog.avatar.upload.UploadAvatarHandler
import org.ratelog.person.TmdbPersonClient
import org.ratelog.test.InMemoryAvatarRepository
import org.ratelog.test.UserFactory
import org.springframework.http.HttpStatus

/** Profile pictures through the API (fork, 2026-12-19): PUT / GET / DELETE `/api/v1/me/avatar` and `avatarUrl` on `/me`. */
class ApiAvatarControllerTest {
    private val repo = InMemoryAvatarRepository()
    private val controller = ApiAvatarController(UploadAvatarHandler(repo), RemoveAvatarHandler(repo), repo)
    private val me = UserFactory.aUser(id = 5)
    private val api = ApiController(mock<TitleResolver>(), mock<TmdbPersonClient>(), repo)

    @Test
    fun `PUT stores the picture, GET returns it, me carries its URL, DELETE removes it`() {
        assertNull(api.me(me).avatarUrl)

        val saved = controller.put(me, AvatarTestImages.jpeg(AvatarTestImages.twoTone(1500, 1000)))

        assertEquals("/avatar/5?v=${saved.version}", saved.avatarUrl)
        assertEquals(AvatarImages.SIZE, saved.size)
        assertEquals(saved.avatarUrl, api.me(me).avatarUrl)
        val got = controller.get(me, null)
        assertEquals(HttpStatus.OK, got.statusCode)
        assertEquals(saved.bytes, got.body!!.size)

        assertEquals(HttpStatus.NO_CONTENT, controller.delete(me).statusCode)
        assertNull(api.me(me).avatarUrl)
        val missing = assertThrows(ApiException::class.java) { controller.get(me, null) }
        assertEquals(HttpStatus.NOT_FOUND, missing.status)
    }

    @Test
    fun `wrong types and huge pictures get the API's error codes`() {
        assertEquals("unsupported_image", assertThrows(ApiException::class.java) { controller.put(me, "GIF89a....".toByteArray()) }.code)
        assertEquals("invalid_image", assertThrows(ApiException::class.java) { controller.put(me, null) }.code)
        val huge = assertThrows(ApiException::class.java) { controller.put(me, AvatarTestImages.pngHeaderOnly(9000, 9000)) }
        assertEquals("image_too_large", huge.code)
        assertTrue(huge.message.contains("9000 x 9000"), huge.message)
        assertNull(repo.find(me.id!!))
    }
}
