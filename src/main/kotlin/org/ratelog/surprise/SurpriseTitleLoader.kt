package org.ratelog.surprise

import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.extras.TitleExtrasRepository
import org.ratelog.movie.Movie
import org.ratelog.movie.MovieDescriptionRepository
import org.ratelog.movie.MovieRepository
import org.ratelog.tvshow.TvDescriptionRepository
import org.ratelog.tvshow.TvShow
import org.ratelog.tvshow.TvShowRepository
import org.springframework.stereotype.Service

/**
 * Loads the picked title from what is stored: the title row, its description in the viewer's language (then English,
 * then the original title, as the watchlist does) and the length from `title_extras` (cached when a title page was
 * opened; a movie never opened simply has no runtime on the sheet). Never calls TMDB.
 */
@Service
class SurpriseTitleLoader(
    private val movieRepository: MovieRepository,
    private val movieDescriptionRepository: MovieDescriptionRepository,
    private val tvShowRepository: TvShowRepository,
    private val tvDescriptionRepository: TvDescriptionRepository,
    private val titleExtrasRepository: TitleExtrasRepository,
) {
    fun load(key: SurpriseKey, lang: Lang): SurpriseTitle? = when (key.type) {
        MediaType.movie -> movieRepository.findById(Movie.Id(key.mediaId))?.let { movie ->
            val description = movieDescriptionRepository.findByTmdbIdAndLang(movie.tmdbId, lang)
                ?: movieDescriptionRepository.findByTmdbIdAndLang(movie.tmdbId, Lang.en)
            SurpriseTitle(
                key = key,
                tmdbId = movie.tmdbId.value,
                title = description?.title?.value ?: movie.originalTitle.value,
                year = movie.releaseYear,
                posterPath = movie.posterPath?.value,
                runtimeMinutes = titleExtrasRepository.find(MediaType.movie, movie.tmdbId)?.tmdb?.runtimeMinutes,
            )
        }

        MediaType.tvshow -> tvShowRepository.findById(TvShow.Id(key.mediaId))?.let { show ->
            val description = tvDescriptionRepository.findByTmdbIdAndLang(show.tmdbId, lang)
                ?: tvDescriptionRepository.findByTmdbIdAndLang(show.tmdbId, Lang.en)
            SurpriseTitle(
                key = key,
                tmdbId = show.tmdbId.value,
                title = description?.name?.value ?: show.originalName.value,
                year = show.firstAirYear,
                posterPath = show.posterPath?.value,
                seasons = titleExtrasRepository.find(MediaType.tvshow, show.tmdbId)?.tmdb?.numberOfSeasons
                    ?: show.lastSeasonNumber?.takeIf { it > 0 },
            )
        }
    }
}
