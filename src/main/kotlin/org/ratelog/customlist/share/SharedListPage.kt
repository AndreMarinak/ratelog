package org.ratelog.customlist.share

import org.ratelog.Lang
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.official.web.OfficialListOrigin
import org.ratelog.customlist.progress.web.ListBackLink
import org.ratelog.customlist.share.link.ShareLinkTarget
import org.ratelog.user.login.LoginNext
import org.springframework.stereotype.Component
import org.springframework.ui.Model

/** One poster of the logged-out list page (`templates/list-shared.html`). */
data class SharedListItemView(
    /** The list's rank; null on a plain (unnumbered) list. */
    val rank: Int?,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val posterUrl2x: String?,
    val isMovie: Boolean,
    /** Where a tap goes: the login page for a visitor (back to the list after), the title page when signed in. */
    val href: String,
) {
    val initial: String get() = title.trim().take(1).uppercase().ifEmpty { "?" }
}

/** The logged-out list page: the list's contents and nothing about anyone (no owner, no progress, no ratings). */
data class SharedListView(
    val id: Long,
    val name: String,
    /** "30 movies", "12 TV shows", "40 titles". */
    val countText: String,
    val isOfficial: Boolean,
    val items: List<SharedListItemView>,
    /** Where every title, poster and link goes: the login page, coming back to this list after signing in. */
    val loginHref: String,
    /** "A list by andre": only on a list opened through its owner's secret link, never on an official list's page. */
    val ownerName: String? = null,
    /** A signed-in visitor of a secret link: the app's own header instead of "Log in", and titles open their pages. */
    val signedIn: Boolean = false,
    /**
     * The owner's picture beside "A list by andre" (2026-12-20): the link's own `/s/{token}/avatar?v=` URL, null when
     * the owner has none (the initial shows) or the page isn't a secret link's.
     */
    val ownerAvatarUrl: String? = null,
    /**
     * "← Official lists" above the title (user, 2026-12-22): only on an official list's own page for a signed-out
     * visitor, back to the tab or grid it was opened from (else All). Never on a secret link.
     */
    val back: ListBackLink? = null,
)

/**
 * Renders a shareable list for a logged-out visitor (fork, share links 2026-12-06; user: "they can see the movies in
 * list but if clicked on it would have to be logged in", and "picture/title stuff can load like I'm scrolling the
 * list" without using API quota). Two queries, both local (`SharedListRepository`): no TMDB, MDBList, progress,
 * suggestions or anything else a signed-in page loads. Called by `GetListDetailController` when nobody is signed in;
 * the security chain only lets shareable lists through, and a list that stopped being shareable meanwhile goes to the
 * login page like any other.
 */
@Component
class SharedListPage(
    private val lists: SharedListRepository,
    private val meta: ShareMetaFactory,
) {
    fun render(listId: CustomList.Id, model: Model, origin: OfficialListOrigin? = null): String {
        val header = lists.header(listId)
        if (header == null || !ListSharePolicy.isShareable(header.facts)) return "redirect:/login"
        val items = lists.items(listId, header.ownerLang)
        val movies = items.count { it.mediaType == "movie" }
        val view = view(header, items, self = "/list/${listId.value}", ownerName = null, signedIn = false)
        val back = if (header.facts.isOfficial) (origin?.takeUnless { it.saved } ?: OfficialListOrigin()).backLink else null
        model.addAttribute("sharedList", view.copy(back = back))
        model.addAttribute("shareMeta", meta.forList(listId, header.name, movies, items.size - movies, previewVersion(header.name, items)))
        return VIEW
    }

    /**
     * A list opened through its owner's secret link `/s/{token}` (private share links, 2026-12-07): the same read-only
     * page, plus "A list by {owner}" (user: "I like 'A list by andre', and can include the list name and order and
     * details of the list. Not rating or seen marks."). Signed in (someone other than the owner), the app's header and
     * title links. Stored data only, like the official page. False when the list is gone. Titles are named in the
     * signed-in viewer's metadata language ([viewerLang]), else in the owner's (2026-12-07). [ownerAvatarUrl]: the
     * owner's picture through the link ([SharePaths.linkAvatar], 2026-12-20), or null for the initial.
     */
    fun renderLink(target: ShareLinkTarget, signedIn: Boolean, model: Model, viewerLang: Lang? = null, ownerAvatarUrl: String? = null): Boolean {
        val header = lists.header(target.listId) ?: return false
        val items = lists.items(target.listId, viewerLang?.takeIf { signedIn } ?: header.ownerLang)
        val movies = items.count { it.mediaType == "movie" }
        val token = target.token
        val view = view(header, items, self = SharePaths.link(token), ownerName = target.ownerName, signedIn = signedIn)
        model.addAttribute("sharedList", view.copy(ownerAvatarUrl = ownerAvatarUrl))
        model.addAttribute("shareMeta", meta.forLink(token, header.name, movies, items.size - movies, previewVersion(header.name, items)))
        return true
    }

    private fun view(header: SharedListHeader, items: List<SharedListItem>, self: String, ownerName: String?, signedIn: Boolean): SharedListView {
        val movies = items.count { it.mediaType == "movie" }
        val loginHref = LoginNext.loginHref(self)
        return SharedListView(
            id = header.facts.listId.value,
            name = header.name,
            countText = meta.countText(movies, items.size - movies),
            isOfficial = header.facts.isOfficial,
            items = items.mapIndexed { index, item ->
                val isMovie = item.mediaType == "movie"
                SharedListItemView(
                    rank = if (header.numbered) index + 1 else null,
                    title = item.title,
                    year = item.year,
                    posterUrl = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" },
                    posterUrl2x = item.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                    isMovie = isMovie,
                    href = if (signedIn) (if (isMovie) "/movie/${item.tmdbId}" else "/tv/${item.tmdbId}") else loginHref,
                )
            },
            loginHref = loginHref,
            ownerName = ownerName,
            signedIn = signedIn,
        )
    }

    companion object {
        const val VIEW = "list-shared"

        /** What the preview image shows: the name, the size and the first posters. */
        fun previewVersion(name: String, items: List<SharedListItem>): String =
            PreviewVersion.of(name, items.size, items.count { it.mediaType == "movie" }, *items.take(PreviewImageRenderer.POSTERS).map { it.posterPath }.toTypedArray())
    }
}
