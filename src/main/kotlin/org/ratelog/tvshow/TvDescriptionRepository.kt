package org.ratelog.tvshow

import org.ratelog.Lang
import org.ratelog.Overview
import org.ratelog.TmdbId
import org.ratelog.Title

data class TvDescription(
    val id: Id?,
    val tmdbId: TmdbId,
    val lang: Lang,
    val name: Title,
    val overview: Overview?,
)  {
    data class Id(val value: Long)
}

interface TvDescriptionRepository {
    fun findByTmdbIdAndLang(tmdbId: TmdbId, lang: Lang): TvDescription?
    /** Fork (2026-12-07, Watchlist speed): the descriptions of [tmdbIds] in any of [langs], one query, oldest row first. */
    fun findByTmdbIdsAndLangs(tmdbIds: Collection<TmdbId>, langs: Collection<Lang>): List<TvDescription>
    fun findAllByTmdbId(tmdbId: TmdbId): List<TvDescription>
    fun existsAnyByTmdbId(tmdbId: TmdbId): Boolean
    fun saveAll(descriptions: List<TvDescription>)

    /** Fork (2026-12-07): as `MovieDescriptionRepository.findTitles`: names in [lang], else English, for many shows. */
    fun findTitles(tmdbIds: Collection<TmdbId>, lang: Lang): Map<TmdbId, Title> =
        tmdbIds.distinct().mapNotNull { id ->
            (findByTmdbIdAndLang(id, lang) ?: findByTmdbIdAndLang(id, Lang.en))?.let { id to it.name }
        }.toMap()
}
