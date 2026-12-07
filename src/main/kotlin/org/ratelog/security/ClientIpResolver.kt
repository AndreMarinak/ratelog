package org.ratelog.security

import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.net.Inet6Address
import java.net.InetAddress

/**
 * The client address for the login lock and the signed-out request limit.
 *
 * Fork (2026-12-06): a header a client can send is never trusted blindly. The strategy is a setting
 * (`ratelog.security.client-ip-strategy`, env `RATELOG_CLIENT_IP_STRATEGY`), because what Railway's edge does with
 * client-sent headers isn't documented; `GET /api/v1/me/connection` shows what the app sees, to pick one:
 * - [Strategy.FORWARDED_FOR] (default): the right-most `X-Forwarded-For` entry that isn't a private, loopback or
 *   link-local address. A proxy appends the address it saw on the right, so whatever a client sent stays on the left
 *   and is never used. No usable entry: the socket address.
 * - [Strategy.HEADER]: the first value of [header] (`X-Real-IP`), else the socket address. Only safe when the proxy
 *   always replaces that header.
 * - [Strategy.SOCKET]: the socket address only (behind a proxy, that is the proxy's).
 *
 * The socket address and `X-Forwarded-For` are read as they arrived: [TrustedForwardedHeaderFilter] keeps them in request
 * attributes, since Spring's forwarded-header handling replaces the remote address with the left-most entry.
 */
class ClientIpResolver(
    private val strategy: Strategy = Strategy.FORWARDED_FOR,
    private val header: String = DEFAULT_HEADER,
) {
    enum class Strategy { FORWARDED_FOR, HEADER, SOCKET;
        companion object {
            fun parse(value: String): Strategy =
                entries.firstOrNull { it.name.replace("_", "-").equals(value.trim(), ignoreCase = true) || it.name.equals(value.trim(), ignoreCase = true) }
                    ?: throw IllegalArgumentException("ratelog.security.client-ip-strategy must be forwarded-for, header or socket")
        }
    }

    fun resolve(request: HttpServletRequest): String? = when (strategy) {
        Strategy.SOCKET -> socketAddress(request)
        Strategy.HEADER -> headerValue(request) ?: socketAddress(request)
        Strategy.FORWARDED_FOR -> fromForwardedFor(request) ?: socketAddress(request)
    }

    val strategyName: String get() = strategy.name.lowercase().replace('_', '-')

    fun socketAddress(request: HttpServletRequest): String? = request.getAttribute(SOCKET_ADDRESS_ATTRIBUTE) as? String ?: request.remoteAddr

    /** `X-Forwarded-For` as the request arrived (every header line, in order). */
    fun forwardedFor(request: HttpServletRequest): String? =
        (request.getAttribute(FORWARDED_FOR_ATTRIBUTE) as? String ?: joined(request, FORWARDED_FOR))?.takeIf { it.isNotBlank() }

    fun realIp(request: HttpServletRequest): String? = joined(request, DEFAULT_HEADER)

    private fun headerValue(request: HttpServletRequest): String? =
        header.takeIf { it.isNotBlank() }
            ?.let { request.getHeader(it) }
            ?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() }

    private fun fromForwardedFor(request: HttpServletRequest): String? {
        val entries = forwardedFor(request)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: return null
        return entries.lastOrNull { !isInternal(it) } ?: entries.firstOrNull()
    }

    private fun joined(request: HttpServletRequest, name: String): String? =
        request.getHeaders(name)?.toList()?.joinToString(", ")?.takeIf { it.isNotBlank() }

    companion object {
        const val DEFAULT_HEADER = "X-Real-IP"
        const val FORWARDED_FOR = "X-Forwarded-For"
        const val SOCKET_ADDRESS_ATTRIBUTE = "org.ratelog.security.socketAddress"
        const val FORWARDED_FOR_ATTRIBUTE = "org.ratelog.security.forwardedFor"
        private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

        /**
         * The key an address is counted under: IPv4 as is, IPv6 by its /64 network (one home or phone connection usually
         * holds a whole /64, so counting single IPv6 addresses would give one client billions of fresh keys).
         */
        fun groupKey(address: String): String {
            val literal = address.trim().removePrefix("[").substringBefore(']')
            if (':' !in literal || !literal.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == '.' || it == ':' }) return address.trim()
            val ip = runCatching { InetAddress.getByName(literal) }.getOrNull() as? Inet6Address ?: return address.trim()
            val bytes = ip.address
            return (0 until 8 step 2).joinToString(":") { i -> Integer.toHexString(((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)) } + "::/64"
        }

        /** A proxy hop rather than a client: private (incl. 100.64/10 shared), loopback, link-local or unique-local. */
        fun isInternal(address: String): Boolean {
            val literal = address.removePrefix("[").substringBefore(']').let { if (it.count { c -> c == ':' } == 1) it.substringBefore(':') else it }
            // Literals only (never a DNS lookup): dotted IPv4, or hex groups with colons.
            val isV4 = IPV4.matches(literal)
            val isV6 = ':' in literal && literal.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == '.' || it == ':' }
            if (!isV4 && !isV6) return false
            val ip = runCatching { InetAddress.getByName(literal) }.getOrNull() ?: return false
            if (ip.isSiteLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress || ip.isAnyLocalAddress) return true
            val bytes = ip.address
            return when (bytes.size) {
                4 -> bytes[0].toInt() == 100 && (bytes[1].toInt() and 0xC0) == 64
                16 -> (bytes[0].toInt() and 0xFE) == 0xFC
                else -> false
            }
        }
    }
}

/** The shared resolver, configured by `ratelog.security.client-ip-*` in application.yml. */
@Configuration
class ClientIpConfig {
    @Bean
    fun clientIpResolver(
        @Value("\${ratelog.security.client-ip-strategy:forwarded-for}") strategy: String,
        @Value("\${ratelog.security.client-ip-header:X-Real-IP}") header: String,
    ): ClientIpResolver = ClientIpResolver(ClientIpResolver.Strategy.parse(strategy), header)
}
