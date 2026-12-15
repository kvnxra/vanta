package org.openstream.player.data.network

import com.google.gson.JsonElement
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TmdbApiService {

    @GET("trending/all/week")
    suspend fun getTrending(
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU",
        @Query("page") page: Int = 1
    ): JsonElement

    @GET("discover/movie")
    suspend fun discoverMovies(
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU",
        @Query("page") page: Int = 1,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("primary_release_date.gte") dateGte: String? = null,
        @Query("primary_release_date.lte") dateLte: String? = null,
        @Query("vote_average.gte") ratingGte: Float? = null,
        @Query("with_genres") genres: String? = null
    ): JsonElement

    @GET("discover/tv")
    suspend fun discoverTv(
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU",
        @Query("page") page: Int = 1,
        @Query("sort_by") sortBy: String = "popularity.desc",
        @Query("first_air_date.gte") dateGte: String? = null,
        @Query("first_air_date.lte") dateLte: String? = null,
        @Query("vote_average.gte") ratingGte: Float? = null,
        @Query("with_genres") genres: String? = null
    ): JsonElement

    @GET("genre/movie/list")
    suspend fun getMovieGenres(
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU"
    ): JsonElement

    @GET("search/multi")
    suspend fun searchMulti(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("language") language: String = "ru-RU",
        @Query("page") page: Int = 1
    ): JsonElement

    @GET("movie/{id}")
    suspend fun getMovieDetails(
        @Path("id") id: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU",
        @Query("append_to_response") append: String = "credits,videos,recommendations,external_ids"
    ): JsonElement

    @GET("tv/{id}")
    suspend fun getTvDetails(
        @Path("id") id: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU",
        @Query("append_to_response") append: String = "credits,videos,recommendations,external_ids"
    ): JsonElement

    @GET("tv/{id}/season/{season}")
    suspend fun getTvSeason(
        @Path("id") id: String,
        @Path("season") season: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU"
    ): JsonElement

    @GET("person/{id}")
    suspend fun getPersonDetails(
        @Path("id") id: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "ru-RU",
        @Query("append_to_response") append: String = "combined_credits"
    ): JsonElement
}
