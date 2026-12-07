package org.ratelog.customlist.share

import org.ratelog.customlist.CustomList

/**
 * What decides whether a list can be opened without logging in (fork, share links 2026-12-06). Read in one query
 * ([SharedListRepository.facts]) so the security rule and the pages agree.
 */
data class ListShareFacts(
    val listId: CustomList.Id,
    val isPublic: Boolean,
    val isOfficial: Boolean,
    /**
     * Reserved for personal lists (not built yet): the owner's per-list "Share" toggle. When it exists it is read in the
     * same facts query, and [ListSharePolicy.isShareable] grows one `||`; the views, the security rule, the preview image
     * and the Share button already go through the policy, so nothing else changes.
     */
    val sharedByOwner: Boolean = false,
)

/**
 * The one rule for share links. Today: **official and public** lists (the site's curated lists; a hidden official list
 * stays private). Every shareable list gets the public read-only page at its own URL (`/list/{id}`), the Share button,
 * the link preview tags and a preview image; nothing else in the app becomes reachable without login.
 */
object ListSharePolicy {
    fun isShareable(facts: ListShareFacts?): Boolean = facts != null && facts.isPublic && facts.isOfficial

    /** `/lists/official` only ever shows public official lists, so it is always shareable. */
    const val OFFICIAL_PAGE_SHAREABLE: Boolean = true
}
