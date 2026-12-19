package org.openstream.player.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
import org.openstream.player.data.repository.CatalogSourceMode
import org.openstream.player.data.repository.CompatMediaRepository
import org.openstream.player.data.torrserver.TorrServeClient
import org.openstream.player.data.torrserver.TorrServeEngine
import org.openstream.player.data.torrserver.TorrServeManager
import org.openstream.player.data.torrserver.TorrServeStatus
import java.io.InputStream
import java.io.OutputStream

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val homeSections: List<HomeSectionConfig> = HomeSectionConfigCodec.defaultList(),
    val torrStatus: TorrServeStatus = TorrServeStatus.Stopped,
    val currentDeviceId: String = "",
    val externalPingResult: String? = null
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
    private val compatRepository: CompatMediaRepository
) : ViewModel() {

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
                torrServeEngine.status
            ) { settings, homeSections, torrStatus ->
                _uiState.value.copy(
                    settings = settings,
                    homeSections = homeSections,
                    torrStatus = torrStatus,
                    currentDeviceId = sessionIdProvider.currentSessionId()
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

    fun setPreferredMirror(host: String?) = launchEdit {
        settingsDataStore.setPreferredMirror(host)
        compatRepository.refreshApiClient()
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
