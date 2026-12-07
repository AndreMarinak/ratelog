package org.ratelog.test

import org.ratelog.Lang
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.share.ListShareFacts
import org.ratelog.customlist.share.SharedListHeader
import org.ratelog.customlist.share.SharedListItem
import org.ratelog.customlist.share.SharedListRepository

/** Lists as the share-link pages read them (fork, share links 2026-12-06). */
class InMemorySharedListRepository : SharedListRepository {
    private val headers = mutableMapOf<Long, SharedListHeader>()
    private val titles = mutableMapOf<Long, List<SharedListItem>>()

    /** How many lookups ran (the security rule asks once per request). */
    var lookups = 0
        private set

    /** The language the last [items] call named its titles in (fork, 2026-12-07). */
    var lastLang: Lang? = null
        private set

    fun put(
        id: Long,
        name: String = "List $id",
        isPublic: Boolean = true,
        isOfficial: Boolean = true,
        numbered: Boolean = true,
        items: List<SharedListItem> = emptyList(),
        ownerLang: Lang = Lang.en,
    ) {
        headers[id] = SharedListHeader(ListShareFacts(CustomList.Id(id), isPublic, isOfficial), name, numbered, ownerLang)
        titles[id] = items
    }

    override fun facts(listId: CustomList.Id): ListShareFacts? = headers[listId.value]?.facts.also { lookups++ }

    override fun header(listId: CustomList.Id): SharedListHeader? = headers[listId.value].also { lookups++ }

    override fun items(listId: CustomList.Id, lang: Lang): List<SharedListItem> = titles[listId.value].orEmpty().also { lastLang = lang }

    companion object {
        fun movie(tmdbId: Int, title: String, year: Int? = 2000, poster: String? = "/p$tmdbId.jpg") =
            SharedListItem("movie", tmdbId, title, year, poster)

        fun show(tmdbId: Int, title: String, year: Int? = 2010, poster: String? = "/s$tmdbId.jpg") =
            SharedListItem("tv", tmdbId, title, year, poster)
    }
}
