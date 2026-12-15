package org.openstream.player.data.resolver

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.core.model.QualityUrl
import org.openstream.player.core.model.ResolvedStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class CdnVideoHubResolver(
    private val client: OkHttpClient
) {
    private data class CachedSources(val sources: ResolvedStream, val expiresAtMs: Long?)

    private val cache = ConcurrentHashMap<String, CachedSources>()

    fun resolve(
        vkId: String,
        apiBase: String,
        forceRefresh: Boolean = false
    ): ResolvedStream {
        val cleanId = vkId.trim()
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = cache[cleanId]
            if (cached != null && (cached.expiresAtMs == null || now < cached.expiresAtMs - 60_000L)) {
                return cached.sources
            }
        }

        val cleanBase = apiBase.trim().trimEnd('/')
        val partnerJson = runCatching { tryFetchPartnerStream(cleanBase, cleanId) }.getOrNull()
        val rootObj = partnerJson
            ?: fetchDirectJson("https://plapi.cdnvideohub.com/api/v1/player/sv/video/$cleanId")

        val resolved = parseSources(rootObj)
        if (resolved.hlsUrl == null && resolved.dashUrl == null && resolved.directUrls.isEmpty()) {
            error("CdnVideoHub: не найдена ссылка воспроизведения для $cleanId")
        }

        cache[cleanId] = CachedSources(resolved, resolved.expiresAtMs)
        return resolved
    }

    private fun tryFetchPartnerStream(apiBase: String, vkId: String): JsonObject? {
        val encoded = URLEncoder.encode(vkId, StandardCharsets.UTF_8.name())
        val req = Request.Builder()
            .url("$apiBase/streams/vk?vkId=$encoded")
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            if (resp.code == 404 || resp.code == 503) return null
            if (!resp.isSuccessful) error("Partner stream HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) null else JsonParser.parseString(body).asJsonObject
        }
    }

    private fun fetchDirectJson(url: String): JsonObject {
        val origin = randomCdnOrigin()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Origin", origin)
            .header("Referer", "$origin/")
            .get()
            .build()

        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("CdnVideoHub HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) error("CdnVideoHub: пустой ответ")
            JsonParser.parseString(body).asJsonObject
        }
    }

    private fun parseSources(root: JsonObject): ResolvedStream {
        val sources = root.getAsJsonObject("sources") ?: root
        val hls = sources.nonBlank("hlsUrl") ?: sources.nonBlank("hls_url")
        val dash = sources.nonBlank("dashUrl") ?: sources.nonBlank("dash_url")

        val direct = QUALITY_FIELDS.mapNotNull { (label, keys) ->
            val url = keys.firstNotNullOfOrNull { sources.nonBlank(it) }
            url?.let { QualityUrl(label, it) }
        }

        val urlForExpiry = hls ?: direct.firstOrNull()?.url.orEmpty()
        val expiresMs = urlForExpiry.toHttpUrlOrNull()?.queryParameter("expires")?.toLongOrNull()

        return ResolvedStream(
            hlsUrl = hls,
            dashUrl = dash,
            directUrls = direct,
            expiresAtMs = expiresMs,
            headers = mapOf("User-Agent" to UA),
            providerName = "CdnVideoHub"
        )
    }

    private fun JsonObject.nonBlank(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return el.asString.trim().takeIf { it.isNotBlank() }
    }

    private fun randomCdnOrigin(): String {
        val hosts = listOf(
            "https://plapi.cdnvideohub.com",
            "https://cdnvideohub.com",
            "https://vk.com"
        )
        return hosts[Random.nextInt(hosts.size)]
    }

    companion object {
        const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"

        private val QUALITY_FIELDS = listOf(
            "4K" to listOf("mpeg4kUrl", "mpeg_4k_url"),
            "2K" to listOf("mpeg2kUrl", "mpeg_2k_url"),
            "QHD" to listOf("mpegQhdUrl", "mpeg_qhd_url"),
            "FullHD" to listOf("mpegFullHdUrl", "mpeg_full_hd_url"),
            "High" to listOf("mpegHighUrl", "mpeg_high_url"),
            "Medium" to listOf("mpegMediumUrl", "mpeg_medium_url"),
            "Low" to listOf("mpegLowUrl", "mpeg_low_url"),
            "Lowest" to listOf("mpegLowestUrl", "mpeg_lowest_url"),
            "Tiny" to listOf("mpegTinyUrl", "mpeg_tiny_url")
        )
    }
}
