package org.openstream.player

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.openstream.player.core.model.DefaultSessionIdProvider
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.data.local.AppDatabase
import org.openstream.player.data.local.AppSettings
import org.openstream.player.data.local.FavoriteFolderEntity
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.LibraryBackupManager
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.network.CommonHeadersInterceptor
import org.openstream.player.data.network.DohDnsResolver
import org.openstream.player.data.network.HttpClientFactory
import org.openstream.player.data.network.MirrorSelector
import org.openstream.player.data.network.PosterLoggingInterceptor
import org.openstream.player.data.offline.OfflineDownloader
import org.openstream.player.data.repository.CompatMediaRepository
import org.openstream.player.data.repository.DirectTorrentAggregator
import org.openstream.player.data.repository.MediaRepository
import org.openstream.player.data.repository.SwitchableMediaRepository
import org.openstream.player.data.repository.TmdbTorznabMediaRepository
import org.openstream.player.data.resolver.AllohaVeoResolver
import org.openstream.player.data.resolver.CdnVideoHubResolver
import org.openstream.player.data.resolver.CollapsResolver
import org.openstream.player.data.resolver.CompositeStreamResolver
import org.openstream.player.data.resolver.HdvbResolver
import org.openstream.player.data.resolver.StreamResolver
import org.openstream.player.data.torrserver.TorrServeClient
import org.openstream.player.data.torrserver.TorrServeEngine
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.data.update.AppUpdateCheckResult
import org.openstream.player.data.update.AppUpdateChecker
import org.openstream.player.data.update.AppUpdateInstaller
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsDataStore = SettingsDataStore(appContext)
    val database = Room.databaseBuilder(
        appContext,
        AppDatabase::class.java,
        "openstream_player.db"
    )
        .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
        .build()
    val libraryDao = database.libraryDao()
    val backupManager = LibraryBackupManager(libraryDao)

    @Volatile
    var currentSettings: AppSettings = AppSettings()
        private set

    val dnsResolver = DohDnsResolver(appContext)
    val mirrorSelector = MirrorSelector(dnsResolver, appContext)

    val baseHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(dnsResolver)
        .addInterceptor(CommonHeadersInterceptor())
        .addInterceptor(mirrorSelector.catalogInterceptor)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val posterHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(dnsResolver)
        .addInterceptor(CommonHeadersInterceptor())
        .addInterceptor(mirrorSelector.catalogInterceptor)
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(PosterLoggingInterceptor())
            }
        }
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val torrServeHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val ipv4HttpClient: OkHttpClient = HttpClientFactory.createIpv4Client(
        baseClient = baseHttpClient,
        delegateDns = dnsResolver
    )

    val sessionIdProvider: SessionIdProvider = DefaultSessionIdProvider(
        initialStrategy = DeviceIdStrategy.PER_SESSION_UUID,
        persistedIdReader = { currentSettings.persistedDeviceId },
        persistedIdWriter = { id ->
            appScope.launch { settingsDataStore.setPersistedDeviceId(id) }
        },
        strategyWriter = { strategy ->
            appScope.launch { settingsDataStore.setDeviceIdStrategy(strategy) }
        }
    )

    val collapsResolver = CollapsResolver(baseHttpClient)
    val hdvbResolver = HdvbResolver(baseHttpClient)
    val cdnVideoHubResolver = CdnVideoHubResolver(baseHttpClient)
    val allohaVeoResolver = AllohaVeoResolver(baseHttpClient, sessionIdProvider)

    val streamResolver: StreamResolver = CompositeStreamResolver(
        collapsResolver = collapsResolver,
        hdvbResolver = hdvbResolver,
        cdnVideoHubResolver = cdnVideoHubResolver,
        allohaVeoResolver = allohaVeoResolver
    )

    val compatMediaRepository = CompatMediaRepository(
        dnsResolver = dnsResolver,
        mirrorSelector = mirrorSelector,
        sessionIdProvider = sessionIdProvider,
        streamResolver = streamResolver,
        collapsResolver = collapsResolver,
        extendedTorrentsProvider = { currentSettings.extendedTorrentsEnabled }
    )

    val directTorrentAggregator = DirectTorrentAggregator(
        httpClient = baseHttpClient,
        indexerUrlProvider = { currentSettings.torznabUrl },
        indexerApiKeyProvider = { currentSettings.torznabApiKey }
    )

    val tmdbTorznabMediaRepository = TmdbTorznabMediaRepository(
        httpClient = baseHttpClient,
        streamResolver = streamResolver,
        collapsResolver = collapsResolver,
        tmdbApiKeyProvider = { currentSettings.tmdbApiKey },
        torznabUrlProvider = { currentSettings.torznabUrl },
        torznabApiKeyProvider = { currentSettings.torznabApiKey }
    )

    val mediaRepository: MediaRepository = SwitchableMediaRepository(
        compatRepository = compatMediaRepository,
        tmdbTorznabRepository = tmdbTorznabMediaRepository,
        modeProvider = { currentSettings.catalogSourceMode }
    )

    val torrServeEngine = TorrServeEngine(appContext)
    val torrServeClient = TorrServeClient(torrServeHttpClient)
    val torrServeManager = TorrServeManager(
        context = appContext,
        engine = torrServeEngine,
        client = torrServeClient,
        settingsDataStore = settingsDataStore
    )

    val offlineDownloader = OfflineDownloader(
        context = appContext,
        dao = database.offlineDownloadDao(),
        httpClient = baseHttpClient,
        mediaRepository = mediaRepository,
        torrServeManager = torrServeManager
    )

    val appUpdateChecker = AppUpdateChecker()
    val appUpdateInstaller = AppUpdateInstaller(appContext)

    private val _availableUpdateFlow = MutableStateFlow<AppUpdateCheckResult.UpdateAvailable?>(null)
    val availableUpdateFlow: StateFlow<AppUpdateCheckResult.UpdateAvailable?> =
        _availableUpdateFlow.asStateFlow()

    fun dismissAvailableUpdate() {
        _availableUpdateFlow.value = null
    }

    fun snoozeAvailableUpdate() {
        _availableUpdateFlow.value = null
        appScope.launch {
            settingsDataStore.snoozeUpdateFor24Hours()
        }
    }

    init {
        appScope.launch {
            val initialSettings = runCatching { settingsDataStore.settingsFlow.first() }.getOrNull()
                ?: return@launch
            if (!initialSettings.autoCheckUpdatesEnabled) return@launch
            val now = System.currentTimeMillis()
            if (!AppUpdateChecker.shouldRunAutoCheck(
                    lastCheckAtMs = initialSettings.lastUpdateCheckAtMs,
                    nowMs = now,
                    snoozedUntilMs = initialSettings.updateSnoozedUntilMs,
                    intervalMs = SettingsDataStore.UPDATE_CHECK_INTERVAL_MS
                )
            ) {
                return@launch
            }
            val result = appUpdateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
            if (result !is AppUpdateCheckResult.Error) {
                settingsDataStore.setLastUpdateCheckAtMs(now)
            }
            if (result is AppUpdateCheckResult.UpdateAvailable) {
                _availableUpdateFlow.value = result
            }
        }
        appScope.launch {
            if (libraryDao.getFoldersOnce().none { it.id == FavoriteItemEntity.DEFAULT_FOLDER_ID }) {
                libraryDao.upsertFolder(
                    FavoriteFolderEntity(
                        id = FavoriteItemEntity.DEFAULT_FOLDER_ID,
                        name = "Избранное",
                        createdAt = 0L
                    )
                )
            }
        }

        appScope.launch {
            settingsDataStore.settingsFlow
                .distinctUntilChanged()
                .collect { settings ->
                    val mirrorChanged = settings.preferredMirror != currentSettings.preferredMirror
                    val mirrorsSourceChanged = settings.mirrorsSourceUrl != currentSettings.mirrorsSourceUrl
                    val cachedMirrorsChanged = settings.cachedMirrorsJson != currentSettings.cachedMirrorsJson
                    currentSettings = settings
                    dnsResolver.mode = settings.dohMode
                    if (mirrorsSourceChanged || settings.mirrorsSourceUrl.isNotBlank()) {
                        mirrorSelector.setMirrorsSourceUrl(settings.mirrorsSourceUrl.ifBlank { null })
                    }
                    val cacheApplied = if (cachedMirrorsChanged && settings.cachedMirrorsJson.isNotBlank()) {
                        mirrorSelector.applyCachedMirrorsJson(settings.cachedMirrorsJson)
                    } else {
                        false
                    }
                    mirrorSelector.setPinnedMirror(settings.preferredMirror)
                    if (sessionIdProvider.strategy.value != settings.deviceIdStrategy) {
                        sessionIdProvider.setStrategy(settings.deviceIdStrategy)
                    }
                    if (settings.useExternalTorrServer && settings.externalTorrServerUrl.isNotBlank()) {
                        torrServeClient.baseUrl = settings.externalTorrServerUrl
                    } else {
                        torrServeClient.baseUrl = TorrServeEngine.LOCAL_BASE_URL
                    }
                    if (mirrorChanged || cacheApplied) {
                        compatMediaRepository.refreshApiClient()
                    }
                }
        }
    }
}
