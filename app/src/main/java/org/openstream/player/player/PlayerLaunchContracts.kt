package org.openstream.player.player

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import org.openstream.player.data.local.DownloadSourceType

@Immutable
@Serializable
data class PlayerEpisodeEntry(
    val season: Int = 0,
    val episode: Int = 0,
    val title: String = "",
    val playbackKey: String = "",
    val localMediaPath: String? = null,
    val torrentFileIndex: Int? = null,
    val fileName: String = "",
    val containerFormat: String = ""
)

@Immutable
@Serializable
data class PlayerExternalSubEntry(
    val label: String,
    val language: String,
    val url: String,
    val isDefault: Boolean = false
)

@Immutable
@Serializable
data class PlayerLaunchRequest(
    val movieId: String,
    val title: String,
    val year: Int? = null,
    val mediaType: String = "movie",
    val posterUrl: String? = null,
    val sourceType: String = DownloadSourceType.STREAM.name,
    val initialSeason: Int = 0,
    val initialEpisode: Int = 0,
    val initialPlaybackKey: String = "",
    val initialLocalPath: String? = null,
    val initialTorrentLink: String? = null,
    val initialTorrentHash: String? = null,
    val initialTorrentFileIndex: Int? = null,
    val initialContainerFormat: String? = null,
    val initialVoiceLabel: String? = null,
    val startPositionMs: Long = 0L,
    val episodes: List<PlayerEpisodeEntry> = emptyList(),
    val externalSubtitles: List<PlayerExternalSubEntry> = emptyList(),
    val directStreamUrl: String? = null,
    val directReserveUrl: String? = null,
    val directIpHint: String? = null,
    val directHeaders: Map<String, String> = emptyMap()
)
