package org.ratelog.api

import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.servlet.http.HttpServletRequest
import org.ratelog.security.ClientIpResolver
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** What the app saw of the caller's own request: the address the limits use and the raw values it came from. */
data class ConnectionDto(
    /** `ratelog.security.client-ip-strategy`: `forwarded-for`, `header` or `socket`. */
    val strategy: String,
    /** The address the login lock and the signed-out request limit count under. */
    val resolvedIp: String?,
    /** The TCP peer (behind a proxy: the proxy). */
    val socketAddress: String?,
    // Explicit names: Jackson would otherwise write "xrealIp" / "xforwardedFor".
    @get:JsonProperty("xRealIp") val xRealIp: String?,
    @get:JsonProperty("xForwardedFor") val xForwardedFor: String?,
)

/**
 * Fork (2026-12-06): `GET /api/v1/me/connection`, for checking once how the hosting proxy passes client addresses (see
 * docs/deploy-railway.md "Client address"). Token only, like the whole API, and it only ever describes the request it
 * answers.
 */
@RestController
@RequestMapping("/api/v1/me")
class ApiConnectionController(private val clientIp: ClientIpResolver) {
    @GetMapping("/connection")
    fun connection(request: HttpServletRequest) = ConnectionDto(
        strategy = clientIp.strategyName,
        resolvedIp = clientIp.resolve(request),
        socketAddress = clientIp.socketAddress(request),
        xRealIp = clientIp.realIp(request),
        xForwardedFor = clientIp.forwardedFor(request),
    )
}
