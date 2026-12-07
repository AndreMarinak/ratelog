package org.ratelog.movie

import org.ratelog.Lang
import org.ratelog.Overview
import org.ratelog.TmdbId
import org.ratelog.Title

data class MovieDescription(
    val id: Id?,
    val tmdbId: TmdbId,
    val lang: Lang,
    val title: Title,
    val overview: Overview?,
)  {
    data class Id(val value: Long)
}

interface MovieDescriptionRepository {
    fun findByTmdbIdAndLang(tmdbId: TmdbId, lang: Lang): MovieDescription?
    /** Fork (2026-12-07, Watchlist speed): the descriptions of [tmdbIds] in any of [langs], one query, oldest row first. */
    fun findByTmdbIdsAndLangs(tmdbIds: Collection<TmdbId>, langs: Collection<Lang>): List<MovieDescription>
    fun findAllByTmdbId(tmdbId: TmdbId): List<MovieDescription>
    fun existsAnyByTmdbId(tmdbId: TmdbId): Boolean
    fun saveAll(descriptions: List<MovieDescription>)
}
