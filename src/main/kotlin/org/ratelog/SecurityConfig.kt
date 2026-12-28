package org.ratelog

import org.ratelog.customlist.share.SharePaths
import org.ratelog.customlist.share.SharedListAccess
import org.ratelog.security.ClientIpResolver
import org.ratelog.security.LoginName
import org.ratelog.security.LoginThrottle
import org.ratelog.security.ClientIpConfig
import org.ratelog.security.KnownDeviceSuccessHandler
import org.ratelog.security.KnownDevices
import org.ratelog.security.LoginThrottleFilter
import org.ratelog.security.RateLimitFilter
import org.ratelog.security.RequestRateLimiter
import org.ratelog.security.SecurityHeaders
import org.ratelog.security.SessionRevalidationFilter
import org.ratelog.security.ThrottlingFailureHandler
import org.ratelog.security.ThrottlingSuccessHandler
import org.ratelog.system.RememberMeKeyProvider
import org.ratelog.user.UserRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.MessageSource
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.http.HttpMethod
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.authentication.rememberme.RememberMeAuthenticationFilter
import org.springframework.security.web.context.DelegatingSecurityContextRepository
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy

@Configuration
@EnableWebSecurity
@Import(ClientIpConfig::class)
class SecurityConfig(
    private val rememberMeKeyProvider: RememberMeKeyProvider,
    private val userRepository: UserRepository,
    // No Kotlin default values here: a @Configuration class is subclassed by CGLIB, and the extra constructor Kotlin
    // generates for defaults stops Spring from finding the primary one.
    // Fork (2026-12-06): the client address, by the configured strategy (security/ClientIpResolver).
    private val clientIp: ClientIpResolver,
    @Value("\${ratelog.security.csp-report-only:false}") private val cspReportOnly: Boolean,
    @Value("\${ratelog.rate-limit.enabled:true}") private val rateLimitEnabled: Boolean,
    @Value("\${server.servlet.session.cookie.secure:true}") private val secureCookies: Boolean,
) {

    @Bean
    fun passwordEncoder(): PasswordEncoder {
        return BCryptPasswordEncoder()
    }

    @Bean
    fun authenticationManager(authenticationConfiguration: AuthenticationConfiguration): AuthenticationManager {
        return authenticationConfiguration.authenticationManager
    }

    /** BCrypt work equal to a real check, against a hash made once (LoginThrottleFilter's quiet refusal). */
    private fun dummyPasswordCheck(encoder: PasswordEncoder): (String?) -> Unit {
        val hash by lazy { encoder.encode("ratelog-dummy-password") }
        return { password -> encoder.matches(password ?: "", hash) }
    }

    @Bean
    fun loginThrottle(): LoginThrottle = LoginThrottle()

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        loginThrottle: LoginThrottle,
        rateLimiter: RequestRateLimiter,
        messageSource: MessageSource,
        sharedListAccess: SharedListAccess,
    ): SecurityFilterChain {
        // Fork: the same repository the chain uses, so the revalidation filter can store refreshed details.
        val securityContextRepository = DelegatingSecurityContextRepository(
            RequestAttributeSecurityContextRepository(),
            HttpSessionSecurityContextRepository(),
        )
        http.securityContext { it.securityContextRepository(securityContextRepository) }
        val knownDevices = KnownDevices(userRepository, rememberMeKeyProvider.key(), secureCookies)

        http
            .authorizeHttpRequests { auth ->
                auth
                    .requestMatchers("/login", "/styles.css", "/lucide.min.js", "/img/**", "/fonts/**", "/manifest.webmanifest").permitAll()
                    .requestMatchers("/*.css", "/*.js").permitAll()
                    .requestMatchers("/api/health").permitAll()
                    // Fork (share links, 2026-12-06): read-only pages anyone with the link can open. /lists/official only
                    // shows public official lists; a list page (and its preview image) only when the list is shareable
                    // (ListSharePolicy), else the login page as before. GET / HEAD only: every write still needs a login.
                    .requestMatchers(HttpMethod.GET, SharePaths.OFFICIAL_PAGE, SharePaths.OFFICIAL_PREVIEW).permitAll()
                    .requestMatchers(HttpMethod.HEAD, SharePaths.OFFICIAL_PAGE, SharePaths.OFFICIAL_PREVIEW).permitAll()
                    .requestMatchers(HttpMethod.GET, "/list/{id}", "/list/{id}/preview.png").access(sharedListAccess)
                    .requestMatchers(HttpMethod.HEAD, "/list/{id}", "/list/{id}/preview.png").access(sharedListAccess)
                    // Fork (private share links, 2026-12-07): a list opened through its owner's secret link. The page
                    // itself answers a turned-off or unknown token with a 404 that says nothing about the list.
                    // /s/{token}/avatar (2026-12-20): only that list owner's picture, only while the link is on.
                    .requestMatchers(HttpMethod.GET, "/s/{token}", "/s/{token}/preview.png", "/s/{token}/avatar").permitAll()
                    .requestMatchers(HttpMethod.HEAD, "/s/{token}", "/s/{token}/preview.png", "/s/{token}/avatar").permitAll()
                    .requestMatchers("/admin/**").hasAnyRole("ADMIN", "SUPERADMIN")
                    // Fork: managers (and admins) can add plain USER accounts.
                    .requestMatchers("/accounts/**").hasAnyRole("MANAGER", "ADMIN", "SUPERADMIN")
                    .anyRequest().authenticated()
            }
            .formLogin { form ->
                form
                    .loginPage("/login")
                    .loginProcessingUrl(LOGIN_PROCESSING_URL)
                    // Fork: count failed sign-ins (LoginThrottle); same targets as before ("/" and "/login?error=true").
                    // Fork (2026-12-06): and set the known-device cookie (security/KnownDevices).
                    .successHandler(KnownDeviceSuccessHandler(knownDevices, ThrottlingSuccessHandler(loginThrottle, "/")))
                    .failureHandler(ThrottlingFailureHandler(loginThrottle, clientIp, "/login?error=true", LOCKED_URL))
                    .permitAll()
            }

        http.rememberMe { remember ->
            remember
                .key(rememberMeKeyProvider.key())
                .tokenValiditySeconds(86400 * 90) // Fork (2026-12-28): 90 days (user), was 30
                .rememberMeParameter("remember-me")
        }

        // Fork: refuse sign-ins for a locked username/IP before the password is checked.
        http.addFilterBefore(
            LoginThrottleFilter(
                loginThrottle, clientIp, LOGIN_PROCESSING_URL, LOCKED_URL, knownDevice = knownDevices::isKnown,
                resolve = LoginName(userRepository)::canonical,
                dummyPasswordCheck = dummyPasswordCheck(passwordEncoder()),
            ),
            UsernamePasswordAuthenticationFilter::class.java,
        )
        // Fork: role changes, deletions and password changes apply to open sessions (and remember-me logins) at once.
        http.addFilterAfter(SessionRevalidationFilter(userRepository, securityContextRepository), RememberMeAuthenticationFilter::class.java)
        // Fork: general "too many requests" limit per account (anonymous: per IP), once the user is known.
        if (rateLimitEnabled) {
            http.addFilterAfter(RateLimitFilter(rateLimiter, clientIp, messageSource), AnonymousAuthenticationFilter::class.java)
        }

        http.headers { headers ->
            headers.contentSecurityPolicy { csp ->
                csp.policyDirectives(SecurityHeaders.CONTENT_SECURITY_POLICY)
                if (cspReportOnly) csp.reportOnly()
            }
            headers.referrerPolicy { it.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN) }
            headers.permissionsPolicyHeader { it.policy(SecurityHeaders.PERMISSIONS_POLICY) }
            headers.frameOptions { it.deny() }
        }

        http
            .logout { logout ->
                logout
                    .logoutUrl("/logout")
                    .logoutSuccessUrl("/login?logout=true")
                    .invalidateHttpSession(true)
                    .deleteCookies("JSESSIONID")
                    .permitAll()
            }

        http
            .exceptionHandling { eh ->
                // Fork: a relative Location ("/login"), never built from the request's (forwarded) host.
                eh.authenticationEntryPoint(LoginUrlAuthenticationEntryPoint("/login").apply { setFavorRelativeUris(true) })
                eh.accessDeniedHandler { _, response, _ ->
                    response.sendRedirect("/profile")
                }
            }

        return http.build()
    }

    companion object {
        const val LOGIN_PROCESSING_URL = "/login/process"
        const val LOCKED_URL = "/login?error=locked"
    }
}
