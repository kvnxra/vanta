package org.openstream.player.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.openstream.player.OpenStreamApplication
import org.openstream.player.core.designsystem.OpenStreamTheme
import org.openstream.player.core.model.AdSkipInterval
import org.openstream.player.core.model.ExternalSubtitle
import org.openstream.player.core.model.ResolvedStream
import org.openstream.player.data.local.DecoderPreference
import org.openstream.player.data.local.DownloadSourceType
import org.openstream.player.data.local.EpisodeWatchEntity
import org.openstream.player.data.local.WatchHistoryEntity
import org.openstream.player.data.local.WatchProgressEntity
import org.openstream.player.data.resolver.VideoCodecSupport
import java.io.File
import kotlin.math.roundToInt

/**
 * NextLib exposes its FFmpeg-extended renderers factory as [NextRenderersFactory].
 */
typealias FfmpegRenderersFactory = NextRenderersFactory

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private lateinit var launchRequest: PlayerLaunchRequest
    private val uiState = MutableStateFlow(PlayerUiState())

    private var exoPlayer: ExoPlayer? = null
    private var playerViewRef: PlayerView? = null
    private var subtitleViewRef: SubtitleView? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var currentResolvedStream: ResolvedStream? = null
    private var currentStreamUrl: String? = null
    private var currentTorrentHash: String? = null
    private var currentVideoSize: VideoSize = VideoSize.UNKNOWN
    private var adSkips: List<AdSkipInterval> = emptyList()
    private var collapsAudioLabels: Map<Int, String> = emptyMap()
    private var dvFallbackAttempted = false
    private var reserveFallbackAttempted = false

    private var tickerJob: Job? = null
    private var adSkipJob: Job? = null
    private var torrCacheJob: Job? = null

    private val appContainer by lazy { (application as OpenStreamApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val rawJson = intent.getStringExtra(EXTRA_REQUEST_JSON).orEmpty()
        launchRequest = runCatching { Json.decodeFromString<PlayerLaunchRequest>(rawJson) }
            .getOrElse {
                finish()
                return
            }

        val startEpIndex = launchRequest.episodes.indexOfFirst {
            it.season == launchRequest.initialSeason && it.episode == launchRequest.initialEpisode
        }.coerceAtLeast(0)

        uiState.update {
            it.copy(
                title = launchRequest.title,
                episodes = launchRequest.episodes,
                currentEpisodeIndex = startEpIndex,
                subtitleFontSizeSp = appContainer.currentSettings.subtitleFontSizeSp,
                subtitleBgAlpha = appContainer.currentSettings.subtitleBgAlpha
            )
        }

        initPlayer()

        setContent {
            val state by uiState.asStateFlow().collectAsStateWithLifecycle()
            OpenStreamTheme(dynamicColor = appContainer.currentSettings.dynamicColorEnabled) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                val pv = PlayerView(ctx).apply {
                                    useController = false
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    subtitleView?.visibility = View.GONE
                                    player = exoPlayer
                                }
                                val sv = SubtitleView(ctx).apply {
                                    setApplyEmbeddedStyles(false)
                                    setApplyEmbeddedFontSizes(false)
                                }
                                playerViewRef = pv
                                subtitleViewRef = sv
                                applySubtitleStyle(state.subtitleFontSizeSp, state.subtitleBgAlpha)
                                addView(
                                    pv,
                                    FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                )
                                addView(
                                    sv,
                                    FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }
                        },
                        update = {
                            applyVideoZoom(state.zoomScale)
                        }
                    )

                    PlayerHudOverlay(
                        state = state,
                        onToggleHud = {
                            uiState.update { it.copy(isHudVisible = !it.isHudVisible) }
                        },
                        onToggleLock = {
                            uiState.update { it.copy(isLocked = !it.isLocked, isHudVisible = true) }
                        },
                        onPlayPause = {
                            exoPlayer?.let { p ->
                                if (p.isPlaying) p.pause() else p.play()
                            }
                        },
                        onSeekBy = { deltaMs ->
                            exoPlayer?.let { p ->
                                val target = (p.currentPosition + deltaMs).coerceIn(0L, p.duration.coerceAtLeast(0L))
                                p.seekTo(target)
                                uiState.update { it.copy(positionMs = target) }
                            }
                        },
                        onSeekTo = { posMs ->
                            exoPlayer?.seekTo(posMs)
                            uiState.update { it.copy(positionMs = posMs) }
                        },
                        onSelectQuality = ::selectQuality,
                        onSelectAudio = ::selectAudioTrack,
                        onSelectSubtitle = ::selectSubtitleTrack,
                        onSubtitleStyleChange = { sizeSp, alpha ->
                            uiState.update { it.copy(subtitleFontSizeSp = sizeSp, subtitleBgAlpha = alpha) }
                            applySubtitleStyle(sizeSp, alpha)
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setSubtitleStyle(sizeSp, alpha)
                            }
                        },
                        onSpeedChange = { speed ->
                            exoPlayer?.playbackParameters = PlaybackParameters(speed)
                            uiState.update { it.copy(playbackSpeed = speed) }
                        },
                        onZoomChange = { zoom ->
                            uiState.update { it.copy(zoomScale = zoom) }
                            applyVideoZoom(zoom)
                        },
                        onVolumeAdjustDelta = ::adjustVolumeDelta,
                        onBoostChange = ::applyVolumeBoost,
                        onBrightnessAdjustDelta = ::adjustBrightnessDelta,
                        onSelectEpisode = ::loadEpisodeByIndex,
                        onEnterPip = ::enterPipMode,
                        onOpenExternal = ::launchExternalPlayer,
                        onBack = { finish() }
                    )
                }
            }
        }

        startCurrentMedia()
    }

    private fun initPlayer() {
        val settings = appContainer.currentSettings
        val displaySupportsDv = currentDisplaySupportsDolbyVision()
        val extMode = if (settings.decoderPreference == DecoderPreference.PREFER_FFMPEG || !displaySupportsDv) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        }

        val renderersFactory = FfmpegRenderersFactory(this)
            .setExtensionRendererMode(extMode)

        val okHttpDsFactory = OkHttpDataSource.Factory(appContainer.baseHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpDsFactory)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()

        if (!displaySupportsDv) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setPreferredVideoMimeType(MimeTypes.VIDEO_H265)
                .build()
            uiState.update { it.copy(dvFallbackActive = true) }
        }

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                uiState.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = player.duration.coerceAtLeast(0L)
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    saveProgressNow(markWatchedIfNearEnd = true)
                    val idx = uiState.value.currentEpisodeIndex
                    if (idx + 1 < uiState.value.episodes.size) {
                        loadEpisodeByIndex(idx + 1)
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTrackLists(tracks)
            }

            override fun onCues(cueGroup: CueGroup) {
                subtitleViewRef?.setCues(cueGroup.cues)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                currentVideoSize = videoSize
                val badge = if (videoSize.width > 0 && videoSize.height > 0) {
                    "${videoSize.width}x${videoSize.height}"
                } else ""
                uiState.update { it.copy(codecBadge = badge) }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                attachLoudnessEnhancer(audioSessionId)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!dvFallbackAttempted && isDolbyVisionError(error)) {
                    dvFallbackAttempted = true
                    enableDolbyVisionHevcFallback()
                    return
                }
                val reserveUrl = currentResolvedStream?.reserveUrl
                    ?.takeIf { it.isNotBlank() && it != currentStreamUrl }
                if (!reserveFallbackAttempted && reserveUrl != null) {
                    reserveFallbackAttempted = true
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val headers = currentResolvedStream?.headers.orEmpty()
                    val subs = currentResolvedStream?.subtitles.orEmpty()
                    uiState.update { it.copy(errorMessage = null, isBuffering = true) }
                    playUrl(reserveUrl, headers, subs, pos)
                    return
                }
                uiState.update {
                    it.copy(
                        isBuffering = false,
                        errorMessage = error.localizedMessage ?: "Ошибка воспроизведения"
                    )
                }
            }
        })

        exoPlayer = player
        playerViewRef?.player = player
        attachLoudnessEnhancer(player.audioSessionId)
        startTickerLoops()
    }

    private fun startCurrentMedia() {
        reserveFallbackAttempted = false
        val ep = uiState.value.episodes.getOrNull(uiState.value.currentEpisodeIndex)
        val season = ep?.season ?: launchRequest.initialSeason
        val episode = ep?.episode ?: launchRequest.initialEpisode
        val subtitleLine = if (season > 0 && episode > 0) {
            "Сезон $season • Серия $episode"
        } else ""

        uiState.update {
            it.copy(
                subtitleLine = subtitleLine,
                isBuffering = true,
                errorMessage = null
            )
        }

        lifecycleScope.launch {
            val savedProgress = appContainer.libraryDao.getProgress(
                WatchProgressEntity.buildId(
                    launchRequest.movieId,
                    launchRequest.sourceType,
                    season,
                    episode
                )
            )
            val resumePos = savedProgress?.positionMs
                ?.takeIf { it > 3000L && (savedProgress.durationMs <= 0L || it < savedProgress.durationMs * 0.95) }
                ?: launchRequest.startPositionMs

            val localPath = ep?.localMediaPath ?: launchRequest.initialLocalPath
            if (!localPath.isNullOrBlank()) {
                val subs = launchRequest.externalSubtitles.map {
                    ExternalSubtitle(it.label, it.language, it.url, it.isDefault)
                }
                val fileUri = Uri.fromFile(File(localPath)).toString()
                playUrl(fileUri, emptyMap(), subs, resumePos)
                return@launch
            }

            if (launchRequest.sourceType == DownloadSourceType.TORRENT.name) {
                val magnet = launchRequest.initialTorrentLink ?: launchRequest.initialPlaybackKey
                val torrResult = appContainer.torrServeManager.ensureReady()
                if (torrResult.isFailure) {
                    uiState.update {
                        it.copy(isBuffering = false, errorMessage = torrResult.exceptionOrNull()?.message)
                    }
                    return@launch
                }
                val client = appContainer.torrServeClient
                val hash = client.addTorrent(magnet, launchRequest.title, launchRequest.posterUrl.orEmpty())
                    .getOrElse { err ->
                        uiState.update { it.copy(isBuffering = false, errorMessage = err.message) }
                        return@launch
                    }
                currentTorrentHash = hash
                val fileIdx = ep?.torrentFileIndex ?: launchRequest.initialTorrentFileIndex ?: run {
                    val stat = client.getStreamStat(magnet).getOrNull()
                    stat?.files?.maxByOrNull { it.length }?.id ?: 1
                }
                val streamUrl = client.buildStreamPlayUrl(magnet, fileIdx)
                startTorrBufferMonitor(hash)
                playUrl(streamUrl, emptyMap(), emptyList(), resumePos)
                return@launch
            }

            val directUrl = launchRequest.directStreamUrl?.takeIf { it.isNotBlank() }
            if (directUrl != null && ep == null) {
                val subs = launchRequest.externalSubtitles.map {
                    ExternalSubtitle(it.label, it.language, it.url, it.isDefault)
                }
                val directResolved = ResolvedStream(
                    hlsUrl = directUrl,
                    headers = launchRequest.directHeaders,
                    subtitles = subs,
                    ipHint = launchRequest.directIpHint,
                    reserveUrl = launchRequest.directReserveUrl
                )
                currentResolvedStream = directResolved
                playUrl(directUrl, launchRequest.directHeaders, subs, resumePos)
                return@launch
            }

            val key = ep?.playbackKey?.takeIf { it.isNotBlank() } ?: launchRequest.initialPlaybackKey
            appContainer.mediaRepository.resolveStream(key).fold(
                onSuccess = { resolved ->
                    currentResolvedStream = resolved
                    adSkips = resolved.adSkips
                    collapsAudioLabels = resolved.audioLabels
                    val url = resolved.primaryUrl()
                    if (url.isNullOrBlank()) {
                        uiState.update { it.copy(isBuffering = false, errorMessage = "Пустой URL потока") }
                    } else {
                        playUrl(url, resolved.headers, resolved.subtitles, resumePos)
                    }
                },
                onFailure = { err ->
                    uiState.update {
                        it.copy(isBuffering = false, errorMessage = err.message ?: "Не удалось получить поток")
                    }
                }
            )
        }
    }

    private fun playUrl(
        url: String,
        headers: Map<String, String>,
        subtitles: List<ExternalSubtitle>,
        startPositionMs: Long
    ) {
        currentStreamUrl = url
        val useIpv4 = currentResolvedStream?.ipHint.equals("IPv4", ignoreCase = true)
        val httpClient = if (useIpv4) appContainer.ipv4HttpClient else appContainer.baseHttpClient
        val okHttpFactory = OkHttpDataSource.Factory(httpClient)
        if (headers.isNotEmpty()) {
            okHttpFactory.setDefaultRequestProperties(headers)
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(this, okHttpFactory))

        val subConfigs = subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(guessSubtitleMime(sub.url))
                .setLanguage(sub.language.ifBlank { "und" })
                .setLabel(sub.label)
                .setSelectionFlags(if (sub.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                .build()
        }

        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setSubtitleConfigurations(subConfigs)
            .build()

        val player = exoPlayer ?: return
        player.setMediaSource(mediaSourceFactory.createMediaSource(mediaItem))
        player.prepare()
        if (startPositionMs > 0L) {
            player.seekTo(startPositionMs)
        }
        player.playWhenReady = true

        // Populate direct quality choices if any
        val directQualities = currentResolvedStream?.directUrls.orEmpty().map { q ->
            PlayerQualityOption(
                id = "direct_${q.label}",
                label = q.label,
                height = VideoCodecSupport.qualityLabelHeight(q.label),
                directUrl = q.url,
                isSelected = q.url == url
            )
        }
        if (directQualities.isNotEmpty()) {
            uiState.update { it.copy(qualities = directQualities) }
        }
    }

    private fun refreshTrackLists(tracks: Tracks) {
        val qualities = mutableListOf<PlayerQualityOption>()
        val audioList = mutableListOf<PlayerTrackOption>()
        val subList = mutableListOf<PlayerTrackOption>()

        for ((gIdx, group) in tracks.groups.withIndex()) {
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> {
                    for (tIdx in 0 until group.length) {
                        if (!group.isTrackSupported(tIdx)) continue
                        val fmt = group.getTrackFormat(tIdx)
                        if (fmt.height > 0) {
                            qualities.add(
                                PlayerQualityOption(
                                    id = "track_${gIdx}_$tIdx",
                                    label = "${fmt.height}p",
                                    height = fmt.height,
                                    groupIndex = gIdx,
                                    trackIndex = tIdx,
                                    isSelected = group.isTrackSelected(tIdx)
                                )
                            )
                        }
                    }
                }

                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val mappedLabel = collapsAudioLabels[tIdx]
                        val fallbackLabel = fmt.label ?: fmt.language?.uppercase() ?: "Дорожка ${audioList.size + 1}"
                        audioList.add(
                            PlayerTrackOption(
                                id = "aud_${gIdx}_$tIdx",
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = mappedLabel ?: fallbackLabel,
                                isSelected = group.isTrackSelected(tIdx)
                            )
                        )
                    }
                }

                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val label = fmt.label ?: fmt.language?.uppercase() ?: "Субтитры ${subList.size + 1}"
                        subList.add(
                            PlayerTrackOption(
                                id = "sub_${gIdx}_$tIdx",
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = label,
                                isSelected = group.isTrackSelected(tIdx)
                            )
                        )
                    }
                }
            }
        }

        uiState.update { cur ->
            val mergedQualities = if (qualities.isNotEmpty()) {
                qualities.distinctBy { it.height }.sortedByDescending { it.height }
            } else {
                cur.qualities
            }
            cur.copy(
                qualities = mergedQualities,
                audioTracks = audioList,
                subtitleTracks = subList
            )
        }
    }

    private fun selectQuality(option: PlayerQualityOption) {
        val player = exoPlayer ?: return
        if (option.directUrl != null) {
            val pos = player.currentPosition
            val headers = currentResolvedStream?.headers.orEmpty()
            val subs = currentResolvedStream?.subtitles.orEmpty()
            playUrl(option.directUrl, headers, subs, pos)
            return
        }
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    private fun selectAudioTrack(option: PlayerTrackOption) {
        val player = exoPlayer ?: return
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    private fun selectSubtitleTrack(option: PlayerTrackOption?) {
        val player = exoPlayer ?: return
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun loadEpisodeByIndex(index: Int) {
        if (index !in launchRequest.episodes.indices) return
        saveProgressNow(markWatchedIfNearEnd = false)
        uiState.update { it.copy(currentEpisodeIndex = index) }
        startCurrentMedia()
    }

    private fun startTickerLoops() {
        tickerJob?.cancel()
        tickerJob = lifecycleScope.launch {
            var saveTick = 0
            while (isActive) {
                delay(1000L)
                val p = exoPlayer ?: continue
                uiState.update {
                    it.copy(
                        positionMs = p.currentPosition.coerceAtLeast(0L),
                        durationMs = p.duration.coerceAtLeast(0L),
                        bufferedPositionMs = p.bufferedPosition.coerceAtLeast(0L)
                    )
                }
                saveTick++
                if (saveTick >= 5 && p.isPlaying) {
                    saveTick = 0
                    saveProgressNow(markWatchedIfNearEnd = true)
                }
            }
        }

        adSkipJob?.cancel()
        adSkipJob = lifecycleScope.launch {
            while (isActive) {
                delay(300L)
                if (!appContainer.currentSettings.autoSkipAds || adSkips.isEmpty()) continue
                val p = exoPlayer ?: continue
                if (!p.isPlaying) continue
                val pos = p.currentPosition
                val hit = adSkips.firstOrNull { pos in it.startMs until (it.endMs - 400L) }
                if (hit != null) {
                    p.seekTo(hit.endMs)
                    uiState.update { it.copy(adSkipNotice = "Рекламный блок пропущен") }
                    launch {
                        delay(2200L)
                        uiState.update { it.copy(adSkipNotice = null) }
                    }
                }
            }
        }
    }

    private fun startTorrBufferMonitor(hash: String) {
        torrCacheJob?.cancel()
        if (hash.isBlank()) return
        torrCacheJob = lifecycleScope.launch {
            while (isActive) {
                val state = appContainer.torrServeClient.getCacheState(hash).getOrNull()
                if (state != null) {
                    val mb = state.filledBytes / (1024f * 1024f)
                    val pct = if (state.capacityBytes > 0) {
                        ((state.filledBytes * 100f) / state.capacityBytes).toInt().coerceIn(0, 100)
                    } else 0
                    uiState.update {
                        it.copy(torrBufferText = String.format("Буфер: %.1f МБ (%d%%)", mb, pct))
                    }
                }
                delay(2000L)
            }
        }
    }

    private fun currentDisplaySupportsDolbyVision(): Boolean {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        return VideoCodecSupport.displaySupportsDolbyVision(currentDisplay) &&
            VideoCodecSupport.hasHardwareDolbyVision()
    }

    private fun isDolbyVisionError(error: PlaybackException): Boolean {
        val msg = error.message.orEmpty().lowercase()
        val causeMsg = error.cause?.message.orEmpty().lowercase()
        return msg.contains("dolby") || msg.contains("dvhe") || msg.contains("dvav") ||
            causeMsg.contains("dolby-vision")
    }

    private fun enableDolbyVisionHevcFallback() {
        val player = exoPlayer ?: return
        val pos = player.currentPosition
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setPreferredVideoMimeType(MimeTypes.VIDEO_H265)
            .build()
        uiState.update { it.copy(dvFallbackActive = true, errorMessage = null) }
        player.prepare()
        if (pos > 0L) player.seekTo(pos)
        player.playWhenReady = true
    }

    private fun attachLoudnessEnhancer(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        runCatching {
            loudnessEnhancer?.release()
            loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                val boost = uiState.value.volumeBoostPercent
                val gainMb = ((boost - 100).coerceIn(0, 100)) * 15
                setTargetGain(gainMb)
                enabled = boost > 100
            }
        }
    }

    private fun applyVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(100, 200)
        uiState.update { it.copy(volumeBoostPercent = clamped) }
        runCatching {
            loudnessEnhancer?.apply {
                setTargetGain((clamped - 100) * 15)
                enabled = clamped > 100
            }
        }
    }

    private fun adjustVolumeDelta(deltaFraction: Float) {
        val audioManager = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (maxVol <= 0) {
            val nextBoost = (uiState.value.volumeBoostPercent + (deltaFraction * 100f).roundToInt())
                .coerceIn(100, 200)
            applyVolumeBoost(nextBoost)
            return
        }
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (curVol >= maxVol && deltaFraction > 0f) {
            val nextBoost = (uiState.value.volumeBoostPercent + (deltaFraction * 100f).roundToInt())
                .coerceIn(100, 200)
            applyVolumeBoost(nextBoost)
            return
        }
        val step = (deltaFraction * maxVol).roundToInt()
        val nextVol = (curVol + step).coerceIn(0, maxVol)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
        val pct = ((nextVol.toFloat() / maxVol.toFloat()) * 100f).roundToInt()
        uiState.update { it.copy(volumePercent = pct, volumeBoostPercent = 100) }
        applyVolumeBoost(100)
    }

    private fun adjustBrightnessDelta(deltaFraction: Float) {
        val lp = window.attributes
        val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
        val next = (cur + deltaFraction).coerceIn(0.02f, 1.0f)
        lp.screenBrightness = next
        window.attributes = lp
        uiState.update { it.copy(brightnessPercent = (next * 100f).roundToInt()) }
    }

    private fun applySubtitleStyle(fontSizeSp: Float, bgAlpha: Float) {
        val sv = subtitleViewRef ?: return
        val bgColor = Color.argb((bgAlpha * 255).roundToInt().coerceIn(0, 230), 0, 0, 0)
        sv.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
        sv.setStyle(
            CaptionStyleCompat(
                Color.WHITE,
                bgColor,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                Typeface.DEFAULT_BOLD
            )
        )
    }

    private fun applyVideoZoom(scale: Float) {
        val pv = playerViewRef ?: return
        pv.videoSurfaceView?.apply {
            scaleX = scale
            scaleY = scale
        }
    }

    private fun enterPipMode() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val w = currentVideoSize.width.takeIf { it > 0 } ?: 16
        val h = currentVideoSize.height.takeIf { it > 0 } ?: 9
        val ratio = Rational(w, h).let {
            val f = it.toFloat()
            when {
                f < 0.42f -> Rational(1, 2)
                f > 2.39f -> Rational(239, 100)
                else -> it
            }
        }
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .build()
        enterPictureInPictureMode(params)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (exoPlayer?.isPlaying == true) {
            enterPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        uiState.update { it.copy(isInPip = isInPictureInPictureMode) }
    }

    private fun launchExternalPlayer() {
        val url = currentStreamUrl ?: return
        saveProgressNow(markWatchedIfNearEnd = false)
        exoPlayer?.pause()

        val uri = if (url.startsWith("file://")) {
            val file = File(Uri.parse(url).path.orEmpty())
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        } else {
            Uri.parse(url)
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("title", launchRequest.title)
            putExtra("position", exoPlayer?.currentPosition?.toInt() ?: 0)
            currentResolvedStream?.headers?.takeIf { it.isNotEmpty() }?.let { hdr ->
                val flat = hdr.flatMap { listOf(it.key, it.value) }.toTypedArray()
                putExtra("headers", flat)
            }
        }
        runCatching {
            startActivity(Intent.createChooser(intent, "Открыть во внешнем плеере"))
        }
    }

    private fun saveProgressNow(markWatchedIfNearEnd: Boolean) {
        val player = exoPlayer ?: return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        val ep = uiState.value.episodes.getOrNull(uiState.value.currentEpisodeIndex)
        val season = ep?.season ?: launchRequest.initialSeason
        val episode = ep?.episode ?: launchRequest.initialEpisode

        lifecycleScope.launch {
            val dao = appContainer.libraryDao
            dao.upsertHistory(
                WatchHistoryEntity(
                    movieId = launchRequest.movieId,
                    mediaType = launchRequest.mediaType,
                    title = launchRequest.title,
                    posterUrl = launchRequest.posterUrl,
                    watchedAt = System.currentTimeMillis()
                )
            )
            dao.upsertProgress(
                WatchProgressEntity(
                    id = WatchProgressEntity.buildId(
                        launchRequest.movieId,
                        launchRequest.sourceType,
                        season,
                        episode
                    ),
                    movieId = launchRequest.movieId,
                    mediaType = launchRequest.mediaType,
                    sourceType = launchRequest.sourceType,
                    season = season,
                    episode = episode,
                    positionMs = pos,
                    durationMs = dur,
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (markWatchedIfNearEnd && season > 0 && episode > 0 && dur > 0L && pos >= (dur * 0.90)) {
                dao.upsertEpisodeWatch(
                    EpisodeWatchEntity(
                        id = EpisodeWatchEntity.buildId(launchRequest.movieId, season, episode),
                        movieId = launchRequest.movieId,
                        season = season,
                        episode = episode
                    )
                )
            }
        }
    }

    override fun onPause() {
        saveProgressNow(markWatchedIfNearEnd = true)
        if (!isInPictureInPictureMode) {
            exoPlayer?.pause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        adSkipJob?.cancel()
        torrCacheJob?.cancel()
        val hashToClean = currentTorrentHash
        if (!hashToClean.isNullOrBlank()) {
            val client = appContainer.torrServeClient
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                client.cleanupPlaybackSession(hashToClean)
            }
        }
        runCatching { loudnessEnhancer?.release() }
        exoPlayer?.release()
        exoPlayer = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun guessSubtitleMime(url: String): String {
        val clean = url.substringBefore('?').lowercase()
        return when {
            clean.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
            clean.endsWith(".ass") || clean.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            else -> MimeTypes.TEXT_VTT
        }
    }

    companion object {
        private const val EXTRA_REQUEST_JSON = "player_launch_request"

        fun createIntent(context: Context, request: PlayerLaunchRequest): Intent {
            return Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_REQUEST_JSON, Json.encodeToString(request))
            }
        }
    }
}
