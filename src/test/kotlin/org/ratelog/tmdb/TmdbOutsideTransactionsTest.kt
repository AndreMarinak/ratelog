package org.ratelog.tmdb

import arrow.core.right
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.reset
import org.mockito.kotlin.whenever
import org.ratelog.Lang
import org.ratelog.MediaType
import org.ratelog.TmdbId
import org.ratelog.WatchProviders
import org.ratelog.WatchRegion
import org.ratelog.browse.BrowseDecade
import org.ratelog.movie.MovieDescription
import org.ratelog.movie.detail.DetailMovieHandler
import org.ratelog.movie.detail.GetMovieDetail
import org.ratelog.search.SearchHandler
import org.ratelog.search.SearchQuery
import org.ratelog.search.trending.SearchTrendingHandler
import org.ratelog.search.trending.SearchTrendingQuery
import org.ratelog.test.InMemoryCustomListRepository
import org.ratelog.test.InMemoryMovieDescriptionRepository
import org.ratelog.test.InMemoryMovieRepository
import org.ratelog.test.InMemoryRatingRepository
import org.ratelog.test.MovieFactory
import org.ratelog.user.User
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.annotation.EnableTransactionManagement
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * Pages that call TMDB never hold a database transaction (and so a pooled connection) while they wait for TMDB: the
 * handlers run as Spring beans with transaction management on, and every TMDB call records whether a transaction was
 * open at that moment.
 */
@SpringJUnitConfig(TmdbOutsideTransactionsTest.Config::class)
class TmdbOutsideTransactionsTest {

    class RecordingTransactionManager : AbstractPlatformTransactionManager() {
        var begun = 0
        override fun doGetTransaction(): Any = Any()
        override fun doBegin(transaction: Any, definition: TransactionDefinition) { begun++ }
        override fun doCommit(status: DefaultTransactionStatus) {}
        override fun doRollback(status: DefaultTransactionStatus) {}
    }

    @Configuration
    @EnableTransactionManagement
    class Config {
        @Bean fun transactionManager() = RecordingTransactionManager()
        @Bean fun tmdbClient(): TmdbClient = mock()
        @Bean fun searchHandler(tmdb: TmdbClient) = SearchHandler(tmdb)
        @Bean fun searchTrendingHandler(tmdb: TmdbClient) = SearchTrendingHandler(tmdb)
        @Bean fun movieRepository() = InMemoryMovieRepository()
        @Bean fun movieDescriptionRepository() = InMemoryMovieDescriptionRepository()
        @Bean
        fun detailMovieHandler(tmdb: TmdbClient, movies: InMemoryMovieRepository, descriptions: InMemoryMovieDescriptionRepository, tm: RecordingTransactionManager) =
            DetailMovieHandler(tmdb, movies, descriptions, InMemoryRatingRepository(), InMemoryCustomListRepository(), TransactionTemplate(tm))
    }

    @Autowired lateinit var tmdb: TmdbClient
    @Autowired lateinit var search: SearchHandler
    @Autowired lateinit var trending: SearchTrendingHandler
    @Autowired lateinit var detail: DetailMovieHandler
    @Autowired lateinit var transactions: RecordingTransactionManager

    /** For each TMDB call: was a transaction open? */
    private val openDuringTmdb = mutableListOf<Boolean>()
    private fun <T> recorded(value: T): T = value.also { openDuringTmdb += TransactionSynchronizationManager.isActualTransactionActive() }

    @BeforeEach
    fun setUp() {
        reset(tmdb)
        transactions.begun = 0
    }

    @Test
    fun `a decade search calls TMDB with no transaction open`() {
        whenever(tmdb.searchMovies(any(), any(), any())).thenAnswer { recorded((emptyList<TmdbMovieResponse>() to 5).right()) }
        whenever(tmdb.searchTvShows(any(), any(), any())).thenAnswer { recorded((emptyList<TmdbTvShowResponse>() to 5).right()) }

        search.handle(SearchQuery("alien", User.Id(1), Lang.en, null, decade = BrowseDecade.Of(1970)))
        search.handle(SearchQuery("alien", User.Id(1), Lang.en, MediaType.movie))

        assertEquals(11, openDuringTmdb.size, "5 movie + 5 TV pages, then 1 movie page")
        assertTrue(openDuringTmdb.none { it }, "a transaction was open during a TMDB call")
        assertEquals(0, transactions.begun)
    }

    @Test
    fun `the trending row calls TMDB with no transaction open`() {
        whenever(tmdb.trendingMovies(any())).thenAnswer { recorded(emptyList<TmdbMovieResponse>().right()) }
        whenever(tmdb.trendingTvShows(any())).thenAnswer { recorded(emptyList<TmdbTvShowResponse>().right()) }

        trending.handle(SearchTrendingQuery(Lang.fr))

        assertEquals(listOf(false, false), openDuringTmdb)
    }

    @Test
    fun `a new title page asks TMDB first, then saves in one short transaction`() {
        val movie = MovieFactory.aMovie(tmdbId = 4242, originalTitle = "Alien")
        whenever(tmdb.movieDetails(TmdbId(4242))).thenAnswer { recorded(movie.right()) }
        whenever(tmdb.movieTranslations(any(), any())).thenAnswer {
            recorded(listOf(MovieDescription(null, TmdbId(4242), Lang.en, org.ratelog.Title("Alien"), null)).right())
        }
        whenever(tmdb.movieWatchProviders(any(), any())).thenAnswer { recorded(WatchProviders(WatchRegion("US"), emptyList(), null).right()) }

        val result = detail.handle(GetMovieDetail(User.Id(1), TmdbId(4242), Lang.en))

        assertTrue(result.isRight(), result.toString())
        assertEquals(listOf(false, false, false), openDuringTmdb, "details, translations, watch providers")
        assertEquals(1, transactions.begun, "the movie and its translations are saved together")
    }
}
