package org.openstream.player.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.ui.components.safeStartActivity
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@Immutable
sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState

    @Immutable
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val progress: Float?
    ) : UpdateDownloadState

    @Immutable
    data class ReadyToInstall(val filePath: String) : UpdateDownloadState

    @Immutable
    data class Error(val message: String) : UpdateDownloadState
}

class AppUpdateInstaller(
    private val context: Context,
    private val httpClient: OkHttpClient = defaultDownloadClient()
) {
    private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

    private val activeCall = AtomicReference<Call?>(null)
    private var activeJob: Job? = null

    private val updatesDir: File
        get() = File(context.cacheDir, UPDATES_DIR_NAME)

    fun resetState() {
        _downloadState.value = UpdateDownloadState.Idle
    }

    fun cancelDownload() {
        activeCall.getAndSet(null)?.cancel()
        activeJob?.cancel()
        activeJob = null
        cleanupPartFiles()
        _downloadState.value = UpdateDownloadState.Idle
    }

    suspend fun downloadApk(
        apkUrl: String,
        versionName: String,
        expectedSizeBytes: Long = 0L
    ): Result<File> = withContext(Dispatchers.IO) {
        if (apkUrl.isBlank()) {
            val msg = "Ссылка на APK отсутствует"
            _downloadState.value = UpdateDownloadState.Error(msg)
            return@withContext Result.failure(IllegalArgumentException(msg))
        }

        activeCall.getAndSet(null)?.cancel()
        cleanupOldApks()

        val dir = updatesDir
        if (!dir.exists() && !dir.mkdirs()) {
            val msg = "Не удалось создать папку для загрузки обновления"
            _downloadState.value = UpdateDownloadState.Error(msg)
            return@withContext Result.failure(IOException(msg))
        }

        val safeVersion = versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val partFile = File(dir, "vanta-v$safeVersion.apk.part")
        val targetFile = File(dir, "vanta-v$safeVersion-release.apk")

        _downloadState.value = UpdateDownloadState.Downloading(
            downloadedBytes = 0L,
            totalBytes = expectedSizeBytes.coerceAtLeast(0L),
            progress = null
        )

        val request = Request.Builder()
            .url(apkUrl)
            .header("Accept", "application/vnd.android.package-archive,application/octet-stream,*/*")
            .get()
            .build()

        try {
            coroutineScope {
                activeJob = coroutineContext[Job]
                val call = httpClient.newCall(request)
                activeCall.set(call)

                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Не удалось скачать APK (HTTP ${response.code})")
                    }
                    val body = response.body ?: throw IOException("Пустой ответ при загрузке APK")
                    val totalBytes = body.contentLength()
                        .takeIf { it > 0L }
                        ?: expectedSizeBytes.coerceAtLeast(0L)

                    var downloaded = 0L
                    var lastEmitMs = 0L
                    val buffer = ByteArray(16 * 1024)

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= PROGRESS_THROTTLE_MS) {
                                    lastEmitMs = now
                                    val progress = if (totalBytes > 0L) {
                                        (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    }
                                    _downloadState.value = UpdateDownloadState.Downloading(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        progress = progress
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!partFile.renameTo(targetFile)) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }

                    _downloadState.value = UpdateDownloadState.ReadyToInstall(targetFile.absolutePath)
                    Result.success(targetFile)
                }
            }
        } catch (ce: CancellationException) {
            partFile.delete()
            _downloadState.value = UpdateDownloadState.Idle
            throw ce
        } catch (e: Exception) {
            partFile.delete()
            val msg = e.message ?: "Ошибка при загрузке APK"
            _downloadState.value = UpdateDownloadState.Error(msg)
            Result.failure(e)
        } finally {
            activeCall.set(null)
            activeJob = null
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun installApk(activityContext: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) {
            _downloadState.value = UpdateDownloadState.Error("Файл обновления не найден")
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activityContext.packageManager.canRequestPackageInstalls()
        ) {
            val permissionIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${activityContext.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.safeStartActivity(
                intent = permissionIntent,
                errorMessage = "Откройте настройки и разрешите установку из этого источника"
            )
            return false
        }

        val uri = FileProvider.getUriForFile(
            activityContext,
            "${activityContext.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return activityContext.safeStartActivity(
            intent = installIntent,
            errorMessage = "Не удалось открыть системный установщик пакетов"
        )
    }

    private fun cleanupOldApks() {
        val dir = updatesDir
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                file.delete()
            }
        }
    }

    private fun cleanupPartFiles() {
        val dir = updatesDir
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".part")) {
                file.delete()
            }
        }
    }

    companion object {
        const val UPDATES_DIR_NAME = "updates"
        private const val PROGRESS_THROTTLE_MS = 120L

        fun defaultDownloadClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
