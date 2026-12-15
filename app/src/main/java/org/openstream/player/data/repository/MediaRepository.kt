package org.openstream.player.data.repository

import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogMetadata
import org.openstream.player.core.model.CatalogPage
import org.openstream.player.core.model.CatalogSection
import org.openstream.player.core.model.EpisodeNameInfo
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.PersonDetails
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.core.model.SearchResultBundle
import org.openstream.player.core.model.TorrentEntry
import org.openstream.player.core.model.VideoSourcesBundle

enum class CatalogSourceMode(val title: String) {
    COMPAT_JSON_API("Совместимый JSON API"),
    TMDB_TORZNAB("TMDB API + Torznab")
}

interface MediaRepository {
    suspend fun getCatalogs(): Result<List<CatalogSection>>

    suspend fun getCatalog(
        name: String,
        limit: Int = 96,
        offset: Int = 0,
        filter: CatalogFilter = CatalogFilter()
    ): Result<CatalogPage>

    suspend fun getCatalogMetadata(): Result<CatalogMetadata>

    suspend fun search(
        query: String,
        limit: Int = 40,
        offset: Int = 0,
        ageMin: Int? = null
    ): Result<SearchResultBundle>

    suspend fun searchTorrents(
        query: String,
        sort: String? = null,
        includeScreen: Boolean = false
    ): Result<List<TorrentEntry>>

    suspend fun getMovieDetails(
        id: String,
        type: String? = null,
        countView: Int = 0
    ): Result<MovieDetails>

    suspend fun getEpisodeNames(id: String): Result<List<EpisodeNameInfo>>

    suspend fun getVideoSources(
        movieId: String,
        type: String? = null,
        isSeries: Boolean = false,
        kpId: String? = null,
        imdbId: String? = null,
        includeAlloha: Boolean = true
    ): Result<VideoSourcesBundle>

    suspend fun getTorrents(
        movieId: String,
        type: String? = null,
        sort: String? = null,
        quality: String? = null,
        includeScreen: Boolean = false
    ): Result<List<TorrentEntry>>

    suspend fun getPerson(personId: String): Result<PersonDetails>

    suspend fun resolveStream(
        playbackKey: String,
        forceRefresh: Boolean = false,
        qualityLabel: String? = null,
        staleLink: Boolean = false
    ): Result<ResolvedStream>
}
