package org.ratelog

import org.ratelog.annotations.CurrentUserArgumentResolver
import org.ratelog.i18n.UserAwareLocaleResolver
import org.ratelog.assets.StaticResources
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.support.ResourceBundleMessageSource
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.CorsRegistry
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@SpringBootApplication
@EnableScheduling
class RatelogApplication

fun main(args: Array<String>) {
    runApplication<RatelogApplication>(*args)
}

@Configuration
class WebConfig : WebMvcConfigurer {

    @Bean
    fun messageSource(): ResourceBundleMessageSource {
        val source = ResourceBundleMessageSource()
        source.setBasenames("messages")
        source.setDefaultEncoding("UTF-8")
        source.setFallbackToSystemLocale(false)
        return source
    }

    @Bean
    fun localeResolver(): UserAwareLocaleResolver {
        return UserAwareLocaleResolver()
    }

    override fun addCorsMappings(registry: CorsRegistry) {
        // Fork: cross-origin requests never carry the browser's cookies (no allowCredentials); API calls send a token.
        registry.addMapping("/**")
            .allowedOriginPatterns("*")
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH")
            .allowedHeaders("*")
            .maxAge(3600)
    }

    override fun addResourceHandlers(registry: ResourceHandlerRegistry) {
        // Fork (2026-12-07): content-hashed URLs, plain ones revalidated (assets/StaticResources).
        StaticResources.register(registry)
    }

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(CurrentUserArgumentResolver())
    }
}