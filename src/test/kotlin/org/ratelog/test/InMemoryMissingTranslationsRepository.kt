package org.ratelog.test

import org.ratelog.customlist.titles.MissingTranslationsRepository
import org.ratelog.customlist.titles.UntranslatedTitle

/** List titles without stored translations (fork, 2026-12-07): what the backfill would find. */
class InMemoryMissingTranslationsRepository(
    val movies: MutableList<UntranslatedTitle> = mutableListOf(),
    val shows: MutableList<UntranslatedTitle> = mutableListOf(),
) : MissingTranslationsRepository {
    override fun movies(limit: Int): List<UntranslatedTitle> = movies.take(limit)
    override fun shows(limit: Int): List<UntranslatedTitle> = shows.take(limit)
}
