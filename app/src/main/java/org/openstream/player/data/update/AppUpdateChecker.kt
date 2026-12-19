package org.openstream.player.data.update

import androidx.compose.runtime.Immutable
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.openstream.player.BuildConfig
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

@Immutable
data class GitHubReleaseAssetDto(
    @SerializedName("name") val name: String = "",
    @SerializedName("size") val size: Long = 0L,
    @SerializedName("browser_download_url") val browserDownloadUrl: String = ""
)

@Immutable
data class GitHubReleaseDto(
    @SerializedName("tag_name") val tagName: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("published_at") val publishedAt: String = "",
    @SerializedName("body") val body: String = "",
    @SerializedName("html_url") val htmlUrl: String = "",
    @SerializedName("assets") val assets: List<GitHubReleaseAssetDto>? = emptyList()
)

@Immutable
sealed interface ChangelogBlock {
    @Immutable
    data class Heading(val text: String, val level: Int = 2) : ChangelogBlock

    @Immutable
    data class Bullet(val text: String) : ChangelogBlock

    @Immutable
    data class Paragraph(val text: String) : ChangelogBlock
}

@Immutable
sealed interface AppUpdateCheckResult {
    @Immutable
    data class UpToDate(
        val currentVersion: String,
        val currentChangelog: List<ChangelogBlock> = emptyList()
    ) : AppUpdateCheckResult

    @Immutable
    data class UpdateAvailable(
        val latestVersion: String,
        val publishedAt: String,
        val changelogBlocks: List<ChangelogBlock>,
        val apkUrl: String,
        val apkSizeBytes: Long,
        val releasePageUrl: String
    ) : AppUpdateCheckResult

    @Immutable
    data class Error(val message: String) : AppUpdateCheckResult
}

object ChangelogParser {
    private val HEADING_RE = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET_RE = Regex("^(?:[-*+•]|\\d+[.)])\\s+(.*)$")
    private val HORIZONTAL_RULE_RE = Regex("^([-*_])\\1{2,}$")
    private val MARKDOWN_LINK_RE = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val BOLD_DOUBLE_STAR_RE = Regex("\\*\\*(.+?)\\*\\*")
    private val BOLD_DOUBLE_UNDERSCORE_RE = Regex("__(.+?)__")
    private val ITALIC_STAR_RE = Regex("(?<!\\*)\\*([^*]+)\\*(?!\\*)")
    private val ITALIC_UNDERSCORE_RE = Regex("(?<!_)_([^_]+)_(?!_)")
    private val STRIKE_RE = Regex("~~(.+?)~~")
    private val INLINE_CODE_RE = Regex("`([^`]+)`")
    private val MULTISPACE_RE = Regex("\\s{2,}")

    fun parse(markdown: String?): List<ChangelogBlock> {
        if (markdown.isNullOrBlank()) return emptyList()
        val blocks = mutableListOf<ChangelogBlock>()
        val paragraphBuffer = mutableListOf<String>()
        var insideCodeFence = false

        fun flushParagraph() {
            if (paragraphBuffer.isNotEmpty()) {
                val joined = cleanInlineMarkdown(paragraphBuffer.joinToString(" "))
                if (joined.isNotBlank()) {
                    blocks.add(ChangelogBlock.Paragraph(joined))
                }
                paragraphBuffer.clear()
            }
        }

        val normalized = markdown.replace("\r\n", "\n").replace('\r', '\n')
        for (rawLine in normalized.split('\n')) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("```")) {
                flushParagraph()
                insideCodeFence = !insideCodeFence
                continue
            }
            if (insideCodeFence) {
                if (trimmed.isNotEmpty()) {
                    blocks.add(ChangelogBlock.Paragraph(trimmed))
                }
                continue
            }
            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }
            if (HORIZONTAL_RULE_RE.matches(trimmed)) {
                flushParagraph()
                continue
            }

            val headingMatch = HEADING_RE.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                val text = cleanInlineMarkdown(headingMatch.groupValues[2].trimEnd('#').trim())
                if (text.isNotBlank()) {
                    blocks.add(ChangelogBlock.Heading(text = text, level = level))
                }
                continue
            }

            val bulletMatch = BULLET_RE.matchEntire(trimmed)
            if (bulletMatch != null) {
                flushParagraph()
                val text = cleanInlineMarkdown(bulletMatch.groupValues[1])
                if (text.isNotBlank()) {
                    blocks.add(ChangelogBlock.Bullet(text = text))
                }
                continue
            }

            val cleanedLine = if (trimmed.startsWith(">")) {
                trimmed.removePrefix(">").trim()
            } else {
                trimmed
            }
            if (cleanedLine.isNotEmpty()) {
                paragraphBuffer.add(cleanedLine)
            }
        }
        flushParagraph()
        return blocks
    }

    internal fun cleanInlineMarkdown(raw: String): String {
        var result = raw.trim()
        result = MARKDOWN_LINK_RE.replace(result, "$1")
        result = BOLD_DOUBLE_STAR_RE.replace(result, "$1")
        result = BOLD_DOUBLE_UNDERSCORE_RE.replace(result, "$1")
        result = STRIKE_RE.replace(result, "$1")
        result = INLINE_CODE_RE.replace(result, "$1")
        result = ITALIC_STAR_RE.replace(result, "$1")
        result = ITALIC_UNDERSCORE_RE.replace(result, "$1")
        result = MULTISPACE_RE.replace(result, " ")
        return result.trim()
    }
}

class AppUpdateChecker(
    private val repo: String = BuildConfig.GITHUB_REPO,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val gson: Gson = Gson()
) {

    suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$repo/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Vanta-Android/${normalizeVersion(currentVersion)}")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext AppUpdateCheckResult.Error(
                        "Релизы в репозитории не найдены (404)"
                    )
                    403 -> return@withContext AppUpdateCheckResult.Error(
                        "Превышен лимит запросов GitHub API (403). Повторите позже"
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext AppUpdateCheckResult.Error(
                        "Ошибка GitHub API (HTTP ${response.code})"
                    )
                }
                val rawBody = response.body?.string().orEmpty()
                if (rawBody.isBlank()) {
                    return@withContext AppUpdateCheckResult.Error("Пустой ответ от GitHub API")
                }
                val dto = gson.fromJson(rawBody, GitHubReleaseDto::class.java)
                    ?: return@withContext AppUpdateCheckResult.Error("Не удалось разобрать ответ GitHub API")

                val normalizedCurrent = normalizeVersion(currentVersion)
                val normalizedLatest = normalizeVersion(dto.tagName)
                val changelogBlocks = ChangelogParser.parse(dto.body)

                if (normalizedLatest.isBlank()) {
                    return@withContext AppUpdateCheckResult.Error("В релизе отсутствует tag_name")
                }

                if (isNewerVersion(dto.tagName, currentVersion)) {
                    val apkAsset = selectBestApkAsset(dto.assets.orEmpty())
                    val fallbackPageUrl = "https://github.com/$repo/releases/latest"
                    AppUpdateCheckResult.UpdateAvailable(
                        latestVersion = normalizedLatest,
                        publishedAt = dto.publishedAt,
                        changelogBlocks = changelogBlocks,
                        apkUrl = apkAsset?.browserDownloadUrl.orEmpty(),
                        apkSizeBytes = apkAsset?.size ?: 0L,
                        releasePageUrl = dto.htmlUrl.ifBlank { fallbackPageUrl }
                    )
                } else {
                    AppUpdateCheckResult.UpToDate(
                        currentVersion = normalizedCurrent,
                        currentChangelog = changelogBlocks
                    )
                }
            }
        } catch (_: UnknownHostException) {
            AppUpdateCheckResult.Error("Нет подключения к интернету или сервер GitHub недоступен")
        } catch (_: ConnectException) {
            AppUpdateCheckResult.Error("Не удалось подключиться к GitHub API")
        } catch (_: SocketTimeoutException) {
            AppUpdateCheckResult.Error("Превышено время ожидания ответа GitHub API")
        } catch (e: IOException) {
            AppUpdateCheckResult.Error(e.message ?: "Сетевая ошибка при проверке обновлений")
        } catch (e: Exception) {
            AppUpdateCheckResult.Error(e.message ?: "Ошибка при обработке данных релиза")
        }
    }

    companion object {
        const val AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
        const val SNOOZE_DURATION_MS: Long = 24L * 60L * 60L * 1000L

        private val SEMVER_RE = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)(?:[-+].*)?$")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        fun normalizeVersion(raw: String): String {
            val trimmed = raw.trim()
            return if (trimmed.startsWith("v", ignoreCase = true)) {
                trimmed.substring(1).trim()
            } else {
                trimmed
            }
        }

        fun parseSemver(raw: String): Triple<Int, Int, Int>? {
            val normalized = normalizeVersion(raw)
            val match = SEMVER_RE.matchEntire(normalized) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            return Triple(major, minor, patch)
        }

        fun compareSemver(a: String, b: String): Int {
            val va = parseSemver(a)
            val vb = parseSemver(b)
            if (va != null && vb != null) {
                if (va.first != vb.first) return va.first.compareTo(vb.first)
                if (va.second != vb.second) return va.second.compareTo(vb.second)
                return va.third.compareTo(vb.third)
            }
            return normalizeVersion(a).compareTo(normalizeVersion(b), ignoreCase = true)
        }

        fun isNewerVersion(candidateTag: String, currentVersion: String): Boolean =
            compareSemver(candidateTag, currentVersion) > 0

        fun selectBestApkAsset(assets: List<GitHubReleaseAssetDto>): GitHubReleaseAssetDto? {
            val apkAssets = assets.filter { asset ->
                asset.name.trim().lowercase(Locale.ROOT).endsWith(".apk") &&
                    asset.browserDownloadUrl.isNotBlank()
            }
            if (apkAssets.isEmpty()) return null
            return apkAssets.firstOrNull {
                val lower = it.name.lowercase(Locale.ROOT)
                lower.contains("release") && !lower.contains("debug")
            } ?: apkAssets.firstOrNull {
                it.name.lowercase(Locale.ROOT).contains("release")
            } ?: apkAssets.firstOrNull {
                it.name.lowercase(Locale.ROOT).contains("arm64")
            } ?: apkAssets.first()
        }

        fun isSnoozed(snoozedUntilMs: Long, nowMs: Long): Boolean =
            snoozedUntilMs > nowMs

        fun shouldRunAutoCheck(
            lastCheckAtMs: Long,
            nowMs: Long,
            snoozedUntilMs: Long = 0L,
            intervalMs: Long = AUTO_CHECK_INTERVAL_MS
        ): Boolean {
            if (isSnoozed(snoozedUntilMs, nowMs)) return false
            if (lastCheckAtMs <= 0L) return true
            return nowMs - lastCheckAtMs >= intervalMs
        }
    }
}
