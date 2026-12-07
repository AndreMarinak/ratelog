package org.ratelog.assets

import org.springframework.http.CacheControl
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry
import org.springframework.web.servlet.resource.VersionResourceResolver

/**
 * Fork (2026-12-07, speed pass): how the static folder is served. Every file gets a content-hashed URL
 * (`/styles-<md5>.css`, [VersionResourceResolver]; the chain also adds Spring's CssLinkResourceTransformer, which hashes
 * CSS `@import` and `url()` links). A plain URL is revalidated on every use (`no-cache` + `Last-Modified`, so a 304);
 * [AssetCacheFilter] caches hashed URLs for a year and [AssetUrlDialect] makes the templates link them.
 * Used by `RatelogApplication.addResourceHandlers` (upstream's own catch-all mapping, which Spring Boot's
 * `spring.web.resources` settings never reach) and by the tests.
 */
object StaticResources {
    fun register(registry: ResourceHandlerRegistry) {
        registry.addResourceHandler("/**")
            .addResourceLocations("classpath:/static/")
            .setCacheControl(CacheControl.noCache())
            .resourceChain(true)
            .addResolver(VersionResourceResolver().addContentVersionStrategy("/**"))
    }
}
