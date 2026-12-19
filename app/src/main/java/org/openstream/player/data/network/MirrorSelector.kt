package org.openstream.player.data.network

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

data class RemoteAppConfig(
    @SerializedName("ok")
    val ok: Boolean = true,
    @SerializedName(value = "api_base_url", alternate = ["apiBase", "api_base", "resolvedApiBase"])
    val apiBase: String? = null,
    @SerializedName(value = "min_version_code", alternate = ["minVersionCode"])
    val minVersionCode: Int? = null,
    @SerializedName(value = "min_version_code_mobile", alternate = ["minVersionCodeMobile"])
    val minVersionCodeMobile: Int? = null,
    @SerializedName(value = "telegram_url", alternate = ["telegramUrl"])
    val telegramUrl: String? = null
)

data class RemoteMirrorsConfig(
    @SerializedName("schema_version")
    val schemaVersion: Int = 1,
    @SerializedName("version")
    val version: String? = null,
    @SerializedName("code")
    val code: Int = 0,
    @SerializedName("updated_at")
    val updatedAt: String? = null,
    @SerializedName("api_base_url")
    val apiBaseUrl: String? = null,
    @SerializedName("catalog_mirrors")
    val catalogMirrors: List<String>? = null,
    @SerializedName("rf_mirror")
    val rfMirror: String? = null,
    @SerializedName("config_hosts")
    val configHosts: List<String>? = null,
    @SerializedName("update_hosts")
    val updateHosts: List<String>? = null,
    @SerializedName("static_ips")
    val staticIps: Map<String, List<String>>? = null,
    @SerializedName("requires_signing")
    val requiresSigning: Boolean = false
)

data class MirrorRefreshResult(
    val success: Boolean,
    val apiBase: String? = null,
    val mirrorsCount: Int = 0,
    val source: String = "",
    val version: String? = null,
    val rawMirrorsJson: String? = null,
    val requiresSigning: Boolean = false,
    val errorMessage: String? = null
)

class MirrorSelector(
    private val dnsResolver: DohDnsResolver,
    context: Context? = null
) {
    @Volatile
    private var appContext: Context? = context?.applicationContext

    @Volatile
    private var catalogMirrors: List<String> = CATALOG_MIRRORS

    @Volatile
    private var configHosts: List<String> = CONFIG_HOSTS

    @Volatile
    private var updateHosts: List<String> = UPDATE_HOSTS

    @Volatile
    private var rfMirror: String = RF_MIRROR

    @Volatile
    private var staticIps: Map<String, List<String>> = DohDnsResolver.DEFAULT_STATIC_IPS

    @Volatile
    private var activeCatalogHost: String = CATALOG_MIRRORS.first()

    @Volatile
    private var pinnedCatalogHost: String? = null

    @Volatile
    private var customMirrorsSourceUrl: String? = null

    @Volatile
    private var activeConfigHost: String = CONFIG_HOSTS.first()

    @Volatile
    private var activeConfigHostSavedAt: Long = 0L

    private val _catalogMirrorsFlow = MutableStateFlow(CATALOG_MIRRORS)
    val catalogMirrorsFlow: StateFlow<List<String>> = _catalogMirrorsFlow.asStateFlow()

    private val hedgeClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        }
        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .dns(dnsResolver)
            .addInterceptor(CommonHeadersInterceptor())
            .connectTimeout(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val mirrorsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dnsResolver)
            .addInterceptor(CommonHeadersInterceptor())
            .connectTimeout(CONFIG_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(CONFIG_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(CONFIG_FETCH_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(CONFIG_FETCH_TIMEOUT_MS + 1500L, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    init {
        appContext?.let { init(it) }
    }

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_ACTIVE, null)?.trim()?.lowercase(Locale.ROOT)
        if (!saved.isNullOrBlank() && catalogMirrors.contains(saved)) {
            activeCatalogHost = saved
        }
        if (!prefs.getBoolean(KEY_RF_APPLIED, false) && isRussia()) {
            activeCatalogHost = rfMirror
            prefs.edit()
                .putString(KEY_ACTIVE, rfMirror)
                .putBoolean(KEY_RF_APPLIED, true)
                .apply()
        }
    }

    fun availableCatalogMirrors(): List<String> = catalogMirrors

    fun setMirrorsSourceUrl(url: String?) {
        val clean = url?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
        customMirrorsSourceUrl = clean
    }

    fun mirrorsSourceCandidates(): List<String> = buildList {
        customMirrorsSourceUrl?.let { add(it) }
        if (!contains(DEFAULT_MIRRORS_RAW_URL)) add(DEFAULT_MIRRORS_RAW_URL)
        if (!contains(DEFAULT_MIRRORS_JSDELIVR_URL)) add(DEFAULT_MIRRORS_JSDELIVR_URL)
    }

    fun applyCachedMirrorsJson(rawJson: String?, gson: Gson = Gson()): Boolean {
        val body = rawJson?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val parsed = runCatching { gson.fromJson(body, RemoteMirrorsConfig::class.java) }.getOrNull()
            ?: return false
        return applyMirrorsConfig(parsed)
    }

    fun applyMirrorsConfig(config: RemoteMirrorsConfig): Boolean {
        val cleanCatalog = config.catalogMirrors.orEmpty().mapNotNull(::sanitizeHost).distinct()
        if (cleanCatalog.isEmpty()) return false

        val cleanConfig = config.configHosts.orEmpty().mapNotNull(::sanitizeHost).distinct().ifEmpty { CONFIG_HOSTS }
        val cleanUpdate = config.updateHosts.orEmpty().mapNotNull(::sanitizeHost).distinct().ifEmpty { UPDATE_HOSTS }
        val cleanRf = config.rfMirror?.let(::sanitizeHost)?.takeIf { cleanCatalog.contains(it) }
            ?: cleanCatalog.lastOrNull()
            ?: RF_MIRROR

        val mergedIps = LinkedHashMap<String, List<String>>()
        DohDnsResolver.DEFAULT_STATIC_IPS.forEach { (k, v) -> mergedIps[k.lowercase(Locale.ROOT)] = v }
        config.staticIps.orEmpty().forEach { (rawHost, rawIps) ->
            val h = sanitizeHost(rawHost) ?: return@forEach
            val ips = rawIps.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (ips.isNotEmpty()) mergedIps[h] = ips
        }

        val finalCatalog = buildList {
            config.apiBaseUrl?.let(::sanitizeHost)?.let { apiHost ->
                if (!cleanCatalog.contains(apiHost)) add(apiHost)
            }
            addAll(cleanCatalog)
        }.distinct()

        catalogMirrors = finalCatalog
        configHosts = cleanConfig
        updateHosts = cleanUpdate
        rfMirror = cleanRf
        staticIps = mergedIps
        _catalogMirrorsFlow.value = finalCatalog

        dnsResolver.updateHostsAndStaticIps(
            catalogHosts = finalCatalog,
            configHosts = cleanConfig,
            updateHosts = cleanUpdate,
            staticIps = mergedIps
        )

        if (pinnedCatalogHost != null && !finalCatalog.contains(pinnedCatalogHost)) {
            pinnedCatalogHost = null
        }
        if (!finalCatalog.contains(activeCatalogHost)) {
            val preferred = if (isRussia() && finalCatalog.contains(cleanRf)) cleanRf else finalCatalog.first()
            rememberCatalogHost(preferred)
        }
        if (!cleanConfig.contains(activeConfigHost)) {
            activeConfigHost = cleanConfig.first()
            activeConfigHostSavedAt = 0L
        }
        return true
    }

    fun setPinnedMirror(host: String?) {
        val clean = host?.let(::sanitizeHost)?.takeIf { catalogMirrors.contains(it) }
        pinnedCatalogHost = clean
        if (clean != null) {
            rememberCatalogHost(clean)
        }
    }

    fun activeCatalogHost(): String = pinnedCatalogHost ?: activeCatalogHost

    fun defaultApiBase(): String = "https://${activeCatalogHost()}/api/"

    fun switchToNextMirror(failedHost: String? = null): String {
        val mirrors = catalogMirrors
        val failed = (failedHost ?: activeCatalogHost()).lowercase(Locale.ROOT)
        val idx = mirrors.indexOfFirst { it.equals(failed, ignoreCase = true) }
        val next = if (idx >= 0) {
            mirrors[(idx + 1) % mirrors.size]
        } else {
            mirrors.first()
        }
        if (pinnedCatalogHost == null || pinnedCatalogHost.equals(failed, ignoreCase = true)) {
            rememberCatalogHost(next)
        }
        return next
    }

    fun isResetOrTimeoutError(error: Throwable?): Boolean {
        var cur = error
        while (cur != null) {
            if (cur is SocketTimeoutException || cur is InterruptedIOException) return true
            val msg = cur.message.orEmpty()
            if (msg.contains("stream was reset", ignoreCase = true) ||
                msg.contains("CANCEL", ignoreCase = false) ||
                msg.contains("timeout", ignoreCase = true) ||
                msg.contains("timed out", ignoreCase = true)
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    fun rewriteCatalogUrl(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        val lowerHost = parsed.host.lowercase(Locale.ROOT)
        val target = activeCatalogHost()
        if (!catalogMirrors.contains(lowerHost) || parsed.host.equals(target, ignoreCase = true)) {
            return url
        }
        val rebuilt = parsed.newBuilder().host(target).build().toString()
        return if (!url.endsWith("/") && rebuilt.endsWith("/")) rebuilt.dropLast(1) else rebuilt
    }

    val catalogInterceptor: Interceptor = Interceptor { chain ->
        val request = chain.request()
        val host = request.url.host.lowercase(Locale.ROOT)
        val mirrors = catalogMirrors
        if (!mirrors.contains(host)) {
            return@Interceptor chain.proceed(request)
        }

        val pinned = pinnedCatalogHost
        val startHost = pinned ?: activeCatalogHost
        val order = buildList {
            add(startHost)
            mirrors.filterTo(this) { !it.equals(startHost, ignoreCase = true) }
        }

        if (pinned == null && isHedgeable(request)) {
            return@Interceptor hedgedCatalogRequest(chain, request, order)
        }

        var lastError: IOException? = null
        for ((index, candidate) in order.withIndex()) {
            val candidateReq = if (candidate.equals(host, ignoreCase = true)) request else {
                request.newBuilder().url(request.url.newBuilder().host(candidate).build()).build()
            }
            try {
                val scopedChain = chain
                    .withConnectTimeout(ATTEMPT_TIMEOUT_INT, TimeUnit.MILLISECONDS)
                    .withReadTimeout(READ_TIMEOUT_INT, TimeUnit.MILLISECONDS)
                    .withWriteTimeout(ATTEMPT_TIMEOUT_INT, TimeUnit.MILLISECONDS)
                val response = scopedChain.proceed(candidateReq)
                if (response.code < 500 || isRetryAfterJson503(response) || index >= order.lastIndex) {
                    if (response.code < 500 && pinned == null) rememberCatalogHost(candidate)
                    return@Interceptor response
                }
                logWarn("$candidate responded HTTP ${response.code}; trying next mirror")
                response.close()
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                lastError = e
                logWarn("$candidate failed (${e.message}); trying next mirror")
                if (isResetOrTimeoutError(e) && index < order.lastIndex) {
                    switchToNextMirror(candidate)
                }
            }
        }
        throw lastError ?: IOException("All catalog mirrors unavailable")
    }

    private fun hedgedCatalogRequest(
        chain: Interceptor.Chain,
        original: Request,
        order: List<String>
    ): Response {
        val lock = Any()
        var closed = false
        val queue = LinkedBlockingQueue<Pair<String, Result<Response>>>()
        val activeCalls = LinkedHashMap<String, Call>()
        var startedCount = 0
        var lastStartedAt = 0L

        fun launchNext() {
            val mirror = order[startedCount++]
            val req = if (mirror.equals(original.url.host, ignoreCase = true)) original else {
                original.newBuilder().url(original.url.newBuilder().host(mirror).build()).build()
            }
            val call = hedgeClient.newCall(req)
            activeCalls[mirror] = call
            lastStartedAt = System.currentTimeMillis()
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    synchronized(lock) {
                        if (!closed) {
                            queue.put(mirror to Result.failure(e))
                        }
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    var shouldClose = false
                    synchronized(lock) {
                        if (!closed) {
                            queue.put(mirror to Result.success(response))
                        } else {
                            shouldClose = true
                        }
                    }
                    if (shouldClose) response.close()
                }
            })
        }

        var completedCount = 0
        var fallbackServerError: Response? = null
        var fallbackMirror: String? = null
        var winningMirror: String? = null
        var lastIoError: IOException? = null

        try {
            launchNext()
            while (!chain.call().isCanceled()) {
                val item = queue.poll(HEDGE_POLL_MS, TimeUnit.MILLISECONDS)
                if (item == null) {
                    if (startedCount < order.size &&
                        System.currentTimeMillis() - lastStartedAt >= HEDGE_DELAY_MS
                    ) {
                        launchNext()
                    }
                    continue
                }

                completedCount++
                val (mirror, result) = item
                val response = result.getOrNull()
                if (response != null) {
                    if (response.code >= 500 && !isRetryAfterJson503(response)) {
                        logWarn("Hedge mirror $mirror returned ${response.code}")
                        fallbackServerError?.close()
                        fallbackServerError = response
                        fallbackMirror = mirror
                        if (startedCount < order.size) {
                            launchNext()
                            continue
                        } else if (completedCount < startedCount) {
                            continue
                        } else {
                            winningMirror = mirror
                            cleanupHedgeCalls(lock, queue, activeCalls, winner = mirror) { closed = true }
                            return response
                        }
                    }
                    if (response.code < 500) {
                        rememberCatalogHost(mirror)
                    }
                    fallbackServerError?.close()
                    winningMirror = mirror
                    cleanupHedgeCalls(lock, queue, activeCalls, winner = mirror) { closed = true }
                    return response
                } else {
                    val ex = result.exceptionOrNull()
                    val ioEx = ex as? IOException ?: IOException(ex)
                    lastIoError = ioEx
                    logWarn("Hedge mirror $mirror failed (${ioEx.message}); moving to next mirror")
                    if (isResetOrTimeoutError(ioEx)) {
                        switchToNextMirror(mirror)
                    }
                    if (startedCount < order.size) {
                        launchNext()
                    } else if (completedCount >= startedCount) {
                        fallbackServerError?.let {
                            winningMirror = fallbackMirror
                            cleanupHedgeCalls(lock, queue, activeCalls, winner = fallbackMirror) { closed = true }
                            return it
                        }
                        throw lastIoError
                    }
                }
            }
            throw IOException("Canceled")
        } finally {
            cleanupHedgeCalls(lock, queue, activeCalls, winner = winningMirror) { closed = true }
        }
    }

    private inline fun cleanupHedgeCalls(
        lock: Any,
        queue: LinkedBlockingQueue<Pair<String, Result<Response>>>,
        calls: Map<String, Call>,
        winner: String?,
        markClosed: () -> Unit
    ) {
        val drained = ArrayList<Pair<String, Result<Response>>>()
        synchronized(lock) {
            markClosed()
            queue.drainTo(drained)
        }
        drained.forEach { it.second.getOrNull()?.close() }
        calls.forEach { (mirror, call) ->
            if (mirror != winner) {
                call.cancel()
            }
        }
    }

    fun callConfigHosts(path: String): Response {
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val hostsSnapshot = configHosts
        val now = System.currentTimeMillis()
        val preferred = if (now - activeConfigHostSavedAt < CONFIG_HOST_TTL_MS && hostsSnapshot.contains(activeConfigHost)) {
            activeConfigHost
        } else {
            hostsSnapshot.first()
        }
        val order = buildList {
            add(preferred)
            hostsSnapshot.filterTo(this) { it != preferred }
        }

        val lock = Any()
        var closed = false
        val queue = LinkedBlockingQueue<Pair<String, Result<Response>>>()
        val activeCalls = LinkedHashMap<String, Call>()
        var fallbackServerError: Response? = null
        var fallbackHost: String? = null
        var winningHost: String? = null
        var lastError: IOException? = null

        try {
            for (host in order) {
                val req = Request.Builder()
                    .url("https://$host$cleanPath")
                    .get()
                    .build()
                val call = hedgeClient.newCall(req)
                activeCalls[host] = call
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        synchronized(lock) {
                            if (!closed) queue.put(host to Result.failure(e))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        var shouldClose = false
                        synchronized(lock) {
                            if (!closed) {
                                queue.put(host to Result.success(response))
                            } else {
                                shouldClose = true
                            }
                        }
                        if (shouldClose) response.close()
                    }
                })
            }

            var completed = 0
            val deadline = System.currentTimeMillis() + CONFIG_FETCH_TIMEOUT_MS + 500L
            while (completed < order.size) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                val item = queue.poll(remaining.coerceAtMost(HEDGE_POLL_MS), TimeUnit.MILLISECONDS)
                    ?: continue
                completed++
                val (host, result) = item
                val response = result.getOrNull()
                if (response != null) {
                    if (response.code < 500) {
                        activeConfigHost = host
                        activeConfigHostSavedAt = System.currentTimeMillis()
                        fallbackServerError?.close()
                        winningHost = host
                        cleanupHedgeCalls(lock, queue, activeCalls, winner = host) { closed = true }
                        return response
                    }
                    fallbackServerError?.close()
                    fallbackServerError = response
                    fallbackHost = host
                } else {
                    val ex = result.exceptionOrNull()
                    lastError = ex as? IOException ?: IOException(ex)
                }
            }

            fallbackServerError?.let {
                winningHost = fallbackHost
                cleanupHedgeCalls(lock, queue, activeCalls, winner = fallbackHost) { closed = true }
                return it
            }
            throw lastError ?: IOException("All config hosts failed for $cleanPath")
        } finally {
            cleanupHedgeCalls(lock, queue, activeCalls, winner = winningHost) { closed = true }
        }
    }

    suspend fun resolveRemoteApiBase(gson: Gson = Gson()): String = withContext(Dispatchers.IO) {
        // 1. Try live bootstrap config endpoints
        val liveResolved = withTimeoutOrNull(CONFIG_FETCH_TIMEOUT_MS + 1000L) {
            coroutineScope {
                val primary = async { fetchRemoteApiBaseFromPath("/api/app/config", gson) }
                val fallback = async { fetchRemoteApiBaseFromPath("/updates/app-config.json", gson) }
                primary.await() ?: fallback.await()
            }
        }
        if (liveResolved != null) {
            registerHostFromApiBase(liveResolved)
            return@withContext ensureTrailingSlash(liveResolved)
        }

        // 2-3. Fallback chain: custom / raw.githubusercontent.com / cdn.jsdelivr.net mirrors.json
        val remoteMirrors = fetchRemoteMirrorsJson(gson)
        if (remoteMirrors != null) {
            val config = remoteMirrors.config
            applyMirrorsConfig(config)
            val fromMirrors = config.apiBaseUrl?.trim()?.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }
            if (fromMirrors != null) {
                return@withContext ensureTrailingSlash(fromMirrors)
            }
        }

        ensureTrailingSlash(defaultApiBase())
    }

    suspend fun refreshMirrorsFromRemote(gson: Gson = Gson()): MirrorRefreshResult = withContext(Dispatchers.IO) {
        val liveApiBase = withTimeoutOrNull(CONFIG_FETCH_TIMEOUT_MS + 1000L) {
            coroutineScope {
                val primary = async { fetchRemoteApiBaseFromPath("/api/app/config", gson) }
                val fallback = async { fetchRemoteApiBaseFromPath("/updates/app-config.json", gson) }
                primary.await() ?: fallback.await()
            }
        }
        if (liveApiBase != null) {
            registerHostFromApiBase(liveApiBase)
        }

        val remoteMirrors = fetchRemoteMirrorsJson(gson)
        if (remoteMirrors != null) {
            val (sourceUrl, rawJson, config) = remoteMirrors
            val applied = applyMirrorsConfig(config)
            val resolvedBase = liveApiBase
                ?: config.apiBaseUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
                ?: defaultApiBase()
            return@withContext MirrorRefreshResult(
                success = applied || liveApiBase != null,
                apiBase = ensureTrailingSlash(resolvedBase),
                mirrorsCount = catalogMirrors.size,
                source = if (liveApiBase != null) "config + $sourceUrl" else sourceUrl,
                version = config.version,
                rawMirrorsJson = if (applied) rawJson else null,
                requiresSigning = config.requiresSigning
            )
        }

        if (liveApiBase != null) {
            return@withContext MirrorRefreshResult(
                success = true,
                apiBase = ensureTrailingSlash(liveApiBase),
                mirrorsCount = catalogMirrors.size,
                source = "/api/app/config"
            )
        }

        MirrorRefreshResult(
            success = false,
            mirrorsCount = catalogMirrors.size,
            errorMessage = "Не удалось получить /api/app/config и mirrors.json"
        )
    }

    private fun registerHostFromApiBase(apiBase: String) {
        val host = sanitizeHost(apiBase) ?: return
        if (!catalogMirrors.contains(host)) {
            val updated = listOf(host) + catalogMirrors
            catalogMirrors = updated
            _catalogMirrorsFlow.value = updated
            dnsResolver.updateHostsAndStaticIps(
                catalogHosts = updated,
                configHosts = configHosts,
                updateHosts = updateHosts,
                staticIps = staticIps
            )
        }
    }

    private data class FetchedMirrorsPayload(
        val sourceUrl: String,
        val rawJson: String,
        val config: RemoteMirrorsConfig
    )

    private fun fetchRemoteMirrorsJson(gson: Gson): FetchedMirrorsPayload? {
        for (url in mirrorsSourceCandidates()) {
            val result = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .get()
                    .build()
                mirrorsClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty().trim()
                    if (body.isBlank()) return@use null
                    val parsed = gson.fromJson(body, RemoteMirrorsConfig::class.java) ?: return@use null
                    if (parsed.catalogMirrors.isNullOrEmpty() && parsed.apiBaseUrl.isNullOrBlank()) return@use null
                    FetchedMirrorsPayload(sourceUrl = url, rawJson = body, config = parsed)
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    private fun fetchRemoteApiBaseFromPath(path: String, gson: Gson): String? {
        return runCatching {
            callConfigHosts(path).use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) null else gson.fromJson(body, RemoteAppConfig::class.java)
            }
        }.getOrNull()?.apiBase?.trim()?.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }
    }

    private fun sanitizeHost(raw: String): String? {
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return null
        val host = if (trimmed.contains("://")) {
            trimmed.toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT)
        } else {
            trimmed.substringBefore('/').substringBefore(':').trim()
        }
        return host?.takeIf { it.isNotEmpty() && it.contains('.') && !it.contains(' ') }
    }

    private fun ensureTrailingSlash(url: String): String =
        if (url.endsWith("/")) url else "$url/"

    private fun isHedgeable(request: Request): Boolean {
        if (!request.method.equals("GET", ignoreCase = true)) return false
        val path = request.url.encodedPath
        if (path == "/api/veoveo/stream") return true
        return path.startsWith("/api/") &&
            !path.startsWith("/api/images/") &&
            !path.contains("stream") &&
            !path.contains("hls")
    }

    private fun isRetryAfterJson503(response: Response): Boolean {
        return response.code == 503 &&
            response.header("Retry-After") != null &&
            response.header("Content-Type")?.contains("json", ignoreCase = true) == true
    }

    private fun rememberCatalogHost(host: String) {
        if (host.equals(activeCatalogHost, ignoreCase = true)) return
        activeCatalogHost = host
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString(KEY_ACTIVE, host)
            ?.apply()
        logInfo("Active catalog mirror: $host")
    }

    private fun logInfo(message: String) {
        runCatching { Log.i(TAG, message) }
    }

    private fun logWarn(message: String) {
        runCatching { Log.w(TAG, message) }
    }

    private fun isRussia(): Boolean {
        return RU_TIME_ZONES.contains(TimeZone.getDefault().id) ||
            Locale.getDefault().country.equals("RU", ignoreCase = true)
    }

    companion object {
        private const val TAG = "MirrorSelector"
        private const val PREFS = "openstream_catalog_mirrors"
        private const val KEY_ACTIVE = "active_host"
        private const val KEY_RF_APPLIED = "rf_mirror_applied"
        private const val ATTEMPT_TIMEOUT_MS = 8000L
        private const val ATTEMPT_TIMEOUT_INT = 8000
        private const val READ_TIMEOUT_MS = 15000L
        private const val READ_TIMEOUT_INT = 15000
        private const val CALL_TIMEOUT_MS = 25000L
        private const val CONFIG_FETCH_TIMEOUT_MS = 6000L
        private const val HEDGE_DELAY_MS = 1000L
        private const val HEDGE_POLL_MS = 50L
        private const val CONFIG_HOST_TTL_MS = 30 * 60 * 1000L

        const val RF_MIRROR = "spider6.site"
        val CATALOG_MIRRORS = listOf("spider01.com", "spider3.online", "spider4.online", RF_MIRROR)
        val CONFIG_HOSTS = listOf("seena.tv", "seena.online", "seena67.online", "seena.day", "seena.su")
        val UPDATE_HOSTS = listOf("seenatech.online")
        const val DEFAULT_MIRRORS_RAW_URL =
            "https://raw.githubusercontent.com/kvnxra/vanta/main/mirrors.json"
        const val DEFAULT_MIRRORS_JSDELIVR_URL =
            "https://cdn.jsdelivr.net/gh/kvnxra/vanta@main/mirrors.json"

        private val RU_TIME_ZONES = setOf(
            "Europe/Moscow", "Europe/Kaliningrad", "Europe/Simferopol", "Europe/Samara",
            "Europe/Volgograd", "Europe/Saratov", "Europe/Ulyanovsk", "Europe/Astrakhan",
            "Europe/Kirov", "Asia/Yekaterinburg", "Asia/Omsk", "Asia/Novosibirsk",
            "Asia/Barnaul", "Asia/Tomsk", "Asia/Novokuznetsk", "Asia/Krasnoyarsk",
            "Asia/Irkutsk", "Asia/Chita", "Asia/Yakutsk", "Asia/Khandyga",
            "Asia/Vladivostok", "Asia/Ust-Nera", "Asia/Magadan", "Asia/Sakhalin",
            "Asia/Srednekolymsk", "Asia/Kamchatka", "Asia/Anadyr", "W-SU"
        )
    }
}
