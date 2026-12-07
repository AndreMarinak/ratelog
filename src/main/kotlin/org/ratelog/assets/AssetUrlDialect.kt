package org.ratelog.assets

import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Component
import org.springframework.web.servlet.resource.ResourceUrlProvider
import org.thymeleaf.context.ITemplateContext
import org.thymeleaf.dialect.AbstractDialect
import org.thymeleaf.dialect.IPostProcessorDialect
import org.thymeleaf.engine.AbstractTemplateHandler
import org.thymeleaf.model.IOpenElementTag
import org.thymeleaf.model.IProcessableElementTag
import org.thymeleaf.model.IStandaloneElementTag
import org.thymeleaf.postprocessor.IPostProcessor
import org.thymeleaf.postprocessor.PostProcessor
import org.thymeleaf.templatemode.TemplateMode
import java.util.concurrent.ConcurrentHashMap

/**
 * Fork (2026-12-07, speed pass): every page's `<link href="/x.css">` and `<script src="/x.js">` leave the server as
 * content-hashed URLs (`/x-<md5>.css`, Spring's resource chain), so [AssetCacheFilter] can let browsers keep them for a
 * year and a new build is still picked up at once. The templates keep their plain paths (no `@{...}` needed); this
 * post-processor rewrites the finished output of every template and fragment. Only `.css` / `.js` files the static
 * folder really has are rewritten; anything else is left as written.
 */
@Component
class AssetUrlDialect(urls: ObjectProvider<ResourceUrlProvider>) : AbstractDialect("ratelog-assets"), IPostProcessorDialect {
    init {
        AssetUrls.provider = { urls.ifAvailable }
    }

    override fun getDialectPostProcessorPrecedence(): Int = 1000

    override fun getPostProcessors(): Set<IPostProcessor> =
        setOf(PostProcessor(TemplateMode.HTML, AssetUrlHandler::class.java, 1000))
}

/** The hashed URL of a static `.css` / `.js` path, looked up once per path. */
object AssetUrls {
    @Volatile
    var provider: () -> ResourceUrlProvider? = { null }

    private val ASSET = Regex("^/[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*\\.(?:css|js)$")
    private val known = ConcurrentHashMap<String, String>()

    /** `/styles.css` -> `/styles-<md5>.css`; null when [path] isn't a static stylesheet or script (left unchanged). */
    fun versioned(path: String): String? {
        if (!ASSET.matches(path)) return null
        known[path]?.let { return it }
        val url = provider()?.getForLookupPath(path)?.takeIf { it != path } ?: return null
        known[path] = url
        return url
    }
}

/** Rewrites `script[src]` and `link[href]` to [AssetUrls.versioned]. Created by Thymeleaf for each template run. */
class AssetUrlHandler : AbstractTemplateHandler() {
    private lateinit var context: ITemplateContext

    override fun setContext(context: ITemplateContext) {
        super.setContext(context)
        this.context = context
    }

    override fun handleStandaloneElement(tag: IStandaloneElementTag) = super.handleStandaloneElement(rewrite(tag))

    override fun handleOpenElement(tag: IOpenElementTag) = super.handleOpenElement(rewrite(tag))

    private fun <T : IProcessableElementTag> rewrite(tag: T): T {
        val attribute = when (tag.elementCompleteName.lowercase()) {
            "script" -> "src"
            "link" -> "href"
            else -> return tag
        }
        val value = tag.getAttributeValue(attribute) ?: return tag
        val versioned = AssetUrls.versioned(value) ?: return tag
        return context.modelFactory.setAttribute(tag, attribute, versioned)
    }
}
