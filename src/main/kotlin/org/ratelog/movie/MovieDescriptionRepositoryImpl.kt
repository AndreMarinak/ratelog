package org.ratelog.movie

import org.ratelog.Lang
import org.ratelog.Overview
import org.ratelog.TmdbId
import org.ratelog.Title
import org.springframework.stereotype.Repository

@Repository
class MovieDescriptionRepositoryImpl(
    private val movieDescriptionDAO: MovieDescriptionDAO,
) : MovieDescriptionRepository {

    override fun findByTmdbIdAndLang(tmdbId: TmdbId, lang: Lang): MovieDescription? =
        movieDescriptionDAO.findByTmdbIdAndLang(tmdbId.value, lang.name)?.toDomain()

    override fun findByTmdbIdsAndLangs(tmdbIds: Collection<TmdbId>, langs: Collection<Lang>): List<MovieDescription> {
        if (tmdbIds.isEmpty() || langs.isEmpty()) return emptyList()
        val langNames = langs.map { it.name }.distinct()
        // Ids per `IN (...)` query: far below PostgreSQL's bind-parameter limit.
        return tmdbIds.map { it.value }.distinct().chunked(1000)
            .flatMap { movieDescriptionDAO.findByTmdbIdsAndLangs(it, langNames) }
            .map { it.toDomain() }
    }

    override fun findAllByTmdbId(tmdbId: TmdbId): List<MovieDescription> =
        movieDescriptionDAO.findAllByTmdbId(tmdbId.value).map { it.toDomain() }

    override fun existsAnyByTmdbId(tmdbId: TmdbId): Boolean =
        movieDescriptionDAO.existsAnyByTmdbId(tmdbId.value)

    override fun findTitles(tmdbIds: Collection<TmdbId>, lang: Lang): Map<TmdbId, Title> {
        val ids = tmdbIds.map { it.value }.distinct()
        if (ids.isEmpty()) return emptyMap()
        return ids.chunked(MAX_IDS).flatMap { movieDescriptionDAO.findTitles(it, lang.name) }
            .associate { TmdbId(it.tmdbId) to Title(it.title) }
    }

    override fun saveAll(descriptions: List<MovieDescription>) {
        val entities = descriptions.map { it.toEntity() }
        movieDescriptionDAO.saveAll(entities)
    }

    private fun MovieDescriptionEntity.toDomain(): MovieDescription =
        MovieDescription(
            id = id?.let(MovieDescription::Id),
            tmdbId = TmdbId(tmdbId),
            lang = Lang.parse(lang),
            title = Title(title),
            overview = overview?.let { Overview(it) },
        )

    private fun MovieDescription.toEntity(): MovieDescriptionEntity =
        MovieDescriptionEntity(
            id = id?.value,
            tmdbId = tmdbId.value,
            lang = lang.name,
            title = title.value,
            overview = overview?.value,
        )

    companion object {
        /** Ids per query: a 1,000-title list is one query, and far below PostgreSQL's parameter limit. */
        const val MAX_IDS = 1000
    }
}
