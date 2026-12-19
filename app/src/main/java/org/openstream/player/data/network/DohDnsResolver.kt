package org.openstream.player.data.network

import android.content.Context
import android.util.Log
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

enum class DohMode(val title: String) {
    AUTO_RACE("Авто (Google / Cloudflare / Yandex)"),
    GOOGLE("Google DoH"),
    CLOUDFLARE("Cloudflare DoH"),
    YANDEX("Yandex DoH"),
    SYSTEM_ONLY("Системный DNS")
}

class DohDnsResolver(context: Context? = null) : Dns {

    private data class ForeignEntry(val ips: List<InetAddress>, val at: Long)

    @Volatile
    private var appContext: Context? = context?.applicationContext

    @Volatile
    var mode: DohMode = DohMode.AUTO_RACE

    private val known = ConcurrentHashMap<String, List<InetAddress>>()
    private val foreignDoh = ConcurrentHashMap<String, ForeignEntry>()
    private val pendingSystem = ConcurrentHashMap<String, Future<List<InetAddress>>>()
    private val systemFailedAt = ConcurrentHashMap<String, Long>()
    private val refreshing: MutableSet<String> = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var managedHosts: Set<String> = DEFAULT_OUR_HOSTS

    @Volatile
    private var staticIpsMap: Map<String, List<String>> = DEFAULT_STATIC_IPS

    @Volatile
    private var systemDownAt: Long = 0L

    private val refresher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "DohDns-refresh").apply { isDaemon = true }
    }

    private val systemPool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "DohDns-sys").apply { isDaemon = true }
    }

    private val dohRacePool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "DohDns-race").apply { isDaemon = true }
    }

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val googleDoh: DnsOverHttps by lazy {
        buildDoh("https://dns.google/dns-query", "8.8.8.8", "8.8.4.4")
    }

    private val cloudflareDoh: DnsOverHttps by lazy {
        buildDoh("https://cloudflare-dns.com/dns-query", "1.1.1.1", "1.0.0.1")
    }

    private val yandexDoh: DnsOverHttps by lazy {
        buildDoh("https://common.dot.dns.yandex.net/dns-query", "77.88.8.8", "77.88.8.1")
    }

    init {
        appContext?.let { loadPersisted(it) }
    }

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        loadPersisted(app)
    }

    fun isManagedHost(host: String): Boolean =
        managedHosts.contains(host.lowercase(Locale.ROOT))

    fun updateHostsAndStaticIps(
        catalogHosts: List<String>,
        configHosts: List<String>,
        updateHosts: List<String>,
        staticIps: Map<String, List<String>>
    ) {
        val mergedHosts = buildSet {
            addAll(DEFAULT_OUR_HOSTS)
            catalogHosts.forEach { h -> h.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }?.let(::add) }
            configHosts.forEach { h -> h.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }?.let(::add) }
            updateHosts.forEach { h -> h.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }?.let(::add) }
        }
        managedHosts = mergedHosts

        val mergedIps = LinkedHashMap<String, List<String>>()
        DEFAULT_STATIC_IPS.forEach { (k, v) -> mergedIps[k.lowercase(Locale.ROOT)] = v }
        staticIps.forEach { (rawHost, rawIps) ->
            val host = rawHost.trim().lowercase(Locale.ROOT)
            val cleanIps = rawIps.map { it.trim() }.filter { IP_LITERAL.matches(it) }.distinct()
            if (host.isNotEmpty() && cleanIps.isNotEmpty()) {
                mergedIps[host] = cleanIps
            }
        }
        staticIpsMap = mergedIps
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val lower = hostname.lowercase(Locale.ROOT)
        if (mode == DohMode.SYSTEM_ONLY) {
            return lookupSystemOnlyWithStaticFallback(hostname, lower)
        }
        if (!managedHosts.contains(lower)) {
            return lookupForeign(hostname, lower)
        }
        val cached = known[lower]
        val lastFail = systemFailedAt[lower]
        if (cached != null && lastFail != null && System.currentTimeMillis() - lastFail < SYSTEM_FAIL_TTL_MS) {
            systemLookupAsync(hostname, lower)
            return withStatic(lower, cached)
        }

        val future = systemLookupAsync(hostname, lower)
        val waitMs = if (cached != null) SYSTEM_WAIT_WITH_CACHE_MS else SYSTEM_WAIT_MS
        var systemError: UnknownHostException? = null
        try {
            val result = future.get(waitMs, TimeUnit.MILLISECONDS)
            return withStatic(lower, result)
        } catch (e: ExecutionException) {
            val cause = e.cause
            systemError = cause as? UnknownHostException
                ?: UnknownHostException(cause?.message ?: hostname)
        } catch (_: TimeoutException) {
            systemFailedAt[lower] = System.currentTimeMillis()
            systemError = UnknownHostException("$hostname: system DNS timeout")
        }

        if (cached != null) {
            refreshInBackground(lower)
            return withStatic(lower, cached)
        }

        val dohResult = resolveDoh(lower)
        if (dohResult.isNotEmpty()) {
            save(lower, dohResult)
            return withStatic(lower, dohResult)
        }

        val staticOnly = withStatic(lower, emptyList())
        if (staticOnly.isNotEmpty()) {
            return staticOnly
        }

        val retrySys = runCatching {
            future.get(SYSTEM_WAIT_MS, TimeUnit.MILLISECONDS)
        }.getOrNull()
        if (!retrySys.isNullOrEmpty()) {
            return withStatic(lower, retrySys)
        }

        throw systemError ?: UnknownHostException(hostname)
    }

    private fun lookupSystemOnlyWithStaticFallback(hostname: String, lower: String): List<InetAddress> {
        return try {
            val sys = Dns.SYSTEM.lookup(hostname)
            if (managedHosts.contains(lower)) withStatic(lower, sys) else sys
        } catch (e: UnknownHostException) {
            val staticOnly = if (managedHosts.contains(lower)) withStatic(lower, emptyList()) else emptyList()
            if (staticOnly.isNotEmpty()) staticOnly else throw e
        }
    }

    private fun lookupForeign(hostname: String, lower: String): List<InetAddress> {
        if (IP_LITERAL.matches(lower) ||
            lower.contains(':') ||
            lower == "localhost" ||
            !lower.contains('.') ||
            lower.endsWith(".local") ||
            lower.endsWith(".lan") ||
            lower.endsWith(".home")
        ) {
            return Dns.SYSTEM.lookup(hostname)
        }

        val now = System.currentTimeMillis()
        foreignDoh[lower]?.takeIf { now - it.at < SYSTEM_FAIL_TTL_MS }?.let {
            return it.ips
        }

        val systemDown = now - systemDownAt < SYSTEM_FAIL_TTL_MS
        var unknownHost: UnknownHostException? = null
        if (!systemDown) {
            try {
                return systemPool.submit(Callable { Dns.SYSTEM.lookup(hostname) })
                    .get(SYSTEM_WAIT_MS, TimeUnit.MILLISECONDS)
            } catch (e: ExecutionException) {
                val cause = e.cause
                unknownHost = cause as? UnknownHostException
                    ?: UnknownHostException(cause?.message ?: hostname)
            } catch (_: TimeoutException) {
                systemDownAt = System.currentTimeMillis()
                Log.w(TAG, "System DNS timed out after ${SYSTEM_WAIT_MS}ms; switching to DoH")
            }
        }

        val dohResult = resolveDoh(lower)
        if (dohResult.isNotEmpty()) {
            foreignDoh[lower] = ForeignEntry(dohResult, System.currentTimeMillis())
            return dohResult
        }

        if (systemDown) {
            val sysRetry = runCatching {
                systemPool.submit(Callable { Dns.SYSTEM.lookup(hostname) })
                    .get(SYSTEM_WAIT_MS, TimeUnit.MILLISECONDS)
            }.getOrNull()
            if (!sysRetry.isNullOrEmpty()) {
                systemDownAt = 0L
                return sysRetry
            }
        }

        throw unknownHost ?: UnknownHostException("$hostname: DNS resolution failed")
    }

    private fun systemLookupAsync(hostname: String, lower: String): Future<List<InetAddress>> {
        val existing = pendingSystem[lower]
        if (existing != null && !existing.isDone) {
            return existing
        }
        val future = systemPool.submit(Callable {
            try {
                val ips = Dns.SYSTEM.lookup(hostname)
                systemFailedAt.remove(lower)
                save(lower, ips)
                ips
            } catch (e: UnknownHostException) {
                systemFailedAt[lower] = System.currentTimeMillis()
                throw e
            }
        })
        pendingSystem[lower] = future
        return future
    }

    private fun refreshInBackground(host: String) {
        if (refreshing.add(host)) {
            refresher.execute {
                try {
                    val ips = resolveDoh(host)
                    if (ips.isNotEmpty()) {
                        save(host, ips)
                    }
                } finally {
                    refreshing.remove(host)
                }
            }
        }
    }

    private fun resolveDoh(host: String): List<InetAddress> {
        val orderedResolvers = when (mode) {
            DohMode.GOOGLE -> listOf(googleDoh, cloudflareDoh, yandexDoh)
            DohMode.CLOUDFLARE -> listOf(cloudflareDoh, googleDoh, yandexDoh)
            DohMode.YANDEX -> listOf(yandexDoh, cloudflareDoh, googleDoh)
            DohMode.AUTO_RACE -> return raceDoh(host, listOf(googleDoh, cloudflareDoh, yandexDoh))
            DohMode.SYSTEM_ONLY -> emptyList()
        }

        for (resolver in orderedResolvers) {
            val future = dohRacePool.submit(Callable { resolver.lookup(host) })
            val ips = try {
                future.get(ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
                future.cancel(true)
                null
            }
            if (!ips.isNullOrEmpty()) {
                return ips
            }
        }
        Log.w(TAG, "$host not resolved via DoH")
        return emptyList()
    }

    private fun raceDoh(host: String, resolvers: List<DnsOverHttps>): List<InetAddress> {
        val completion = ExecutorCompletionService<List<InetAddress>>(dohRacePool)
        val futures = resolvers.map { resolver ->
            completion.submit {
                runCatching { resolver.lookup(host) }.getOrDefault(emptyList())
            }
        }
        val deadlineNs = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ATTEMPT_TIMEOUT_MS)
        var winnerFuture: Future<List<InetAddress>>? = null
        try {
            repeat(futures.size) {
                val remainingNs = deadlineNs - System.nanoTime()
                if (remainingNs <= 0L) return@repeat
                val done = completion.poll(remainingNs, TimeUnit.NANOSECONDS) ?: return@repeat
                val ips = runCatching { done.get() }.getOrNull()
                if (!ips.isNullOrEmpty()) {
                    winnerFuture = done
                    return ips
                }
            }
        } finally {
            futures.forEach { f ->
                if (f !== winnerFuture && !f.isDone) {
                    f.cancel(true)
                }
            }
        }
        Log.w(TAG, "$host not resolved via DoH race")
        return emptyList()
    }

    private fun buildDoh(url: String, vararg bootstrap: String): DnsOverHttps {
        val bootstrapAddrs = bootstrap.mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        return DnsOverHttps.Builder()
            .client(dohClient)
            .url(url.toHttpUrl())
            .bootstrapDnsHosts(bootstrapAddrs)
            .includeIPv6(false)
            .build()
    }

    private fun withStatic(host: String, ips: List<InetAddress>): List<InetAddress> {
        val staticList = staticIpsMap[host].orEmpty()
        if (staticList.isEmpty()) return ips

        val existingIps = ips.mapNotNull { it.hostAddress }.toSet()
        val missingStatic = staticList
            .filterNot { existingIps.contains(it) }
            .mapNotNull { ipStr ->
                val parts = ipStr.split('.')
                if (parts.size != 4) return@mapNotNull null
                val bytes = parts.map { it.toIntOrNull() }
                if (bytes.any { it == null || it !in 0..255 }) return@mapNotNull null
                runCatching {
                    InetAddress.getByAddress(
                        host,
                        byteArrayOf(
                            bytes[0]!!.toByte(),
                            bytes[1]!!.toByte(),
                            bytes[2]!!.toByte(),
                            bytes[3]!!.toByte()
                        )
                    )
                }.getOrNull()
            }
        return ips + missingStatic
    }

    private fun save(host: String, ips: List<InetAddress>) {
        val ipv4Only = ips.filter { it.address.size == 4 }.ifEmpty { ips }
        if (ipv4Only.isEmpty()) return

        val prev = known[host]?.mapNotNull { it.hostAddress }
        val next = ipv4Only.mapNotNull { it.hostAddress }
        if (prev == next) return

        known[host] = ipv4Only
        appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()
            ?.putString(host, ipv4Only.mapNotNull { it.hostAddress }.joinToString(","))
            ?.apply()
    }

    private fun loadPersisted(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        for ((key, value) in prefs.all) {
            val raw = value as? String ?: continue
            if (!managedHosts.contains(key)) continue
            val parsed = raw.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { ip ->
                    runCatching {
                        InetAddress.getByAddress(key, InetAddress.getByName(ip).address)
                    }.getOrNull()
                }
            if (parsed.isNotEmpty()) {
                known[key] = parsed
            }
        }
    }

    companion object {
        private const val TAG = "DohDnsResolver"
        private const val PREFS = "openstream_doh_dns"
        private const val ATTEMPT_TIMEOUT_MS = 4000L
        private const val SYSTEM_WAIT_MS = 4000L
        private const val SYSTEM_WAIT_WITH_CACHE_MS = 1500L
        private val SYSTEM_FAIL_TTL_MS = TimeUnit.MINUTES.toMillis(5)
        private val IP_LITERAL = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

        val CATALOG_HOSTS = listOf("spider01.com", "spider3.online", "spider4.online", "spider6.site")
        val CONFIG_HOSTS = listOf("seena.tv", "seena.online", "seena67.online", "seena.day", "seena.su")
        val UPDATE_HOSTS = listOf("seenatech.online")
        private val DEFAULT_OUR_HOSTS = (CATALOG_HOSTS + CONFIG_HOSTS + UPDATE_HOSTS)
            .map { it.lowercase(Locale.ROOT) }
            .toSet()

        val DEFAULT_STATIC_IPS: Map<String, List<String>> = mapOf(
            "spider01.com" to listOf("48.103.217.166"),
            "spider3.online" to listOf("48.103.217.168"),
            "spider4.online" to listOf("79.141.174.180"),
            "spider6.site" to listOf("83.141.92.242")
        )
    }
}
