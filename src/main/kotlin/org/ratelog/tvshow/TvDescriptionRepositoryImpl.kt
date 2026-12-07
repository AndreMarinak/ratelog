package org.ratelog.tvshow

import org.ratelog.Lang
import org.ratelog.Overview
import org.ratelog.TmdbId
import org.ratelog.Title
import org.springframework.stereotype.Repository

@Repository
class TvDescriptionRepositoryImpl(
    private val tvDescriptionDAO: TvDescriptionDAO,
) : TvDescriptionRepository {

    override fun findByTmdbIdAndLang(tmdbId: TmdbId, lang: Lang): TvDescription? =
        tvDescriptionDAO.findByTmdbIdAndLang(tmdbId.value, lang.name)?.toDomain()

    override fun findByTmdbIdsAndLangs(tmdbIds: Collection<TmdbId>, langs: Collection<Lang>): List<TvDescription> {
        if (tmdbIds.isEmpty() || langs.isEmpty()) return emptyList()
        val langNames = langs.map { it.name }.distinct()
        // Ids per `IN (...)` query: far below PostgreSQL's bind-parameter limit.
        return tmdbIds.map { it.value }.distinct().chunked(1000)
            .flatMap { tvDescriptionDAO.findByTmdbIdsAndLangs(it, langNames) }
            .map { it.toDomain() }
    }

    override fun findAllByTmdbId(tmdbId: TmdbId): List<TvDescription> =
        tvDescriptionDAO.findAllByTmdbId(tmdbId.value).map { it.toDomain() }

    override fun existsAnyByTmdbId(tmdbId: TmdbId): Boolean =
        tvDescriptionDAO.existsAnyByTmdbId(tmdbId.value)

    override fun findTitles(tmdbIds: Collection<TmdbId>, lang: Lang): Map<TmdbId, Title> {
        val ids = tmdbIds.map { it.value }.distinct()
        if (ids.isEmpty()) return emptyMap()
        return ids.chunked(org.ratelog.movie.MovieDescriptionRepositoryImpl.MAX_IDS).flatMap { tvDescriptionDAO.findTitles(it, lang.name) }
            .associate { TmdbId(it.tmdbId) to Title(it.name) }
    }

    override fun saveAll(descriptions: List<TvDescription>) {
        val entities = descriptions.map { it.toEntity() }
        tvDescriptionDAO.saveAll(entities)
    }

    private fun TvDescriptionEntity.toDomain(): TvDescription =
        TvDescription(
            id = id?.let(TvDescription::Id),
            tmdbId = TmdbId(tmdbId),
            lang = Lang.parse(lang),
            name = Title(name),
            overview = overview?.let { Overview(it) },
        )

    private fun TvDescription.toEntity(): TvDescriptionEntity =
        TvDescriptionEntity(
            id = id?.value,
            tmdbId = tmdbId.value,
            lang = lang.name,
            name = name.value,
            overview = overview?.value,
        )
}
