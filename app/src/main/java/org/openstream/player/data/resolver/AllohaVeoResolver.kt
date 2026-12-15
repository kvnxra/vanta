package org.openstream.player.data.resolver

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.core.model.AllohaKey
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.core.model.ExternalSubtitle
import org.openstream.player.core.model.QualityUrl
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.core.model.SessionIdProvider
import org.openstream.player.core.model.StreamFallbackException
import org.openstream.player.data.network.AllohaKeyParser
import org.openstream.player.data.network.SimpleCache
import java.util.Locale
import java.util.regex.Pattern

data class AllohaCatalogResponse(
    val statusCode: Int,
    val body: JsonObject?,
    val rawBody: String,
    val usedDeviceIds: List<String>,
    val retryCount: Int,
    val reportedLimit: Int? = null
)

data class AllohaResolveDiagnostics(
    val stream: ResolvedStream,
    val httpStatusCode: Int,
    val retryCount: Int,
    val usedDeviceIds: List<String>,
    val fromCache: Boolean,
    val parsedKey: AllohaKey
)

class AllohaVeoResolver(
    private val client: OkHttpClient,
    private val sessionIdProvider: SessionIdProvider,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS
) {
    private val allohaCache = SimpleCache<String, ResolvedStream>(ttlMs = CACHE_MS)

    @Volatile
    var allohaIpv4Only: Boolean = false

    fun fetchAllohaCatalog(
        apiBase: String,
        movieId: String,
        type: String? = null,
        preview: Int? = null,
        recheckCache: Boolean = false
    ): AllohaCatalogResponse {
        val cleanBase = apiBase.trim().trimEnd('/')
        val baseParsed = "$cleanBase/alloha/catalog".toHttpUrlOrNull()
            ?: throw StreamFallbackException("Alloha: неверный URL API каталога", "Alloha")

        val urlBuilder = baseParsed.newBuilder()
            .addQueryParameter("id", movieId)
        type?.takeIf { it.isNotBlank() }?.let { urlBuilder.addQueryParameter("type", it) }
        if (preview != null) urlBuilder.addQueryParameter("preview", preview.toString())
        val finalUrl = urlBuilder.build()

        val usedIds = mutableListOf<String>()
        var lastStatus = 0
        var lastBody = ""
        var lastLimit: Int? = null

        for (attempt in 0..MAX_429_RETRIES) {
            val deviceId = sessionIdProvider.currentSessionId()
            usedIds.add(deviceId)
            val reqBuilder = Request.Builder()
                .url(finalUrl)
                .header("X-Device-Id", deviceId)
                .header("Accept", "application/json")
                .get()
            if (recheckCache) {
                reqBuilder.header("X-Premium-Recheck", "1")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                lastStatus = resp.code
                lastBody = resp.body?.string().orEmpty()
                if (resp.code == 429) {
                    val limit = parseLimit(lastBody)
                    lastLimit = limit
                    sessionIdProvider.recordLimit(limit)
                    if (attempt < MAX_429_RETRIES) {
                        sessionIdProvider.rotateSessionId()
                        if (retryDelayMs > 0L) Thread.sleep(retryDelayMs)
                        return@use
                    }
                    return AllohaCatalogResponse(
                        statusCode = 429,
                        body = runCatching { JsonParser.parseString(lastBody).asJsonObject }.getOrNull(),
                        rawBody = lastBody,
                        usedDeviceIds = usedIds,
                        retryCount = attempt,
                        reportedLimit = limit
                    )
                }

                val parsedObj = runCatching { JsonParser.parseString(lastBody).asJsonObject }.getOrNull()
                return AllohaCatalogResponse(
                    statusCode = resp.code,
                    body = parsedObj,
                    rawBody = lastBody,
                    usedDeviceIds = usedIds,
                    retryCount = attempt,
                    reportedLimit = lastLimit
                )
            }
        }

        return AllohaCatalogResponse(
            statusCode = lastStatus,
            body = runCatching { JsonParser.parseString(lastBody).asJsonObject }.getOrNull(),
            rawBody = lastBody,
            usedDeviceIds = usedIds,
            retryCount = MAX_429_RETRIES,
            reportedLimit = lastLimit
        )
    }

    fun resolveAlloha(
        apiBase: String,
        payload: String,
        qualityLabel: String?,
        forceRefresh: Boolean,
        staleLink: Boolean
    ): ResolvedStream {
        return resolveAllohaWithDiagnostics(
            apiBase = apiBase,
            payload = payload,
            qualityLabel = qualityLabel,
            forceRefresh = forceRefresh,
            staleLink = staleLink
        ).stream
    }

    fun resolveAllohaWithDiagnostics(
        apiBase: String,
        payload: String,
        qualityLabel: String? = null,
        forceRefresh: Boolean = false,
        staleLink: Boolean = false
    ): AllohaResolveDiagnostics {
        val parsedKey = parseAllohaKey(payload)
            ?: throw StreamFallbackException(
                message = "Alloha: пустой токен потока",
                provider = "Alloha",
                canRetryWithNewSessionId = false
            )
        val cacheKey = parsedKey.toCacheKey(qualityLabel)

        if (!forceRefresh && !staleLink) {
            allohaCache.getIfValid(cacheKey)?.let { cached ->
                val selected = applyQualitySelection(cached, qualityLabel)
                return AllohaResolveDiagnostics(
                    stream = selected,
                    httpStatusCode = cached.httpStatusCode ?: 200,
                    retryCount = 0,
                    usedDeviceIds = emptyList(),
                    fromCache = true,
                    parsedKey = parsedKey
                )
            }
        }

        if (staleLink && sessionIdProvider.strategy.value == DeviceIdStrategy.ROTATE_ON_RETRY) {
            sessionIdProvider.rotateSessionId()
        }

        val cleanBase = apiBase.trim().trimEnd('/')
        val baseParsed = "$cleanBase/alloha/stream".toHttpUrlOrNull()
            ?: throw StreamFallbackException("Alloha: неверный URL API", "Alloha")

        val urlBuilder = baseParsed.newBuilder()
            .addQueryParameter("token_movie", parsedKey.tokenMovie)
            .addQueryParameter("quality", normalizeAllohaQuality(qualityLabel))
        parsedKey.translation?.let { urlBuilder.addQueryParameter("translation", it) }
        parsedKey.season?.takeIf { it > 0 }?.let { urlBuilder.addQueryParameter("season", it.toString()) }
        parsedKey.episode?.takeIf { it > 0 }?.let { urlBuilder.addQueryParameter("episode", it.toString()) }
        if (allohaIpv4Only) urlBuilder.addQueryParameter("ipv4", "1")
        val finalUrl = urlBuilder.build()

        val usedDeviceIds = mutableListOf<String>()
        var responseJson: JsonObject? = null
        var finalStatusCode = 0
        var retriesUsed = 0

        for (attempt in 0..MAX_429_RETRIES) {
            val deviceId = sessionIdProvider.currentSessionId()
            usedDeviceIds.add(deviceId)

            val req = Request.Builder()
                .url(finalUrl)
                .header("X-Device-Id", deviceId)
                .header("Accept", "application/json")
                .get()
                .build()

            var shouldRetry429 = false
            client.newCall(req).execute().use { resp ->
                finalStatusCode = resp.code
                val rawBody = resp.body?.string().orEmpty()
                if (resp.code == 429) {
                    val limit = parseLimit(rawBody)
                    sessionIdProvider.recordLimit(limit)
                    if (attempt < MAX_429_RETRIES) {
                        sessionIdProvider.rotateSessionId()
                        retriesUsed = attempt + 1
                        shouldRetry429 = true
                        return@use
                    }
                    throw StreamFallbackException(
                        message = "Alloha: превышен лимит запросов${limit?.let { " ($it)" } ?: ""}. Доступны альтернативы: Collaps, HDVB, CdnVideoHub.",
                        provider = "Alloha",
                        isDailyLimit = true,
                        dailyLimit = limit,
                        canRetryWithNewSessionId = true,
                        httpStatusCode = 429,
                        alternativeProviders = StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS
                    )
                }
                if (!resp.isSuccessful) {
                    throw StreamFallbackException(
                        message = "Alloha: сервер вернул HTTP ${resp.code}. Доступны альтернативы: Collaps, HDVB, CdnVideoHub.",
                        provider = "Alloha",
                        canRetryWithNewSessionId = true,
                        httpStatusCode = resp.code,
                        alternativeProviders = StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS
                    )
                }
                if (rawBody.isBlank()) {
                    throw StreamFallbackException(
                        message = "Alloha: пустой ответ сервера",
                        provider = "Alloha",
                        canRetryWithNewSessionId = true,
                        httpStatusCode = resp.code,
                        alternativeProviders = StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS
                    )
                }
                responseJson = runCatching { JsonParser.parseString(rawBody).asJsonObject }.getOrNull()
                    ?: throw StreamFallbackException(
                        message = "Alloha: некорректный JSON ответа",
                        provider = "Alloha",
                        canRetryWithNewSessionId = true,
                        httpStatusCode = resp.code,
                        alternativeProviders = StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS
                    )
            }

            if (shouldRetry429) {
                if (retryDelayMs > 0L) Thread.sleep(retryDelayMs)
                continue
            }
            break
        }

        val json = responseJson ?: throw StreamFallbackException(
            message = "Alloha: превышен лимит повторов",
            provider = "Alloha",
            isDailyLimit = true,
            dailyLimit = sessionIdProvider.lastReportedLimit(),
            canRetryWithNewSessionId = true,
            httpStatusCode = finalStatusCode,
            alternativeProviders = StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS
        )

        val parsed = parseAllohaResponse(json, finalStatusCode)
        val effectivePrimary = parsed.primaryUrl()
        if (effectivePrimary.isNullOrBlank()) {
            throw StreamFallbackException(
                message = "Alloha: ссылки основного и резервного потоков отсутствуют. Доступны альтернативы: Collaps, HDVB, CdnVideoHub.",
                provider = "Alloha",
                canRetryWithNewSessionId = true,
                httpStatusCode = finalStatusCode,
                alternativeProviders = StreamFallbackException.DEFAULT_ALTERNATIVE_PROVIDERS
            )
        }

        if (parsed.ipHint.equals("IPv4", ignoreCase = true)) {
            allohaIpv4Only = true
        }

        allohaCache.put(cacheKey, parsed)
        val selected = applyQualitySelection(parsed, qualityLabel)
        return AllohaResolveDiagnostics(
            stream = selected,
            httpStatusCode = finalStatusCode,
            retryCount = retriesUsed,
            usedDeviceIds = usedDeviceIds,
            fromCache = false,
            parsedKey = parsedKey
        )
    }

    fun resolveVeoveo(apiBase: String, payload: String): ResolvedStream {
        val parts = payload.split(':')
        val contentId = parts.getOrNull(0)?.trim().orEmpty()
        if (contentId.isBlank() || contentId == "0") {
            throw StreamFallbackException("VeoVeo: отсутствует content-id", "VeoVeo")
        }
        val season = parts.getOrNull(1)?.trim()?.toIntOrNull()
        val episode = parts.getOrNull(2)?.trim()?.toIntOrNull()

        val cleanBase = apiBase.trim().trimEnd('/')
        val urlBuilder = "$cleanBase/veoveo/stream".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("content-id", contentId)
            ?: throw StreamFallbackException("VeoVeo: неверный URL API", "VeoVeo")
        if (season != null && season > 0) urlBuilder.addQueryParameter("season", season.toString())
        if (episode != null && episode > 0) urlBuilder.addQueryParameter("episode", episode.toString())

        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", HdvbResolver.UA)
            .header("Accept", "application/json")
            .header("X-Device-Id", sessionIdProvider.currentSessionId())
            .get()
            .build()

        var statusCode = 0
        val m3u8 = client.newCall(req).execute().use { resp ->
            statusCode = resp.code
            if (!resp.isSuccessful) {
                throw StreamFallbackException(
                    message = "VeoVeo: HTTP ${resp.code}",
                    provider = "VeoVeo",
                    canRetryWithNewSessionId = true,
                    httpStatusCode = resp.code
                )
            }
            val body = resp.body?.string().orEmpty()
            val json = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
            val fp = json?.str("filepath") ?: json?.str("m3u8") ?: json?.str("hls") ?: json?.str("url")
            fp ?: throw StreamFallbackException(
                message = "VeoVeo: ссылка m3u8 не найдена в ответе",
                provider = "VeoVeo",
                canRetryWithNewSessionId = true,
                httpStatusCode = resp.code
            )
        }

        return ResolvedStream(
            hlsUrl = m3u8,
            providerName = "VeoVeo",
            httpStatusCode = statusCode
        )
    }

    fun parseAllohaResponse(json: JsonObject, httpStatusCode: Int? = null): ResolvedStream {
        val payloadObj = json.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: json
        val hls = payloadObj.str("hls", "hls_url", "m3u8", "filepath", "url", "stream", "primary", "primary_url")
            ?.takeIf { it.startsWith("http") }
        val dash = payloadObj.str("dash", "dash_url")?.takeIf { it.startsWith("http") }
        val reserve = payloadObj.str("reserve", "reserve_url", "reserveUrl", "backup", "backup_url")
            ?.takeIf { it.startsWith("http") }
        val ipHint = payloadObj.str("ip_hint", "ipHint")
            ?: if (payloadObj.get("ipv4_only")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) "IPv4" else null

        val directUrls = mutableListOf<QualityUrl>()
        val filesObj = payloadObj.get("files")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: payloadObj.get("qualities")?.takeIf { it.isJsonObject }?.asJsonObject
        filesObj?.entrySet()?.forEach { (q, v) ->
            val u = when {
                v.isJsonPrimitive -> v.asString.trim()
                v.isJsonObject -> v.asJsonObject.str("hls", "url", "file")
                else -> null
            }
            if (!u.isNullOrBlank() && u.startsWith("http")) {
                directUrls.add(QualityUrl(q, u))
            }
        }
        val effectiveHls = hls ?: directUrls.firstOrNull()?.url ?: reserve

        val subtitles = parseSubtitles(payloadObj)
        val headers = mutableMapOf<String, String>()
        payloadObj.get("headers")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
            if (v.isJsonPrimitive) headers[k] = v.asString
        }

        return ResolvedStream(
            hlsUrl = effectiveHls,
            dashUrl = dash,
            directUrls = directUrls,
            headers = headers,
            subtitles = subtitles,
            ipHint = ipHint,
            reserveUrl = reserve,
            providerName = "Alloha",
            httpStatusCode = httpStatusCode
        )
    }

    private fun parseLimit(rawBody: String): Int? = runCatching {
        val obj = JsonParser.parseString(rawBody).asJsonObject
        obj.get("limit")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt
            ?: obj.get("daily_limit")?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asInt
    }.getOrNull()

    private fun parseSubtitles(json: JsonObject): List<ExternalSubtitle> {
        val arr = json.get("subtitles")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        val list = mutableListOf<ExternalSubtitle>()
        for (el in arr) {
            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val url = obj.str("url", "src") ?: continue
            if (!url.startsWith("http")) continue
            val rawLabel = obj.str("label", "name", "title").orEmpty()
            val label = LEADING_PARENS_REGEX.matcher(rawLabel).replaceAll("").trim()
            val lang = obj.str("language", "lang", "srclang").orEmpty()
            val isDefault = obj.get("default")?.takeIf { it.isJsonPrimitive }?.asBoolean == true
            list.add(ExternalSubtitle(label.ifEmpty { lang.ifEmpty { "Субтитры" } }, lang, url, isDefault))
        }
        return list
    }

    private fun applyQualitySelection(stream: ResolvedStream, label: String?): ResolvedStream {
        if (label.isNullOrBlank()) return stream
        val matched = stream.directUrls.firstOrNull { it.label.equals(label, ignoreCase = true) }
            ?: return stream
        return if (matched.url == stream.hlsUrl) stream else stream.copy(hlsUrl = matched.url)
    }

    private fun normalizeAllohaQuality(raw: String?): String {
        val lower = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val height = when (lower) {
            "", "2k", "2160p" -> 2160
            "1440p", "qhd", "4k" -> 1440
            else -> VideoCodecSupport.qualityLabelHeight(lower).takeIf { it > 0 } ?: 1080
        }
        return "${height}p"
    }

    private fun JsonObject.str(vararg keys: String): String? {
        for (k in keys) {
            val el: JsonElement = get(k) ?: continue
            if (!el.isJsonNull && el.isJsonPrimitive) {
                val s = el.asString.trim()
                if (s.isNotBlank()) return s
            }
        }
        return null
    }

    fun clearCache() {
        allohaCache.clear()
    }

    companion object {
        const val CACHE_MS = 1_200_000L
        const val MAX_429_RETRIES = 3
        private const val DEFAULT_RETRY_DELAY_MS = 200L
        private val LEADING_PARENS_REGEX = Pattern.compile("^\\([^)]*\\)\\s*")

        fun parseAllohaKey(rawKey: String): AllohaKey? = AllohaKeyParser.parse(rawKey)
    }
}
