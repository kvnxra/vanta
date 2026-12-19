package org.openstream.player.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.openstream.player.AppContainer
import org.openstream.player.ui.screens.catalog.CatalogViewModel
import org.openstream.player.ui.screens.detail.MovieDetailViewModel
import org.openstream.player.ui.screens.detail.PersonViewModel
import org.openstream.player.ui.screens.inspector.SourceInspectorViewModel
import org.openstream.player.ui.screens.library.LibraryViewModel
import org.openstream.player.ui.screens.search.SearchViewModel
import org.openstream.player.ui.screens.settings.SettingsViewModel

class AppViewModelFactory(
    private val container: AppContainer,
    private val movieId: String = "",
    private val mediaType: String = "movie",
    private val personId: String = "",
    private val movieTitle: String = ""
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(CatalogViewModel::class.java) ->
                CatalogViewModel(
                    repository = container.mediaRepository,
                    compatRepository = container.compatMediaRepository,
                    libraryDao = container.libraryDao,
                    settingsDataStore = container.settingsDataStore
                ) as T

            modelClass.isAssignableFrom(SearchViewModel::class.java) ->
                SearchViewModel(
                    repository = container.mediaRepository,
                    directTorrentAggregator = container.directTorrentAggregator,
                    libraryDao = container.libraryDao,
                    settingsDataStore = container.settingsDataStore,
                    torrServeManager = container.torrServeManager,
                    offlineDownloader = container.offlineDownloader
                ) as T

            modelClass.isAssignableFrom(MovieDetailViewModel::class.java) ->
                MovieDetailViewModel(
                    movieId = movieId,
                    mediaType = mediaType,
                    repository = container.mediaRepository,
                    directTorrentAggregator = container.directTorrentAggregator,
                    libraryDao = container.libraryDao,
                    settingsDataStore = container.settingsDataStore,
                    sessionIdProvider = container.sessionIdProvider,
                    torrServeManager = container.torrServeManager,
                    offlineDownloader = container.offlineDownloader
                ) as T

            modelClass.isAssignableFrom(PersonViewModel::class.java) ->
                PersonViewModel(
                    personId = personId,
                    repository = container.mediaRepository
                ) as T

            modelClass.isAssignableFrom(LibraryViewModel::class.java) ->
                LibraryViewModel(
                    libraryDao = container.libraryDao,
                    downloadDao = container.database.offlineDownloadDao(),
                    offlineDownloader = container.offlineDownloader
                ) as T

            modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                SettingsViewModel(
                    settingsDataStore = container.settingsDataStore,
                    sessionIdProvider = container.sessionIdProvider,
                    torrServeManager = container.torrServeManager,
                    torrServeEngine = container.torrServeEngine,
                    torrServeClient = container.torrServeClient,
                    backupManager = container.backupManager,
                    compatRepository = container.compatMediaRepository
                ) as T

            modelClass.isAssignableFrom(SourceInspectorViewModel::class.java) ->
                SourceInspectorViewModel(
                    initialMovieId = movieId.takeIf { it.isNotBlank() },
                    initialMediaType = mediaType,
                    initialTitle = movieTitle.takeIf { it.isNotBlank() },
                    settingsDataStore = container.settingsDataStore,
                    sessionIdProvider = container.sessionIdProvider,
                    compatRepository = container.compatMediaRepository,
                    mediaRepository = container.mediaRepository,
                    allohaVeoResolver = container.allohaVeoResolver,
                    collapsResolver = container.collapsResolver,
                    hdvbResolver = container.hdvbResolver,
                    cdnVideoHubResolver = container.cdnVideoHubResolver,
                    directTorrentAggregator = container.directTorrentAggregator,
                    torrServeManager = container.torrServeManager
                ) as T

            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
