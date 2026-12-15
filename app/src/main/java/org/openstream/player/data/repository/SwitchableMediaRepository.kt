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

class SwitchableMediaRepository(
    private val compatRepository: CompatMediaRepository,
    private val tmdbTorznabRepository: TmdbTorznabMediaRepository,
    private val modeProvider: () -> CatalogSourceMode
) : MediaRepository {

    private fun active(): MediaRepository = when (modeProvider()) {
        CatalogSourceMode.COMPAT_JSON_API -> compatRepository
        CatalogSourceMode.TMDB_TORZNAB -> tmdbTorznabRepository
    }

    override suspend fun getCatalogs(): Result<List<CatalogSection>> =
        active().getCatalogs()

    override suspend fun getCatalog(
        name: String,
        limit: Int,
        offset: Int,
        filter: CatalogFilter
    ): Result<CatalogPage> = active().getCatalog(name, limit, offset, filter)

    override suspend fun getCatalogMetadata(): Result<CatalogMetadata> =
        active().getCatalogMetadata()

    override suspend fun search(
        query: String,
        limit: Int,
        offset: Int,
        ageMin: Int?
    ): Result<SearchResultBundle> = active().search(query, limit, offset, ageMin)

    override suspend fun searchTorrents(
        query: String,
        sort: String?,
        includeScreen: Boolean
    ): Result<List<TorrentEntry>> = active().searchTorrents(query, sort, includeScreen)

    override suspend fun getMovieDetails(
        id: String,
        type: String?,
        countView: Int
    ): Result<MovieDetails> = active().getMovieDetails(id, type, countView)

    override suspend fun getEpisodeNames(id: String): Result<List<EpisodeNameInfo>> =
        active().getEpisodeNames(id)

    override suspend fun getVideoSources(
        movieId: String,
        type: String?,
        isSeries: Boolean,
        kpId: String?,
        imdbId: String?,
        includeAlloha: Boolean
    ): Result<VideoSourcesBundle> =
        active().getVideoSources(movieId, type, isSeries, kpId, imdbId, includeAlloha)

    override suspend fun getTorrents(
        movieId: String,
        type: String?,
        sort: String?,
        quality: String?,
        includeScreen: Boolean
    ): Result<List<TorrentEntry>> =
        active().getTorrents(movieId, type, sort, quality, includeScreen)

    override suspend fun getPerson(personId: String): Result<PersonDetails> =
        active().getPerson(personId)

    override suspend fun resolveStream(
        playbackKey: String,
        forceRefresh: Boolean,
        qualityLabel: String?,
        staleLink: Boolean
    ): Result<ResolvedStream> =
        active().resolveStream(playbackKey, forceRefresh, qualityLabel, staleLink)
}
