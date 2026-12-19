package org.openstream.player.data.torrserver

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.openstream.player.data.local.AppSettings
import org.openstream.player.data.local.SettingsDataStore

class TorrServeManager(
    private val context: Context,
    val engine: TorrServeEngine,
    val client: TorrServeClient,
    private val settingsDataStore: SettingsDataStore
) {
    suspend fun ensureReady(): Result<String> = withContext(Dispatchers.IO) {
        val settings = settingsDataStore.settingsFlow.first()
        ensureReadyWithSettings(settings)
    }

    suspend fun ensureReadyWithSettings(settings: AppSettings): Result<String> = withContext(Dispatchers.IO) {
        if (settings.useExternalTorrServer) {
            val extUrl = settings.externalTorrServerUrl.trim().trimEnd('/')
            if (extUrl.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Не указан адрес внешнего TorrServer"))
            }
            client.baseUrl = extUrl
            val ok = client.echo(extUrl)
            if (!ok) {
                return@withContext Result.failure(IllegalStateException("Внешний TorrServer ($extUrl) недоступен"))
            }
            client.updateSettings(settings.torrBufferSizeMb, context)
            return@withContext Result.success(extUrl)
        }

        val started = engine.start()
        if (started.isSuccess) {
            client.baseUrl = TorrServeEngine.LOCAL_BASE_URL
            runCatching { TorrentKeepAliveService.start(context) }
            client.updateSettings(settings.torrBufferSizeMb, context)
            return@withContext started
        }
        if (engine.status.value == TorrServeStatus.BinaryMissing) {
            val nativeDir = context.applicationInfo.nativeLibraryDir ?: "nativeLibraryDir"
            return@withContext Result.failure(
                IllegalStateException(
                    "Встроенный TorrServer (libtorrserver.so) не найден в $nativeDir. " +
                        "Соберите APK с библиотекой arm64-v8a или включите внешний TorrServer в Настройках."
                )
            )
        }
        started
    }

    suspend fun checkLocalAvailabilityWithoutStart(): String? = withContext(Dispatchers.IO) {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.useExternalTorrServer) {
            return@withContext if (settings.externalTorrServerUrl.trim().isBlank()) {
                "Не указан адрес внешнего TorrServer"
            } else {
                null
            }
        }
        if (!isLocalBinaryPresent()) {
            val nativeDir = context.applicationInfo.nativeLibraryDir ?: "nativeLibraryDir"
            return@withContext "Встроенный TorrServer (libtorrserver.so) не найден в $nativeDir. " +
                "Соберите APK с библиотекой arm64-v8a или включите внешний TorrServer в Настройках."
        }
        null
    }

    fun isLocalBinaryPresent(): Boolean = engine.resolveNativeBinary() != null

    suspend fun stopLocal() = withContext(Dispatchers.IO) {
        runCatching { TorrentKeepAliveService.stop(context) }
        engine.stop()
    }
}
