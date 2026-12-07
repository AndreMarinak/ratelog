package org.ratelog.user.login

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.ratelog.security.ClientIpResolver
import org.ratelog.security.LoginThrottle
import org.ratelog.security.ThrottlingFailureHandler
import org.ratelog.security.ThrottlingSuccessHandler
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.ui.ExtendedModelMap

/** After signing in from a shared list's "Log in", back to that list (same-app paths only). */
class LoginNextTest {

    @Test
    fun `only a path inside the app is kept`() {
        assertEquals("/list/12", LoginNext.safe("/list/12"))
        assertEquals("/lists/official?category=series", LoginNext.safe("/lists/official?category=series"))
        // From a full URL only the path is kept, so it can never leave the site.
        assertEquals("/list/12", LoginNext.safe("https://evil.example/list/12"))
        assertEquals("/x", LoginNext.safe("//evil.example/x"))

        listOf(null, "", "list/12", "/\\evil.example", "/login", "/login?error=true", "/login/process", "/logout", "/" + "a".repeat(600), "/list/1\r\nLocation: https://evil.example")
            .forEach { assertNull(LoginNext.safe(it), "refused: $it") }
    }

    @Test
    fun `the login link carries the page, encoded`() {
        assertEquals("/login?next=%2Flist%2F12", LoginNext.loginHref("/list/12"))
        assertEquals("/login?next=%2Flists%2Fofficial%3Fcategory%3Dseries", LoginNext.loginHref("/lists/official?category=series"))
        assertEquals("/login", LoginNext.loginHref("/logout"))
        assertEquals("/login", LoginNext.loginHref(null))
    }

    @Test
    fun `the login page hands a safe next to its form`() {
        val model = ExtendedModelMap()
        assertEquals("login", LoginController().loginPage("/list/12", model))
        assertEquals("/list/12", model["loginNext"])

        val refused = ExtendedModelMap()
        LoginController().loginPage("/logout", refused)
        assertNull(refused["loginNext"])
    }

    private fun signIn(next: String?): MockHttpServletResponse {
        val request = MockHttpServletRequest("POST", "/login/process").apply {
            addParameter("username", "andre")
            next?.let { addParameter(LoginNext.PARAMETER, it) }
        }
        return MockHttpServletResponse().also {
            ThrottlingSuccessHandler(LoginThrottle(), "/").onAuthenticationSuccess(request, it, TestingAuthenticationToken("andre", null))
        }
    }

    @Test
    fun `signing in goes back to the shared list, or home as before`() {
        assertEquals("/list/12", signIn("/list/12").redirectedUrl)
        assertEquals("/", signIn(null).redirectedUrl)
        assertEquals("/list/12", signIn("https://evil.example/list/12").redirectedUrl)
        assertEquals("/", signIn("/logout").redirectedUrl)
    }

    @Test
    fun `a wrong password keeps the page to go back to, a lock doesn't`() {
        val throttle = LoginThrottle()
        val handler = ThrottlingFailureHandler(throttle, ClientIpResolver(ClientIpResolver.Strategy.HEADER, "X-Real-IP"), "/login?error=true", "/login?error=locked")
        fun fail(next: String?, user: String = "andre"): String? {
            val request = MockHttpServletRequest("POST", "/login/process").apply {
                addParameter("username", user)
                addHeader("X-Real-IP", "203.0.113.9")
                next?.let { addParameter(LoginNext.PARAMETER, it) }
            }
            val response = MockHttpServletResponse()
            handler.onAuthenticationFailure(request, response, BadCredentialsException("bad"))
            return response.redirectedUrl
        }

        assertEquals("/login?error=true&next=%2Flist%2F12", fail("/list/12"))
        assertEquals("/login?error=true", fail(null))
        assertEquals("/login?error=true", fail("/logout"))
        repeat(LoginThrottle.MAX_FAILURES_PER_USERNAME) { fail("/list/12", user = "locked") }
        assertEquals("/login?error=locked", fail("/list/12", user = "locked"))
    }
}
