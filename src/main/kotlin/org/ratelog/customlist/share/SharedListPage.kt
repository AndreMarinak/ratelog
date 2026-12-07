package org.ratelog.customlist.share

import org.ratelog.customlist.CustomList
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
    fun render(listId: CustomList.Id, model: Model): String {
        val header = lists.header(listId)
        if (header == null || !ListSharePolicy.isShareable(header.facts)) return "redirect:/login"
        val items = lists.items(listId)
        val movies = items.count { it.mediaType == "movie" }
        val shows = items.size - movies
        val self = "/list/${listId.value}"
        model.addAttribute(
            "sharedList",
            SharedListView(
                id = listId.value,
                name = header.name,
                countText = meta.countText(movies, shows),
                isOfficial = header.facts.isOfficial,
                items = items.mapIndexed { index, item ->
                    SharedListItemView(
                        rank = if (header.numbered) index + 1 else null,
                        title = item.title,
                        year = item.year,
                        posterUrl = item.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" },
                        posterUrl2x = item.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
                        isMovie = item.mediaType == "movie",
                    )
                },
                loginHref = LoginNext.loginHref(self),
            ),
        )
        model.addAttribute("shareMeta", meta.forList(listId, header.name, movies, shows, previewVersion(header.name, items)))
        return VIEW
    }

    companion object {
        const val VIEW = "list-shared"

        /** What the preview image shows: the name, the size and the first posters. */
        fun previewVersion(name: String, items: List<SharedListItem>): String =
            PreviewVersion.of(name, items.size, items.count { it.mediaType == "movie" }, *items.take(PreviewImageRenderer.POSTERS).map { it.posterPath }.toTypedArray())
    }
}
