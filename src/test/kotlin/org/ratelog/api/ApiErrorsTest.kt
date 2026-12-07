package org.ratelog.api

import com.fasterxml.jackson.core.JsonProcessingException
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.mock.http.MockHttpInputMessage
import org.springframework.web.bind.MissingServletRequestParameterException

/** Fork (2026-12-06): API errors answer fixed messages that name only the field, never framework text or class names. */
class ApiErrorsTest {
    private val handler = ApiExceptionHandler()

    private fun unreadable(json: String): ApiErrorBody {
        val cause = runCatching { jacksonObjectMapper().readValue<CreateListRequest>(json) }.exceptionOrNull() as JsonProcessingException
        return handler.handleUnreadable(HttpMessageNotReadableException("JSON parse error: " + cause.message, cause, MockHttpInputMessage(ByteArray(0)))).body!!
    }

    @Test
    fun `a wrong value names the field and nothing else`() {
        val body = unreadable("""{"name": "x", "items": [{"title": "a"}, {"title": {"nested": 1}}]}""")

        assertEquals("invalid_json", body.error)
        assertEquals("Invalid value for items[1].title", body.message)
        assertFalse(body.message.contains("org.ratelog") || body.message.contains("java."))
    }

    @Test
    fun `broken JSON gets a fixed message`() {
        assertEquals(ApiErrorBody("invalid_json", "Malformed JSON body"), unreadable("""{"name": """))
    }

    @Test
    fun `a missing parameter is named`() {
        assertEquals(ApiErrorBody("invalid_parameter", "Missing parameter q"), handler.handleMissing(MissingServletRequestParameterException("q", "String")).body)
    }
}
