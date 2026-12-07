package org.ratelog.api

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import jakarta.servlet.Filter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.ratelog.apitoken.ApiToken
import org.ratelog.apitoken.ApiTokens
import org.ratelog.security.ClientIpConfig
import org.ratelog.security.RateLimitConfig
import org.ratelog.test.InMemoryApiTokenRepository
import org.ratelog.test.InMemoryUserRepository
import org.ratelog.test.UserFactory
import org.ratelog.user.User
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc

/**
 * Fork (2026-12-06): the real API chain (ApiSecurityConfig): the request limit counts per account, whichever of its
 * tokens is used, and `GET /api/v1/me/connection` shows the caller what address the app resolved and from what.
 */
@SpringJUnitWebConfig(ApiLimitsIntegrationTest.Config::class)
@TestPropertySource(properties = ["ratelog.rate-limit.writes-per-minute=2", "ratelog.rate-limit.write-burst=0", "ratelog.security.client-ip-strategy=forwarded-for"])
class ApiLimitsIntegrationTest {

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(ApiSecurityConfig::class, RateLimitConfig::class, ClientIpConfig::class, ApiConnectionController::class)
    class Config {
        @Bean fun userRepository(): InMemoryUserRepository = InMemoryUserRepository()
        @Bean fun apiTokenRepository(): InMemoryApiTokenRepository = InMemoryApiTokenRepository()
        @Bean fun messageSource() = ResourceBundleMessageSource().apply { setBasenames("messages"); setDefaultEncoding("UTF-8") }
        @Bean fun stub() = Stub()
    }

    @RestController
    class Stub {
        @PostMapping("/api/v1/stub") fun write() = mapOf("ok" to true)
        @PostMapping("/api/v1/echo") fun echo(@RequestBody body: Map<String, String>) = mapOf("length" to (body["name"]?.length ?: 0))
    }

    @Autowired lateinit var context: WebApplicationContext
    @Autowired lateinit var users: InMemoryUserRepository
    @Autowired lateinit var tokens: InMemoryApiTokenRepository
    private lateinit var mvc: MockMvc

    @BeforeEach
    fun setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
            .addFilters<DefaultMockMvcBuilder>(context.getBean("springSecurityFilterChain", Filter::class.java))
            .build()
    }

    private var counter = 0

    private fun anAccount(): User = users.save(UserFactory.aUser(username = "api${System.nanoTime() % 1_000_000}x${counter++}"))

    private fun tokenFor(user: User): String = ApiTokens.generate().also { raw ->
        tokens.save(ApiToken(null, user.id!!, "t", ApiTokens.hash(raw), raw.take(8), 0L, System.currentTimeMillis()))
    }

    private fun MockHttpServletRequestBuilder.token(raw: String) = header("Authorization", "Bearer $raw")

    @Test
    fun `a JSON body over 1 MB gets 413 body_too_large, one under it is read`() {
        val raw = tokenFor(anAccount())
        val big = mvc.perform(
            post("/api/v1/echo").token(raw).contentType("application/json").content("{\"name\":\"" + "a".repeat(1_100_000) + "\"}")
        ).andReturn().response
        assertEquals(413, big.status)
        val error = jacksonObjectMapper().readValue<Map<String, String>>(big.contentAsString)
        assertEquals("body_too_large", error["error"])
        assertEquals("Request body is larger than 1 MB", error["message"])

        val fine = mvc.perform(
            post("/api/v1/echo").token(tokenFor(anAccount())).contentType("application/json").content("{\"name\":\"" + "a".repeat(900_000) + "\"}")
        ).andReturn().response
        assertEquals(200, fine.status)
        assertEquals("{\"length\":900000}", fine.contentAsString)
    }

    @Test
    fun `an account's tokens share one request bucket`() {
        val account = anAccount()
        val first = tokenFor(account)
        val second = tokenFor(account)

        assertEquals(200, mvc.perform(post("/api/v1/stub").token(first)).andReturn().response.status)
        assertEquals(200, mvc.perform(post("/api/v1/stub").token(second)).andReturn().response.status)
        val over = mvc.perform(post("/api/v1/stub").token(tokenFor(account))).andReturn().response
        assertEquals(429, over.status, "a third token brings no fresh bucket")
        assertEquals("rate_limited", jacksonObjectMapper().readValue<Map<String, String>>(over.contentAsString)["error"])

        assertEquals(200, mvc.perform(post("/api/v1/stub").token(tokenFor(anAccount()))).andReturn().response.status, "other accounts are unaffected")
    }

    @Test
    fun `the connection check shows the caller's own addresses, and needs a token`() {
        val raw = tokenFor(anAccount())

        val response = mvc.perform(
            get("/api/v1/me/connection").token(raw)
                .header("X-Real-IP", "192.0.2.1")
                .header("X-Forwarded-For", "192.0.2.2, 203.0.113.50")
        ).andReturn().response

        assertEquals(200, response.status)
        val body = jacksonObjectMapper().readValue<Map<String, String?>>(response.contentAsString)
        assertEquals("forwarded-for", body["strategy"])
        assertEquals("203.0.113.50", body["resolvedIp"], "the right-most entry, the one a proxy appends")
        assertEquals("127.0.0.1", body["socketAddress"])
        assertEquals("192.0.2.1", body["xRealIp"])
        assertEquals("192.0.2.2, 203.0.113.50", body["xForwardedFor"])

        assertEquals(401, mvc.perform(get("/api/v1/me/connection")).andReturn().response.status)
    }
}
