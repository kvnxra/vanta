package org.openstream.player.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.openstream.player.BuildConfig
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.data.local.AppSettings
import org.openstream.player.data.local.DecoderPreference
import org.openstream.player.data.local.HomeSectionConfig
import org.openstream.player.data.local.HomeSectionConfigCodec
import org.openstream.player.data.local.HomeSectionId
import org.openstream.player.data.local.LibraryBackupManager
import org.openstream.player.data.local.SettingsDataStore
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.network.MirrorSelector
import org.openstream.player.data.repository.CatalogSourceMode
import org.openstream.player.data.repository.CompatMediaRepository
import org.openstream.player.data.torrserver.TorrServeClient
import org.openstream.player.data.torrserver.TorrServeEngine
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.data.torrserver.TorrServeStatus
import org.openstream.player.data.update.AppUpdateCheckResult
import org.openstream.player.data.update.AppUpdateChecker
import org.openstream.player.data.update.AppUpdateInstaller
import org.openstream.player.data.update.UpdateDownloadState
import java.io.File
import java.io.InputStream
import java.io.OutputStream

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val homeSections: List<HomeSectionConfig> = HomeSectionConfigCodec.defaultList(),
    val torrStatus: TorrServeStatus = TorrServeStatus.Stopped,
    val currentDeviceId: String = "",
    val externalPingResult: String? = null,
    val availableMirrors: List<String> = MirrorSelector.CATALOG_MIRRORS,
    val isRefreshingMirrors: Boolean = false,
    val mirrorsStatusMessage: String? = null,
    val isCheckingUpdates: Boolean = false,
    val updateCheckResult: AppUpdateCheckResult? = null,
    val updateDownloadState: UpdateDownloadState = UpdateDownloadState.Idle
)

sealed interface SettingsEffect {
    data class Toast(val message: String) : SettingsEffect
}

class SettingsViewModel(
    private val settingsDataStore: SettingsDataStore,
    private val sessionIdProvider: SessionIdProvider,
    private val torrServeManager: TorrServeManager,
    private val torrServeEngine: TorrServeEngine,
    private val torrServeClient: TorrServeClient,
    private val backupManager: LibraryBackupManager,
    private val compatRepository: CompatMediaRepository,
    private val appUpdateChecker: AppUpdateChecker,
    private val appUpdateInstaller: AppUpdateInstaller
) : ViewModel() {

    private var updateDownloadJob: Job? = null

    private val _uiState = MutableStateFlow(
        SettingsUiState(currentDeviceId = sessionIdProvider.currentSessionId())
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            settingsDataStore.ensureHomeSectionsLoaded()
            combine(
                settingsDataStore.settingsFlow,
                settingsDataStore.homeSectionsFlow,
                torrServeEngine.status,
                compatRepository.catalogMirrorsFlow,
                appUpdateInstaller.downloadState
            ) { settings, homeSections, torrStatus, mirrors, downloadState ->
                _uiState.value.copy(
                    settings = settings,
                    homeSections = homeSections,
                    torrStatus = torrStatus,
                    currentDeviceId = sessionIdProvider.currentSessionId(),
                    availableMirrors = mirrors,
                    updateDownloadState = downloadState
                )
            }.collect { next ->
                _uiState.value = next
            }
        }
    }

    fun toggleHomeSection(id: HomeSectionId, enabled: Boolean) = launchEdit {
        settingsDataStore.toggleHomeSection(id, enabled)
    }

    fun moveHomeSectionUp(id: HomeSectionId) = launchEdit {
        settingsDataStore.moveHomeSectionUp(id)
    }

    fun moveHomeSectionDown(id: HomeSectionId) = launchEdit {
        settingsDataStore.moveHomeSectionDown(id)
    }

    fun resetHomeSections() = launchEdit {
        settingsDataStore.resetHomeSections()
        _effects.send(SettingsEffect.Toast("Порядок секций сброшен"))
    }

    fun setDynamicColor(enabled: Boolean) = launchEdit {
        settingsDataStore.setDynamicColor(enabled)
    }

    fun setUseExternalPlayer(enabled: Boolean) = launchEdit {
        settingsDataStore.setUseExternalPlayer(enabled)
    }

    fun setDecoderPreference(pref: DecoderPreference) = launchEdit {
        settingsDataStore.setDecoderPreference(pref)
    }

    fun setAutoSkipAds(enabled: Boolean) = launchEdit {
        settingsDataStore.setAutoSkipAds(enabled)
    }

    fun setAlwaysShowClock(enabled: Boolean) = launchEdit {
        settingsDataStore.setAlwaysShowClock(enabled)
    }

    fun setShowTorrentPeers(enabled: Boolean) = launchEdit {
        settingsDataStore.setShowTorrentPeers(enabled)
    }

    fun setShowTorrentSeeds(enabled: Boolean) = launchEdit {
        settingsDataStore.setShowTorrentSeeds(enabled)
    }

    fun setShowTorrentSpeed(enabled: Boolean) = launchEdit {
        settingsDataStore.setShowTorrentSpeed(enabled)
    }

    fun setShowTorrentBuffer(enabled: Boolean) = launchEdit {
        settingsDataStore.setShowTorrentBuffer(enabled)
    }

    fun setAutoCheckUpdatesEnabled(enabled: Boolean) = launchEdit {
        settingsDataStore.setAutoCheckUpdatesEnabled(enabled)
    }

    fun checkForUpdates() {
        if (_uiState.value.isCheckingUpdates) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdates = true) }
            val result = appUpdateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
            if (result !is AppUpdateCheckResult.Error) {
                settingsDataStore.setLastUpdateCheckAtMs(System.currentTimeMillis())
            }
            _uiState.update {
                it.copy(
                    isCheckingUpdates = false,
                    updateCheckResult = result
                )
            }
        }
    }

    fun dismissUpdateDialog() {
        if (_uiState.value.updateDownloadState !is UpdateDownloadState.Downloading) {
            appUpdateInstaller.resetState()
        }
        _uiState.update { it.copy(updateCheckResult = null) }
    }

    fun snoozeUpdateFor24Hours() = launchEdit {
        settingsDataStore.snoozeUpdateFor24Hours()
        _uiState.update { it.copy(updateCheckResult = null) }
        _effects.send(SettingsEffect.Toast("Напоминание об обновлении отложено на 24 часа"))
    }

    fun downloadAndInstallUpdate(context: Context, update: AppUpdateCheckResult.UpdateAvailable) {
        if (_uiState.value.updateDownloadState is UpdateDownloadState.Downloading) return
        val appCtx = context.applicationContext
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            appUpdateInstaller.downloadApk(
                apkUrl = update.apkUrl,
                versionName = update.latestVersion,
                expectedSizeBytes = update.apkSizeBytes
            ).onSuccess { apkFile ->
                val started = appUpdateInstaller.installApk(appCtx, apkFile)
                if (!started && !appUpdateInstaller.canInstallPackages()) {
                    _effects.send(
                        SettingsEffect.Toast("Разрешите установку из этого источника и нажмите «Установить»")
                    )
                }
            }.onFailure { err ->
                _effects.send(SettingsEffect.Toast(err.message ?: "Не удалось скачать обновление"))
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        appUpdateInstaller.cancelDownload()
    }

    fun installDownloadedUpdate(context: Context, filePath: String) {
        val started = appUpdateInstaller.installApk(context, File(filePath))
        if (!started && !appUpdateInstaller.canInstallPackages()) {
            viewModelScope.launch {
                _effects.send(
                    SettingsEffect.Toast("Разрешите установку из этого источника и повторите")
                )
            }
        }
    }

    fun setUseExternalTorrServer(enabled: Boolean) = launchEdit {
        settingsDataStore.setUseExternalTorrServer(enabled)
        if (enabled) torrServeManager.stopLocal()
    }

    fun setExternalTorrServerUrl(url: String) = launchEdit {
        settingsDataStore.setExternalTorrServerUrl(url)
    }

    fun testExternalTorrServer(url: String) {
        viewModelScope.launch {
            val clean = url.trim().trimEnd('/')
            settingsDataStore.setExternalTorrServerUrl(clean)
            val ok = torrServeClient.echo(clean)
            _uiState.update {
                it.copy(externalPingResult = if (ok) "Доступен (/echo OK)" else "Не отвечает")
            }
        }
    }

    fun setTorrBufferSizeMb(mb: Int) = launchEdit {
        settingsDataStore.setTorrBufferSizeMb(mb)
    }

    fun startLocalTorrServer() {
        viewModelScope.launch {
            torrServeManager.ensureReady().fold(
                onSuccess = { _effects.send(SettingsEffect.Toast("TorrServer запущен на $it")) },
                onFailure = { _effects.send(SettingsEffect.Toast(it.message ?: "Ошибка запуска")) }
            )
        }
    }

    fun stopLocalTorrServer() {
        viewModelScope.launch {
            torrServeManager.stopLocal()
            _effects.send(SettingsEffect.Toast("TorrServer остановлен"))
        }
    }

    fun setAgeMinFilter(ageMin: Int?) = launchEdit {
        settingsDataStore.setAgeMinFilter(ageMin)
    }

    fun setHideScreenOnly(hide: Boolean) = launchEdit {
        settingsDataStore.setHideScreenOnly(hide)
    }

    fun setExtendedTorrentsEnabled(enabled: Boolean) = launchEdit {
        settingsDataStore.setExtendedTorrentsEnabled(enabled)
    }

    fun saveBackupIndexer(torznabUrl: String, torznabApiKey: String) = launchEdit {
        settingsDataStore.setBackupIndexerConfig(torznabUrl, torznabApiKey)
        _effects.send(SettingsEffect.Toast("Резервный индексатор сохранён"))
    }

    fun setDohMode(mode: DohMode) = launchEdit {
        settingsDataStore.setDohMode(mode)
    }

    fun setAutoDohEnabled(enabled: Boolean) = setDohMode(
        if (enabled) DohMode.AUTO_RACE else DohMode.SYSTEM_ONLY
    )

    fun setPreferredMirror(host: String?) = launchEdit {
        settingsDataStore.setPreferredMirror(host)
        compatRepository.refreshApiClient()
    }

    fun saveMirrorsSourceUrl(url: String) = launchEdit {
        val clean = url.trim()
        if (clean.isNotEmpty() &&
            !clean.startsWith("https://", ignoreCase = true) &&
            !clean.startsWith("http://", ignoreCase = true)
        ) {
            _effects.send(SettingsEffect.Toast("Укажите URL с http:// или https://"))
            return@launchEdit
        }
        settingsDataStore.setMirrorsSourceUrl(clean)
        compatRepository.applyMirrorsSourceUrl(clean.ifBlank { null })
        _effects.send(
            SettingsEffect.Toast(
                if (clean.isEmpty()) "Используется адрес mirrors.json по умолчанию"
                else "URL списка зеркал сохранён"
            )
        )
    }

    fun resetMirrorsSourceUrl() = launchEdit {
        settingsDataStore.setMirrorsSourceUrl("")
        compatRepository.applyMirrorsSourceUrl(null)
        _effects.send(SettingsEffect.Toast("URL сброшен к значению по умолчанию"))
    }

    fun refreshMirrorsNow(sourceUrlInput: String? = null) {
        if (_uiState.value.isRefreshingMirrors) return
        viewModelScope.launch {
            if (sourceUrlInput != null) {
                val clean = sourceUrlInput.trim()
                if (clean.isNotEmpty() &&
                    !clean.startsWith("https://", ignoreCase = true) &&
                    !clean.startsWith("http://", ignoreCase = true)
                ) {
                    _effects.send(SettingsEffect.Toast("Укажите URL с http:// или https://"))
                    return@launch
                }
                if (clean != _uiState.value.settings.mirrorsSourceUrl) {
                    settingsDataStore.setMirrorsSourceUrl(clean)
                }
                compatRepository.applyMirrorsSourceUrl(clean.ifBlank { null })
            }
            _uiState.update { it.copy(isRefreshingMirrors = true, mirrorsStatusMessage = "Обновление списка зеркал…") }
            val result = compatRepository.refreshMirrors()
            if (result.success) {
                result.rawMirrorsJson?.let { raw ->
                    settingsDataStore.saveCachedMirrors(raw, System.currentTimeMillis())
                }
                val signingNote = if (result.requiresSigning) " · API требует подпись" else ""
                val msg = "Зеркал: ${result.mirrorsCount}${result.version?.let { " · v$it" }.orEmpty()}$signingNote"
                _uiState.update { it.copy(isRefreshingMirrors = false, mirrorsStatusMessage = msg) }
                _effects.send(SettingsEffect.Toast("Зеркала обновлены ($msg)"))
            } else {
                val err = result.errorMessage ?: "Не удалось обновить зеркала"
                _uiState.update { it.copy(isRefreshingMirrors = false, mirrorsStatusMessage = err) }
                _effects.send(SettingsEffect.Toast(err))
            }
        }
    }

    fun setDeviceIdStrategy(strategy: DeviceIdStrategy) = launchEdit {
        sessionIdProvider.setStrategy(strategy)
        settingsDataStore.setDeviceIdStrategy(strategy)
        _uiState.update { it.copy(currentDeviceId = sessionIdProvider.currentSessionId()) }
    }

    fun rotateDeviceIdNow() {
        val next = sessionIdProvider.rotateSessionId()
        _uiState.update { it.copy(currentDeviceId = next) }
        viewModelScope.launch {
            _effects.send(SettingsEffect.Toast("Обновлён X-Device-Id"))
        }
    }

    fun setCatalogSourceMode(mode: CatalogSourceMode) = launchEdit {
        settingsDataStore.setCatalogSourceMode(mode)
    }

    fun saveTmdbConfig(apiKey: String, torznabUrl: String, torznabApiKey: String) = launchEdit {
        settingsDataStore.setTmdbConfig(apiKey, torznabUrl, torznabApiKey)
        _effects.send(SettingsEffect.Toast("Настройки TMDB/Torznab сохранены"))
    }

    fun maxBufferMb(context: Context): Int = TorrServeClient.maxBufferSizeMb(context)

    fun exportLibrary(outputStream: OutputStream) {
        viewModelScope.launch {
            backupManager.exportToJson(outputStream).fold(
                onSuccess = { payload ->
                    _effects.send(
                        SettingsEffect.Toast(
                            "Экспортировано: избр. ${payload.favorites.size}, серий ${payload.episodeWatches.size}"
                        )
                    )
                },
                onFailure = {
                    _effects.send(SettingsEffect.Toast("Ошибка экспорта: ${it.message}"))
                }
            )
        }
    }

    fun importLibrary(inputStream: InputStream) {
        viewModelScope.launch {
            backupManager.importFromJson(inputStream).fold(
                onSuccess = { sum ->
                    _effects.send(
                        SettingsEffect.Toast(
                            "Импорт: папок ${sum.foldersCount}, избр. ${sum.favoritesCount}, серий ${sum.episodesCount}"
                        )
                    )
                },
                onFailure = {
                    _effects.send(SettingsEffect.Toast("Ошибка импорта: ${it.message}"))
                }
            )
        }
    }

    private inline fun launchEdit(crossinline block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
