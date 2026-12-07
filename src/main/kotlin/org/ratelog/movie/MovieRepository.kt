package org.ratelog.movie

import org.ratelog.Genre
import org.ratelog.Status
import org.ratelog.Title
import org.ratelog.TmdbId
import org.ratelog.Url
import org.ratelog.user.User
import java.time.LocalDate

data class Movie(
    val id: Id?,
    val tmdbId: TmdbId,
    val originalTitle: Title,
    val releaseDate: LocalDate?,
    val releaseYear: Int?,
    val posterPath: Url?,
    val tmdbVoteAverage: Double?,
    val genres: List<Genre>,
    val status: Status?,
) {
    data class Id(val value: Long)
}

interface MovieRepository {
    fun findById(id: Movie.Id): Movie?
    /** Fork (2026-12-06): many at once (one query in the database implementation), e.g. for a list page. */
    fun findByIds(ids: Collection<Movie.Id>): List<Movie> = ids.mapNotNull(::findById)
    fun findByTmdbId(tmdbId: TmdbId): Movie?
    fun save(movie: Movie): Movie
    fun findFollowedMovies(userId: User.Id): List<Movie>
    fun findActiveMovies(): List<Movie>
    fun isFollowed(userId: User.Id, movieId: Movie.Id): Boolean
    fun toggleFollow(userId: User.Id, movieId: Movie.Id)
}
