package org.openstream.player.data.torrserver

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

sealed interface TorrServeStatus {
    data object Stopped : TorrServeStatus
    data object Starting : TorrServeStatus
    data class Running(val baseUrl: String) : TorrServeStatus
    data object BinaryMissing : TorrServeStatus
    data class Error(val message: String) : TorrServeStatus
}

class TorrServeEngine(
    private val context: Context
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _status = MutableStateFlow<TorrServeStatus>(TorrServeStatus.Stopped)
    val status: StateFlow<TorrServeStatus> = _status.asStateFlow()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var bboltRecoveryAttempted = false

    private val echoClient = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .build()

    fun dataDir(): File = File(appContext.filesDir, "torrserver").apply { mkdirs() }

    fun resolveNativeBinary(): File? {
        val nativeDir = appContext.applicationInfo.nativeLibraryDir ?: return null
        val file = File(nativeDir, BINARY_NAME)
        return file.takeIf { it.exists() && it.length() > 1024L }
    }

    suspend fun start(): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val existing = process
            if (existing != null && isAlive(existing) && pingEcho()) {
                val url = LOCAL_BASE_URL
                _status.value = TorrServeStatus.Running(url)
                return@withLock Result.success(url)
            }

            val bin = resolveNativeBinary()
            if (bin == null) {
                _status.value = TorrServeStatus.BinaryMissing
                return@withLock Result.failure(
                    IllegalStateException("Бинарник libtorrserver.so не найден в nativeLibraryDir")
                )
            }

            _status.value = TorrServeStatus.Starting
            bboltRecoveryAttempted = false
            return@withLock launchProcessAndAwaitEcho(bin)
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        mutex.withLock {
            destroyProcessLocked()
            _status.value = TorrServeStatus.Stopped
        }
    }

    private suspend fun launchProcessAndAwaitEcho(bin: File): Result<String> = withContext(Dispatchers.IO) {
        val dir = dataDir()
        var attempt = 0
        while (attempt < MAX_START_ATTEMPTS) {
            attempt++
            destroyProcessLocked()
            if (!bin.canExecute()) {
                runCatching { bin.setExecutable(true, true) }
            }

            val ipArg = publicIp4()?.let { " -4 $it" }.orEmpty()
            val cmdLine = "exec '${bin.absolutePath}' -p $PORT -d '${dir.absolutePath}'$ipArg"

            val pb = ProcessBuilder("/system/bin/sh", "-c", cmdLine).apply {
                directory(dir)
                redirectErrorStream(true)
                environment()["HOME"] = dir.absolutePath
                environment()["TMPDIR"] = dir.absolutePath
            }

            val proc = try {
                pb.start()
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                _status.value = TorrServeStatus.Error(err.message ?: "Ошибка запуска TorrServer")
                return@withContext Result.failure(err)
            }
            process = proc

            val lockDetected = AtomicBoolean(false)
            val logJob = scope.launch {
                runCatching {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            Log.d(TAG, line)
                            if (!bboltRecoveryAttempted && isBboltLockLine(line)) {
                                lockDetected.set(true)
                            }
                        }
                    }
                }
            }

            try {
                val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
                while (coroutineContext.isActive && System.currentTimeMillis() < deadline) {
                    if (lockDetected.get() && !bboltRecoveryAttempted) {
                        break
                    }
                    if (!isAlive(proc)) {
                        break
                    }
                    if (pingEcho()) {
                        _status.value = TorrServeStatus.Running(LOCAL_BASE_URL)
                        return@withContext Result.success(LOCAL_BASE_URL)
                    }
                    delay(POLL_DELAY_MS)
                }
            } finally {
                logJob.cancel()
            }

            if (lockDetected.get() && !bboltRecoveryAttempted && attempt < MAX_START_ATTEMPTS) {
                bboltRecoveryAttempted = true
                Log.w(TAG, "Detected bbolt lock; attempting recovery")
                destroyProcessLocked()
                recoverBboltLock(dir)
                continue
            }

            destroyProcessLocked()
            val msg = "TorrServer не ответил на $LOCAL_BASE_URL/echo"
            _status.value = TorrServeStatus.Error(msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val msg = "TorrServer не ответил на $LOCAL_BASE_URL/echo"
        _status.value = TorrServeStatus.Error(msg)
        Result.failure(IllegalStateException(msg))
    }

    private fun recoverBboltLock(dir: File) {
        runCatching {
            val candidates = dir.listFiles().orEmpty().filter {
                it.name.endsWith(".lock") ||
                    it.name.equals("config.db", ignoreCase = true) ||
                    it.name.equals("torrents.db", ignoreCase = true)
            }
            candidates.forEach { file ->
                if (file.name.endsWith(".lock")) {
                    file.delete()
                } else if (file.length() == 0L) {
                    file.delete()
                } else {
                    val backup = File(dir, "${file.name}.bak")
                    file.copyTo(backup, overwrite = true)
                    file.delete()
                }
            }
        }.onFailure {
            if (it is CancellationException) throw it
            Log.w(TAG, "bbolt lock recovery warning: ${it.message}")
        }
    }

    private fun isBboltLockLine(line: String): Boolean {
        val lower = line.lowercase()
        return lower.contains("bbolt") ||
            lower.contains("bolt") && lower.contains("timeout") ||
            lower.contains("resource temporarily unavailable") ||
            lower.contains("cannot allocate") && lower.contains("lock")
    }

    suspend fun pingEcho(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$LOCAL_BASE_URL/echo").get().build()
            echoClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    private fun publicIp4(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { addr ->
                    addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress
                }
                ?.hostAddress
        }.getOrNull()
    }

    private fun destroyProcessLocked() {
        val proc = process ?: return
        process = null
        runCatching { proc.destroy() }
        runCatching {
            if (isAlive(proc)) proc.destroyForcibly()
        }
    }

    private fun isAlive(proc: Process): Boolean = runCatching {
        proc.exitValue()
        false
    }.getOrDefault(true)

    companion object {
        private const val TAG = "TorrServeEngine"
        private const val BINARY_NAME = "libtorrserver.so"
        const val PORT = 8091
        const val LOCAL_BASE_URL = "http://127.0.0.1:$PORT"
        private const val START_TIMEOUT_MS = 10_000L
        private const val POLL_DELAY_MS = 200L
        private const val MAX_START_ATTEMPTS = 2
    }
}
