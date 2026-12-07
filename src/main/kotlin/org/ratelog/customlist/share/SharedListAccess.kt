package org.ratelog.customlist.share

import org.ratelog.customlist.CustomList
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.security.core.Authentication
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import org.springframework.stereotype.Component
import java.util.function.Supplier

/**
 * The security rule for `GET /list/{id}` and its preview image (fork, share links 2026-12-06): signed-in accounts as
 * before; a logged-out visitor only when the list is shareable ([ListSharePolicy], one small query). Anything else
 * goes to the login page exactly as it did, so a private, hidden or ordinary list shows nothing to a visitor.
 */
@Component
class SharedListAccess(
    private val lists: SharedListRepository,
) : AuthorizationManager<RequestAuthorizationContext> {

    fun isShareable(rawId: String?): Boolean {
        val id = rawId?.toLongOrNull()?.takeIf { it > 0 } ?: return false
        return ListSharePolicy.isShareable(lists.facts(CustomList.Id(id)))
    }

    @Deprecated("Spring Security 6.4+ calls authorize(); kept for the interface")
    override fun check(authentication: Supplier<Authentication>, context: RequestAuthorizationContext): AuthorizationDecision {
        val auth = authentication.get()
        val signedIn = auth != null && auth.isAuthenticated && auth !is AnonymousAuthenticationToken
        return AuthorizationDecision(signedIn || isShareable(context.variables["id"]))
    }
}
