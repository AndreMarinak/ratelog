package org.ratelog.customlist.getlistdetail

import arrow.core.Either
import arrow.core.raise.either
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.customlist.CustomList
import org.ratelog.customlist.CustomListItem
import org.ratelog.customlist.CustomListRepository
import org.ratelog.customlist.titles.ListTitleNames
import org.ratelog.movie.Movie
import org.ratelog.movie.MovieRepository
import org.ratelog.tvshow.TvShow
import org.ratelog.tvshow.TvShowRepository
import org.ratelog.user.User
import org.springframework.stereotype.Service

sealed interface GetListDetailError {
    data object ListNotFound : GetListDetailError
    data object NotAuthorized : GetListDetailError
}

data class GetListDetailQuery(
    val listId: CustomList.Id,
    val userId: User.Id?,
    /** Fork (2026-12-07): the viewer's metadata language, for the titles' names (as title pages show them). */
    val lang: Lang = Lang.en,
)

data class ListDetail(
    val id: CustomList.Id,
    val userId: User.Id,
    val name: String,
    val isPublic: Boolean,
    val createdAtEpochMs: Long,
    val items: List<ListDetailItem>,
)

data class ListDetailItem(
    val id: CustomListItem.Id,
    val mediaId: Long,
    val tmdbId: Int,
    val mediaType: String,
    val position: Int,
    val title: String,
    val posterPath: String?,
    val year: Int?,
    val score: Double?,
    val isFollowed: Boolean,
)

@Service
class GetListDetailHandler(
    private val customListRepository: CustomListRepository,
    private val movieRepository: MovieRepository,
    private val tvShowRepository: TvShowRepository,
    private val titleNames: ListTitleNames,
) {
    fun handle(query: GetListDetailQuery): Either<GetListDetailError, ListDetail> = either {
        val list = customListRepository.findById(query.listId)
            ?: raise(GetListDetailError.ListNotFound)

        if (!list.isPublic && list.userId != query.userId) {
            raise(GetListDetailError.NotAuthorized)
        }

        // Fork (2026-12-06): the titles and the viewer's follows in a few queries per list, not two per title.
        val movieIds = list.items.filter { it.mediaType == MediaType.movie }.map { Movie.Id(it.mediaId) }.distinct()
        val showIds = list.items.filter { it.mediaType == MediaType.tvshow }.map { TvShow.Id(it.mediaId) }.distinct()
        val movies = movieRepository.findByIds(movieIds).associateBy { it.id!!.value }
        val shows = tvShowRepository.findByIds(showIds).associateBy { it.id!!.value }
        val titles = Titles(
            movies = movies,
            shows = shows,
            names = titleNames.lookup(movies.values.map { it.tmdbId.value }, shows.values.map { it.tmdbId.value }, query.lang),
            followedMovies = query.userId?.takeIf { movieIds.isNotEmpty() }
                ?.let { movieRepository.findFollowedMovies(it).mapNotNullTo(HashSet()) { m -> m.id?.value } }.orEmpty(),
            followedShows = query.userId?.takeIf { showIds.isNotEmpty() }
                ?.let { tvShowRepository.findFollowedTvShows(it).mapNotNullTo(HashSet()) { s -> s.id?.value } }.orEmpty(),
        )
        val items = list.items.map { item -> toDetailItem(item, titles) }

        ListDetail(
            id = list.id!!,
            userId = list.userId,
            name = list.name.value,
            isPublic = list.isPublic,
            createdAtEpochMs = list.createdAtEpochMs,
            items = items,
        )
    }

    private class Titles(
        val movies: Map<Long, Movie>,
        val shows: Map<Long, TvShow>,
        val names: ListTitleNames.Names,
        val followedMovies: Set<Long>,
        val followedShows: Set<Long>,
    )

    private fun toDetailItem(item: CustomListItem, titles: Titles): ListDetailItem {
        return when (item.mediaType) {
            MediaType.movie -> {
                val movie = titles.movies[item.mediaId]
                val isFollowed = item.mediaId in titles.followedMovies
                ListDetailItem(
                    id = item.id!!,
                    mediaId = item.mediaId,
                    tmdbId = movie?.tmdbId?.value ?: 0,
                    mediaType = item.mediaType.name,
                    position = item.position,
                    title = movie?.let { titles.names.of(MediaType.movie, it.tmdbId.value, it.originalTitle.value) } ?: "Unknown",
                    posterPath = movie?.posterPath?.value,
                    year = movie?.releaseYear,
                    score = movie?.tmdbVoteAverage,
                    isFollowed = isFollowed,
                )
            }
            MediaType.tvshow -> {
                val tvShow = titles.shows[item.mediaId]
                val isFollowed = item.mediaId in titles.followedShows
                ListDetailItem(
                    id = item.id!!,
                    mediaId = item.mediaId,
                    tmdbId = tvShow?.tmdbId?.value ?: 0,
                    mediaType = item.mediaType.name,
                    position = item.position,
                    title = tvShow?.let { titles.names.of(MediaType.tvshow, it.tmdbId.value, it.originalName.value) } ?: "Unknown",
                    posterPath = tvShow?.posterPath?.value,
                    year = tvShow?.firstAirYear,
                    score = tvShow?.tmdbVoteAverage,
                    isFollowed = isFollowed,
                )
            }
        }
    }
}
