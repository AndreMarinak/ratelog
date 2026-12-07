package org.ratelog.tmdb

import arrow.core.Either
import arrow.core.left
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.right
import org.ratelog.Lang
import org.ratelog.Overview
import org.ratelog.ProviderId
import org.ratelog.ProviderLogoPath
import org.ratelog.ProviderName
import org.ratelog.Title
import org.ratelog.TmdbId
import org.ratelog.Url
import org.ratelog.WatchProvider
import org.ratelog.WatchProviders
import org.ratelog.WatchRegion
import org.ratelog.browse.TtlCache
import org.ratelog.config.ConfigKey
import org.ratelog.config.GeneralConfigRepository
import org.ratelog.movie.Movie
import org.ratelog.movie.MovieDescription
import org.ratelog.tvshow.TvDescription
import org.ratelog.tvshow.TvShow
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Duration

@Component
class TmdbClient(
    private val generalConfigRepository: GeneralConfigRepository,
    @Value("\${ratelog.tmdb.base-url}") private val baseUrl: String = "https://api.themoviedb.org/3",
    /** Fork (2026-12-06): the app-wide TMDB budget (TmdbLimitsConfig); tests get their own. */
    private val rateLimiter: TmdbRateLimiter = TmdbRateLimiter(maxRequestsPerSecond = 40),
    @Value("\${ratelog.tmdb.search-cache-minutes:10}") searchCacheMinutes: Long = 10,
) {
    /**
     * Fork (2026-12-06): search result pages, kept for a few minutes (key: query, language, page, year), so a repeated
     * search, the next load of a decade or a title looked up again costs no TMDB call. Only successful pages are kept.
     */
    private val movieSearchCache = TtlCache<String, Pair<List<TmdbMovieResponse>, Int>>(Duration.ofMinutes(searchCacheMinutes), SEARCH_CACHE_ENTRIES, Clock.systemUTC())
    private val tvSearchCache = TtlCache<String, Pair<List<TmdbTvShowResponse>, Int>>(Duration.ofMinutes(searchCacheMinutes), SEARCH_CACHE_ENTRIES, Clock.systemUTC())

    private val restClient: RestClient = RestClient.builder()
        .requestInterceptor(org.ratelog.usage.ApiUsageInterceptor(org.ratelog.usage.UsageSource.tmdb))
        .baseUrl(baseUrl)
        .requestFactory(
            JdkClientHttpRequestFactory(
                java.net.http.HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build()
            ).apply {
                setReadTimeout(Duration.ofSeconds(10))
            }
        )
        .build()

    fun searchMovies(query: String, lang: Lang, page: Int = 1): Either<TmdbError, Pair<List<TmdbMovieResponse>, Int>> =
        searchMovies(query, lang, page, year = null)

    /** Fork (2026-11-24): [year] narrows the search to movies released that year (TMDB `primary_release_year`). */
    fun searchMovies(query: String, lang: Lang, page: Int, year: Int?): Either<TmdbError, Pair<List<TmdbMovieResponse>, Int>> {
        if (query.isBlank()) return (emptyList<TmdbMovieResponse>() to 1).right()
        return movieSearchCache.getOrLoad(searchKey(query, lang, page, year)) { either {
            requireApiKey().bind()
            rateLimiter.acquire()

            val response = restClient.get()
                .uri { builder ->
                    // Fork: the query is a URI variable, so `{x}` isn't read as a template and `+` reaches TMDB as `+`.
                    builder.path("/search/movie")
                        .queryParam("api_key", apiKey())
                        .queryParam("language", lang)
                        .queryParam("include_adult", false)
                        .queryParam("page", page)
                        .queryParam("query", "{query}")
                    if (year != null) builder.queryParam("primary_release_year", year)
                    builder.build(mapOf("query" to query))
                }
                .retrieve()
                .body(TmdbSearchResponse::class.java)

            (response?.results ?: emptyList<TmdbMovieResponse>()) to (response?.totalPages ?: 1)
        } }
    }

    fun movieDetails(tmdbId: TmdbId): Either<TmdbError, Movie> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val response = restClient.get()
            .uri { builder ->
                builder.path("/movie/{id}")
                    .queryParam("api_key", apiKey())
                    .queryParam("language", Lang.en)
                    .build(tmdbId.value)
            }
            .retrieve()
            .body(TmdbMovieResponse::class.java)

        ensure(response != null) { TmdbError.MovieNotFound }
        response.toDomain()
    }

    fun searchTvShows(query: String, lang: Lang, page: Int = 1): Either<TmdbError, Pair<List<TmdbTvShowResponse>, Int>> =
        searchTvShows(query, lang, page, year = null)

    /** Fork (2026-11-24): [year] narrows the search to shows first aired that year (TMDB `first_air_date_year`). */
    fun searchTvShows(query: String, lang: Lang, page: Int, year: Int?): Either<TmdbError, Pair<List<TmdbTvShowResponse>, Int>> {
        if (query.isBlank()) return (emptyList<TmdbTvShowResponse>() to 1).right()
        return tvSearchCache.getOrLoad(searchKey(query, lang, page, year)) { either {
            requireApiKey().bind()
            rateLimiter.acquire()

            val response = restClient.get()
                .uri { builder ->
                    // Fork: the query is a URI variable, so `{x}` isn't read as a template and `+` reaches TMDB as `+`.
                    builder.path("/search/tv")
                        .queryParam("api_key", apiKey())
                        .queryParam("language", lang)
                        .queryParam("include_adult", false)
                        .queryParam("page", page)
                        .queryParam("query", "{query}")
                    if (year != null) builder.queryParam("first_air_date_year", year)
                    builder.build(mapOf("query" to query))
                }
                .retrieve()
                .body(TmdbTvShowSearchResponse::class.java)

            (response?.results ?: emptyList<TmdbTvShowResponse>()) to (response?.totalPages ?: 1)
        } }
    }

    fun trendingMovies(lang: Lang): Either<TmdbError, List<TmdbMovieResponse>> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val response = restClient.get()
            .uri { builder ->
                builder.path("/trending/movie/week")
                    .queryParam("api_key", apiKey())
                    .queryParam("language", lang)
                    .build()
            }
            .retrieve()
            .body(TmdbSearchResponse::class.java)

        response?.results ?: emptyList()
    }

    fun trendingTvShows(lang: Lang): Either<TmdbError, List<TmdbTvShowResponse>> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val response = restClient.get()
            .uri { builder ->
                builder.path("/trending/tv/week")
                    .queryParam("api_key", apiKey())
                    .queryParam("language", lang)
                    .build()
            }
            .retrieve()
            .body(TmdbTvShowSearchResponse::class.java)

        response?.results ?: emptyList()
    }

    fun tvShowDetails(tmdbId: TmdbId): Either<TmdbError, TvShow> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val response = restClient.get()
            .uri { builder ->
                builder.path("/tv/{id}")
                    .queryParam("api_key", apiKey())
                    .queryParam("language", Lang.en)
                    .build(tmdbId.value)
            }
            .retrieve()
            .body(TmdbTvShowResponse::class.java)

        ensure(response != null) { TmdbError.TvShowNotFound }
        response.toDomain()
    }

    fun movieTranslations(tmdbId: TmdbId, originalTitle: Title): Either<TmdbError, List<MovieDescription>> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val allowedLanguages = Lang.entries.map { it.name }

        val response = restClient.get()
            .uri { builder ->
                builder.path("/movie/{id}/translations")
                    .queryParam("api_key", apiKey())
                    .build(tmdbId.value)
            }
            .retrieve()
            .body(TmdbTranslationsResponse::class.java)

        response?.translations
            ?.mapNotNull { entry ->
                if (!allowedLanguages.contains(entry.iso6391)) return@mapNotNull null
                val title = entry.data.title?.takeIf { it.isNotBlank() }?.let(::Title)
                    ?: originalTitle

                MovieDescription(
                    id = null,
                    tmdbId = tmdbId,
                    lang = Lang.parse(entry.iso6391),
                    title = title,
                    overview = entry.data.overview?.takeIf { it.isNotBlank() }?.let { Overview(it) },
                )
            }
            ?.groupBy { it.lang }
            ?.map { it.value.first() }
            ?: emptyList()
    }

    fun tvTranslations(tmdbId: TmdbId, originalTitle: Title): Either<TmdbError, List<TvDescription>> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val allowedLanguages = Lang.entries.map { it.name }

        val response = restClient.get()
            .uri { builder ->
                builder.path("/tv/{id}/translations")
                    .queryParam("api_key", apiKey())
                    .build(tmdbId.value)
            }
            .retrieve()
            .body(TmdbTranslationsResponse::class.java)

        response?.translations
            ?.mapNotNull { entry ->
                if (!allowedLanguages.contains(entry.iso6391)) return@mapNotNull null
                val name = entry.data.name?.takeIf { it.isNotBlank() }?.let(::Title)
                    ?: originalTitle

                TvDescription(
                    id = null,
                    tmdbId = tmdbId,
                    lang = Lang.parse(entry.iso6391),
                    name = name,
                    overview = entry.data.overview?.takeIf { it.isNotBlank() }?.let { Overview(it) },
                )
            }
            ?.groupBy { it.lang }
            ?.map { it.value.first() }
            ?: emptyList()
    }

    fun movieWatchProviders(tmdbId: TmdbId, region: WatchRegion): Either<TmdbError, WatchProviders> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val response = restClient.get()
            .uri { builder ->
                builder.path("/movie/{id}/watch/providers")
                    .queryParam("api_key", apiKey())
                    .build(tmdbId.value)
            }
            .retrieve()
            .body(TmdbWatchProvidersResponse::class.java)

        response.toWatchProviders(region)
    }

    fun tvWatchProviders(tmdbId: TmdbId, region: WatchRegion): Either<TmdbError, WatchProviders> = either {
        requireApiKey().bind()
        rateLimiter.acquire()

        val response = restClient.get()
            .uri { builder ->
                builder.path("/tv/{id}/watch/providers")
                    .queryParam("api_key", apiKey())
                    .build(tmdbId.value)
            }
            .retrieve()
            .body(TmdbWatchProvidersResponse::class.java)

        response.toWatchProviders(region)
    }

    private fun TmdbWatchProvidersResponse?.toWatchProviders(region: WatchRegion): WatchProviders {
        val entry = this?.results?.get(region.value) ?: return WatchProviders(region, emptyList(), null)
        val flatrate = entry.flatrate.mapNotNull { p ->
            val logo = p.logoPath?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            WatchProvider(
                id = ProviderId(p.providerId),
                name = ProviderName(p.providerName),
                logoPath = ProviderLogoPath(logo),
            )
        }
        val link = entry.link?.takeIf { it.isNotBlank() }?.let { Url(it) }
        return WatchProviders(region, flatrate, link)
    }

    private fun searchKey(query: String, lang: Lang, page: Int, year: Int?) = "${query.trim().lowercase()}|$lang|$page|${year ?: ""}"

    private fun apiKey(): String =
        generalConfigRepository.findByKey(ConfigKey.TMDB_API_KEY)?.value.orEmpty()

    private fun requireApiKey(): Either<TmdbError, Unit> {
        if (apiKey().isBlank()) {
            return TmdbError.ApiKeyMissing.left()
        }
        return Unit.right()
    }

    companion object {
        /** Per type: about 12 KB a page, so at most a few MB. */
        const val SEARCH_CACHE_ENTRIES = 400
    }
}
