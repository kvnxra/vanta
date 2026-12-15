package org.openstream.player.data.torrserver

import android.content.Context
import kotlinx.coroutines.flow.first
import org.openstream.player.data.local.AppSettings
import org.openstream.player.data.local.SettingsDataStore

class TorrServeManager(
    private val context: Context,
    val engine: TorrServeEngine,
    val client: TorrServeClient,
    private val settingsDataStore: SettingsDataStore
) {
    suspend fun ensureReady(): Result<String> {
        val settings = settingsDataStore.settingsFlow.first()
        return ensureReadyWithSettings(settings)
    }

    suspend fun ensureReadyWithSettings(settings: AppSettings): Result<String> {
        if (settings.useExternalTorrServer) {
            val extUrl = settings.externalTorrServerUrl.trim().trimEnd('/')
            if (extUrl.isBlank()) {
                return Result.failure(IllegalStateException("Не указан адрес внешнего TorrServer"))
            }
            client.baseUrl = extUrl
            val ok = client.echo(extUrl)
            if (!ok) {
                return Result.failure(IllegalStateException("Внешний TorrServer ($extUrl) недоступен"))
            }
            client.updateSettings(settings.torrBufferSizeMb, context)
            return Result.success(extUrl)
        }

        val started = engine.start()
        if (started.isSuccess) {
            client.baseUrl = TorrServeEngine.LOCAL_BASE_URL
            runCatching { TorrentKeepAliveService.start(context) }
            client.updateSettings(settings.torrBufferSizeMb, context)
            return started
        }
        if (engine.status.value == TorrServeStatus.BinaryMissing) {
            val nativeDir = context.applicationInfo.nativeLibraryDir ?: "nativeLibraryDir"
            return Result.failure(
                IllegalStateException(
                    "Встроенный TorrServer (libtorrserver.so) не найден в $nativeDir. " +
                        "Соберите APK с библиотекой arm64-v8a или включите внешний TorrServer в Настройках."
                )
            )
        }
        return started
    }

    suspend fun ensureLocalAutoStartIfConfigured(): Result<String>? {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.useExternalTorrServer) return null
        return ensureReadyWithSettings(settings)
    }

    fun isLocalBinaryPresent(): Boolean = engine.resolveNativeBinary() != null

    suspend fun stopLocal() {
        TorrentKeepAliveService.stop(context)
        engine.stop()
    }
}
