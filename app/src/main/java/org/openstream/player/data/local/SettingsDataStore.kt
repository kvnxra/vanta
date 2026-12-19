package org.openstream.player.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.repository.CatalogSourceMode

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "openstream_settings"
)

enum class DecoderPreference(val title: String) {
    AUTO_HW_FIRST("Аппаратный + NextLib fallback"),
    PREFER_FFMPEG("Приоритет NextLib FFmpeg")
}

@Immutable
data class AppSettings(
    val dynamicColorEnabled: Boolean = false,
    val useExternalPlayer: Boolean = false,
    val decoderPreference: DecoderPreference = DecoderPreference.AUTO_HW_FIRST,
    val useExternalTorrServer: Boolean = false,
    val externalTorrServerUrl: String = "http://192.168.1.2:8090",
    val torrBufferSizeMb: Int = 96,
    val ageMinFilter: Int? = null,
    val hideScreenOnly: Boolean = true,
    val extendedTorrentsEnabled: Boolean = true,
    val dohMode: DohMode = DohMode.AUTO_RACE,
    val preferredMirror: String? = null,
    val deviceIdStrategy: DeviceIdStrategy = DeviceIdStrategy.PER_SESSION_UUID,
    val persistedDeviceId: String = "",
    val catalogSourceMode: CatalogSourceMode = CatalogSourceMode.COMPAT_JSON_API,
    val tmdbApiKey: String = "",
    val torznabUrl: String = "",
    val torznabApiKey: String = "",
    val subtitleFontSizeSp: Float = 18f,
    val subtitleBgAlpha: Float = 0.45f,
    val subtitleScalePercent: Int = 100,
    val subtitleColor: String = "Белый",
    val subtitleBgMode: String = "Полупрозрачный",
    val dolbyDecoderMode: String = "FFmpeg",
    val volumeNormalizationEnabled: Boolean = false,
    val playerGesturesEnabled: Boolean = true,
    val hudAutoHideSeconds: Int = 5,
    val alwaysShowClock: Boolean = false,
    val playerResizeMode: String = "По умолчанию",
    val preferredStreamQuality: String = "",
    val autoSkipAds: Boolean = true
)

class SettingsDataStore(private val context: Context) {

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            dynamicColorEnabled = prefs[Keys.DYNAMIC_COLOR] ?: false,
            useExternalPlayer = prefs[Keys.USE_EXTERNAL_PLAYER] ?: false,
            decoderPreference = prefs[Keys.DECODER_MODE]
                ?.let { runCatching { DecoderPreference.valueOf(it) }.getOrNull() }
                ?: DecoderPreference.AUTO_HW_FIRST,
            useExternalTorrServer = prefs[Keys.USE_EXTERNAL_TORR] ?: false,
            externalTorrServerUrl = prefs[Keys.EXTERNAL_TORR_URL] ?: "http://192.168.1.2:8090",
            torrBufferSizeMb = prefs[Keys.TORR_BUFFER_MB] ?: 96,
            ageMinFilter = prefs[Keys.AGE_MIN]?.takeIf { it > 0 },
            hideScreenOnly = prefs[Keys.HIDE_SCREEN_ONLY] ?: true,
            extendedTorrentsEnabled = prefs[Keys.EXTENDED_TORRENTS] ?: true,
            dohMode = prefs[Keys.DOH_MODE]
                ?.let { runCatching { DohMode.valueOf(it) }.getOrNull() }
                ?: DohMode.AUTO_RACE,
            preferredMirror = prefs[Keys.PREFERRED_MIRROR]?.takeIf { it.isNotBlank() },
            deviceIdStrategy = prefs[Keys.DEVICE_ID_STRATEGY]
                ?.let { runCatching { DeviceIdStrategy.valueOf(it) }.getOrNull() }
                ?: DeviceIdStrategy.PER_SESSION_UUID,
            persistedDeviceId = prefs[Keys.PERSISTED_DEVICE_ID] ?: "",
            catalogSourceMode = prefs[Keys.CATALOG_SOURCE]
                ?.let { runCatching { CatalogSourceMode.valueOf(it) }.getOrNull() }
                ?: CatalogSourceMode.COMPAT_JSON_API,
            tmdbApiKey = prefs[Keys.TMDB_API_KEY] ?: "",
            torznabUrl = prefs[Keys.TORZNAB_URL] ?: "",
            torznabApiKey = prefs[Keys.TORZNAB_API_KEY] ?: "",
            subtitleFontSizeSp = prefs[Keys.SUBTITLE_FONT_SIZE] ?: 18f,
            subtitleBgAlpha = prefs[Keys.SUBTITLE_BG_ALPHA] ?: 0.45f,
            subtitleScalePercent = prefs[Keys.SUBTITLE_SCALE_PCT] ?: 100,
            subtitleColor = prefs[Keys.SUBTITLE_COLOR] ?: "Белый",
            subtitleBgMode = prefs[Keys.SUBTITLE_BG_MODE] ?: "Полупрозрачный",
            dolbyDecoderMode = prefs[Keys.DOLBY_DECODER] ?: "FFmpeg",
            volumeNormalizationEnabled = prefs[Keys.VOLUME_NORMALIZATION] ?: false,
            playerGesturesEnabled = prefs[Keys.PLAYER_GESTURES] ?: true,
            hudAutoHideSeconds = prefs[Keys.HUD_AUTO_HIDE_SEC] ?: 5,
            alwaysShowClock = prefs[Keys.ALWAYS_SHOW_CLOCK] ?: false,
            playerResizeMode = prefs[Keys.PLAYER_RESIZE_MODE] ?: "По умолчанию",
            preferredStreamQuality = prefs[Keys.PREFERRED_STREAM_QUALITY] ?: "",
            autoSkipAds = prefs[Keys.AUTO_SKIP_ADS] ?: true
        )
    }

    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun setUseExternalPlayer(enabled: Boolean) = edit { it[Keys.USE_EXTERNAL_PLAYER] = enabled }
    suspend fun setDecoderPreference(pref: DecoderPreference) = edit { it[Keys.DECODER_MODE] = pref.name }
    suspend fun setUseExternalTorrServer(enabled: Boolean) = edit { it[Keys.USE_EXTERNAL_TORR] = enabled }
    suspend fun setExternalTorrServerUrl(url: String) = edit { it[Keys.EXTERNAL_TORR_URL] = url.trim() }
    suspend fun setTorrBufferSizeMb(sizeMb: Int) = edit { it[Keys.TORR_BUFFER_MB] = sizeMb }
    suspend fun setAgeMinFilter(ageMin: Int?) = edit { it[Keys.AGE_MIN] = ageMin ?: 0 }
    suspend fun setHideScreenOnly(hide: Boolean) = edit { it[Keys.HIDE_SCREEN_ONLY] = hide }
    suspend fun setExtendedTorrentsEnabled(enabled: Boolean) = edit { it[Keys.EXTENDED_TORRENTS] = enabled }
    suspend fun setDohMode(mode: DohMode) = edit { it[Keys.DOH_MODE] = mode.name }
    suspend fun setPreferredMirror(host: String?) = edit { it[Keys.PREFERRED_MIRROR] = host.orEmpty() }
    suspend fun setDeviceIdStrategy(strategy: DeviceIdStrategy) = edit { it[Keys.DEVICE_ID_STRATEGY] = strategy.name }
    suspend fun setPersistedDeviceId(id: String) = edit { it[Keys.PERSISTED_DEVICE_ID] = id }
    suspend fun setCatalogSourceMode(mode: CatalogSourceMode) = edit { it[Keys.CATALOG_SOURCE] = mode.name }
    suspend fun setTmdbConfig(apiKey: String, torznabUrl: String, torznabApiKey: String) = edit {
        it[Keys.TMDB_API_KEY] = apiKey.trim()
        it[Keys.TORZNAB_URL] = torznabUrl.trim()
        it[Keys.TORZNAB_API_KEY] = torznabApiKey.trim()
    }
    suspend fun setBackupIndexerConfig(torznabUrl: String, torznabApiKey: String) = edit {
        it[Keys.TORZNAB_URL] = torznabUrl.trim()
        it[Keys.TORZNAB_API_KEY] = torznabApiKey.trim()
    }
    suspend fun setSubtitleStyle(fontSizeSp: Float, bgAlpha: Float) = edit {
        it[Keys.SUBTITLE_FONT_SIZE] = fontSizeSp
        it[Keys.SUBTITLE_BG_ALPHA] = bgAlpha
    }
    suspend fun setSubtitleAppearance(
        scalePercent: Int,
        color: String,
        bgMode: String
    ) = edit {
        it[Keys.SUBTITLE_SCALE_PCT] = scalePercent.coerceIn(75, 200)
        it[Keys.SUBTITLE_COLOR] = color
        it[Keys.SUBTITLE_BG_MODE] = bgMode
        it[Keys.SUBTITLE_FONT_SIZE] = 18f * (scalePercent.coerceIn(75, 200) / 100f)
        it[Keys.SUBTITLE_BG_ALPHA] = when (bgMode) {
            "Без фона" -> 0f
            "Чёрный" -> 0.90f
            else -> 0.45f
        }
    }
    suspend fun setPreferredStreamQuality(quality: String) = edit {
        it[Keys.PREFERRED_STREAM_QUALITY] = quality.trim()
    }
    suspend fun setDolbyDecoderMode(mode: String) = edit { it[Keys.DOLBY_DECODER] = mode }
    suspend fun setVolumeNormalizationEnabled(enabled: Boolean) = edit { it[Keys.VOLUME_NORMALIZATION] = enabled }
    suspend fun setPlayerGesturesEnabled(enabled: Boolean) = edit { it[Keys.PLAYER_GESTURES] = enabled }
    suspend fun setHudAutoHideSeconds(seconds: Int) = edit { it[Keys.HUD_AUTO_HIDE_SEC] = seconds }
    suspend fun setAlwaysShowClock(enabled: Boolean) = edit { it[Keys.ALWAYS_SHOW_CLOCK] = enabled }
    suspend fun setPlayerResizeMode(mode: String) = edit { it[Keys.PLAYER_RESIZE_MODE] = mode }
    suspend fun setAutoSkipAds(enabled: Boolean) = edit { it[Keys.AUTO_SKIP_ADS] = enabled }

    private val playbackPrefs by lazy {
        context.getSharedPreferences("vanta_playback_memory", Context.MODE_PRIVATE)
    }

    fun getLastVoiceKey(movieId: String, season: Int, episode: Int): String? {
        return playbackPrefs.getString("voice_${movieId}_${season}_${episode}", null)
            ?: playbackPrefs.getString("voice_${movieId}_default", null)
    }

    fun saveLastVoiceKey(movieId: String, season: Int, episode: Int, voiceId: String) {
        playbackPrefs.edit()
            .putString("voice_${movieId}_${season}_${episode}", voiceId)
            .putString("voice_${movieId}_default", voiceId)
            .apply()
    }

    fun markTorrentLaunched(movieId: String, torrentKey: String) {
        if (torrentKey.isBlank()) return
        val key = "torrents_$movieId"
        val current = playbackPrefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()
        current.add(torrentKey)
        playbackPrefs.edit()
            .putStringSet(key, current)
            .putString("last_torrent_$movieId", torrentKey)
            .apply()
    }

    fun getLaunchedTorrents(movieId: String): Set<String> {
        return playbackPrefs.getStringSet("torrents_$movieId", emptySet()).orEmpty()
    }

    fun getLastTorrentKey(movieId: String): String? {
        return playbackPrefs.getString("last_torrent_$movieId", null)
    }

    suspend fun getLastVoiceKeyAsync(movieId: String, season: Int, episode: Int): String? =
        withContext(Dispatchers.IO) { getLastVoiceKey(movieId, season, episode) }

    suspend fun saveLastVoiceKeyAsync(movieId: String, season: Int, episode: Int, voiceId: String) =
        withContext(Dispatchers.IO) { saveLastVoiceKey(movieId, season, episode, voiceId) }

    suspend fun markTorrentLaunchedAsync(movieId: String, torrentKey: String): Set<String> =
        withContext(Dispatchers.IO) {
            markTorrentLaunched(movieId, torrentKey)
            getLaunchedTorrents(movieId).toSet()
        }

    suspend fun getLaunchedTorrentsAsync(movieId: String): Set<String> =
        withContext(Dispatchers.IO) { getLaunchedTorrents(movieId).toSet() }

    suspend fun getLastTorrentKeyAsync(movieId: String): String? =
        withContext(Dispatchers.IO) { getLastTorrentKey(movieId) }

    private suspend inline fun edit(crossinline block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit { block(it) }
    }

    private object Keys {
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val USE_EXTERNAL_PLAYER = booleanPreferencesKey("use_external_player")
        val DECODER_MODE = stringPreferencesKey("decoder_mode")
        val USE_EXTERNAL_TORR = booleanPreferencesKey("use_external_torr")
        val EXTERNAL_TORR_URL = stringPreferencesKey("external_torr_url")
        val TORR_BUFFER_MB = intPreferencesKey("torr_buffer_mb")
        val AGE_MIN = intPreferencesKey("age_min")
        val HIDE_SCREEN_ONLY = booleanPreferencesKey("hide_screen_only")
        val EXTENDED_TORRENTS = booleanPreferencesKey("extended_torrents")
        val DOH_MODE = stringPreferencesKey("doh_mode")
        val PREFERRED_MIRROR = stringPreferencesKey("preferred_mirror")
        val DEVICE_ID_STRATEGY = stringPreferencesKey("device_id_strategy")
        val PERSISTED_DEVICE_ID = stringPreferencesKey("persisted_device_id")
        val CATALOG_SOURCE = stringPreferencesKey("catalog_source")
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val TORZNAB_URL = stringPreferencesKey("torznab_url")
        val TORZNAB_API_KEY = stringPreferencesKey("torznab_api_key")
        val SUBTITLE_FONT_SIZE = floatPreferencesKey("subtitle_font_size")
        val SUBTITLE_BG_ALPHA = floatPreferencesKey("subtitle_bg_alpha")
        val SUBTITLE_SCALE_PCT = intPreferencesKey("subtitle_scale_pct")
        val SUBTITLE_COLOR = stringPreferencesKey("subtitle_color")
        val SUBTITLE_BG_MODE = stringPreferencesKey("subtitle_bg_mode")
        val DOLBY_DECODER = stringPreferencesKey("dolby_decoder")
        val VOLUME_NORMALIZATION = booleanPreferencesKey("volume_normalization")
        val PLAYER_GESTURES = booleanPreferencesKey("player_gestures")
        val HUD_AUTO_HIDE_SEC = intPreferencesKey("hud_auto_hide_sec")
        val ALWAYS_SHOW_CLOCK = booleanPreferencesKey("always_show_clock")
        val PLAYER_RESIZE_MODE = stringPreferencesKey("player_resize_mode")
        val PREFERRED_STREAM_QUALITY = stringPreferencesKey("preferred_stream_quality")
        val AUTO_SKIP_ADS = booleanPreferencesKey("auto_skip_ads")
    }
}
