package org.openstream.player.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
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
import org.openstream.player.data.local.SubtitleDelayEntity
import org.openstream.player.data.local.WatchHistoryEntity
import org.openstream.player.data.local.WatchProgressEntity
import org.openstream.player.data.resolver.VideoCodecSupport
import org.openstream.player.data.torrserver.TorrServeClient
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * NextLib exposes its FFmpeg-extended renderers factory as [NextRenderersFactory].
 */
typealias FfmpegRenderersFactory = NextRenderersFactory

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    private lateinit var launchRequest: PlayerLaunchRequest
    private val uiState = MutableStateFlow(PlayerUiState())
    private val positionMsState = mutableLongStateOf(0L)
    private val durationMsState = mutableLongStateOf(0L)
    private val bufferedPositionMsState = mutableLongStateOf(0L)

    private var exoPlayer: ExoPlayer? = null
    private var playerViewRef: PlayerView? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var dynamicsProcessing: Any? = null

    private var currentResolvedStream: ResolvedStream? = null
    private var currentStreamUrl: String? = null
    private var currentStreamHeaders: Map<String, String> = emptyMap()
    private var currentStreamSubtitles: List<ExternalSubtitle> = emptyList()
    private var currentTorrentHash: String? = null
    private var currentTorrentFileId: Int = 0
    private var currentKnownContainer: String = ""
    private var currentVideoBitrateBps: Int = 0
    private var currentAudioBitrateBps: Int = 0
    private var currentFileSizeBytes: Long = 0L
    private var currentVideoSize: VideoSize = VideoSize.UNKNOWN
    private var adSkips: List<AdSkipInterval> = emptyList()
    private var collapsAudioLabels: Map<Int, String> = emptyMap()
    private var dvFallbackAttempted = false
    private var reserveFallbackAttempted = false
    private val subtitleDelayController = SubtitleDelayController()

    private var tickerJob: Job? = null
    private var adSkipJob: Job? = null
    private var torrCacheJob: Job? = null

    private val appContainer by lazy { (application as OpenStreamApplication).container }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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
            if (launchRequest.initialTorrentFileIndex != null && it.torrentFileIndex != null) {
                it.torrentFileIndex == launchRequest.initialTorrentFileIndex
            } else {
                it.season == launchRequest.initialSeason && it.episode == launchRequest.initialEpisode
            }
        }.coerceAtLeast(0)

        currentTorrentHash = launchRequest.initialTorrentHash?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
        currentTorrentFileId = launchRequest.initialTorrentFileIndex ?: 0
        currentKnownContainer = launchRequest.initialContainerFormat.orEmpty()

        val settings = appContainer.currentSettings
        val decoderLabel = if (settings.decoderPreference == DecoderPreference.PREFER_FFMPEG) {
            "FFmpeg"
        } else {
            "Аппаратный"
        }

        uiState.update {
            it.copy(
                title = launchRequest.title,
                year = launchRequest.year,
                episodes = launchRequest.episodes,
                currentEpisodeIndex = startEpIndex,
                isTorrent = launchRequest.sourceType == DownloadSourceType.TORRENT.name,
                voiceLabel = launchRequest.initialVoiceLabel.orEmpty(),
                streamContainerFormat = currentKnownContainer,
                isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
                decoderLabel = decoderLabel,
                dolbyDecoderLabel = settings.dolbyDecoderMode,
                volumeNormalizationEnabled = settings.volumeNormalizationEnabled,
                gesturesEnabled = settings.playerGesturesEnabled,
                autoHideSeconds = settings.hudAutoHideSeconds,
                alwaysShowClock = settings.alwaysShowClock,
                resizeModeLabel = settings.playerResizeMode,
                subtitleFontSizeSp = settings.subtitleFontSizeSp,
                subtitleBgAlpha = settings.subtitleBgAlpha,
                subtitleScalePercent = settings.subtitleScalePercent,
                subtitleColor = settings.subtitleColor,
                subtitleBgMode = settings.subtitleBgMode,
                videoDecoderName = decoderLabel
            )
        }

        initPlayer()

        setContent {
            OpenStreamTheme {
                val state by uiState.collectAsStateWithLifecycle()
                var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
                var hasOpenModal by remember { mutableStateOf(false) }

                LaunchedEffect(
                    state.isHudVisible,
                    state.isPlaying,
                    state.autoHideSeconds,
                    hasOpenModal,
                    lastInteractionMs
                ) {
                    if (state.isHudVisible && state.isPlaying && !hasOpenModal) {
                        delay(state.autoHideSeconds.coerceIn(3, 15) * 1000L)
                        uiState.update { it.copy(isHudVisible = false) }
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                val pv = PlayerView(ctx).apply {
                                    useController = false
                                    player = exoPlayer
                                    resizeMode = resolveResizeMode(state.resizeModeLabel)
                                }
                                playerViewRef = pv
                                applySubtitleStyle(
                                    scalePercent = state.subtitleScalePercent,
                                    colorLabel = state.subtitleColor,
                                    bgMode = state.subtitleBgMode
                                )
                                addView(
                                    pv,
                                    FrameLayout.LayoutParams(
                                        FrameLayout.LayoutParams.MATCH_PARENT,
                                        FrameLayout.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }
                        },
                        update = {
                            applyResizeModeAndZoom(state.resizeModeLabel, state.zoomScale)
                            applySubtitleStyle(
                                scalePercent = state.subtitleScalePercent,
                                colorLabel = state.subtitleColor,
                                bgMode = state.subtitleBgMode
                            )
                        }
                    )

                    PlayerHudOverlay(
                        state = state,
                        positionMsProvider = { positionMsState.longValue },
                        durationMsProvider = { durationMsState.longValue },
                        onUserInteraction = {
                            lastInteractionMs = System.currentTimeMillis()
                        },
                        onToggleHud = {
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(isHudVisible = !it.isHudVisible) }
                        },
                        onToggleLock = {
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(isLocked = !it.isLocked, isHudVisible = true) }
                        },
                        onPlayPause = {
                            lastInteractionMs = System.currentTimeMillis()
                            exoPlayer?.let { p ->
                                if (p.playWhenReady && (p.isPlaying || p.playbackState == Player.STATE_BUFFERING)) {
                                    p.pause()
                                } else {
                                    p.play()
                                }
                            }
                        },
                        onSeekBy = { deltaMs ->
                            lastInteractionMs = System.currentTimeMillis()
                            exoPlayer?.let { p ->
                                val target = (p.currentPosition + deltaMs).coerceIn(0L, p.duration.coerceAtLeast(0L))
                                clearSubtitleViewCues()
                                p.seekTo(target)
                                positionMsState.longValue = target
                            }
                        },
                        onSeekTo = { posMs ->
                            lastInteractionMs = System.currentTimeMillis()
                            clearSubtitleViewCues()
                            exoPlayer?.seekTo(posMs)
                            positionMsState.longValue = posMs
                        },
                        onSelectQuality = ::selectQuality,
                        onSelectAudio = ::selectAudioTrack,
                        onSelectSubtitle = ::selectSubtitleTrack,
                        onSpeedChange = { speed ->
                            lastInteractionMs = System.currentTimeMillis()
                            exoPlayer?.playbackParameters = PlaybackParameters(speed)
                            uiState.update { it.copy(playbackSpeed = speed) }
                        },
                        onResizeModeChange = { mode ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(resizeModeLabel = mode) }
                            applyResizeModeAndZoom(mode, uiState.value.zoomScale)
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setPlayerResizeMode(mode)
                            }
                        },
                        onZoomChange = { zoom ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(zoomScale = zoom) }
                            applyResizeModeAndZoom(uiState.value.resizeModeLabel, zoom)
                        },
                        onDecoderPreferenceChange = { label ->
                            lastInteractionMs = System.currentTimeMillis()
                            val pref = if (label == "FFmpeg") {
                                DecoderPreference.PREFER_FFMPEG
                            } else {
                                DecoderPreference.AUTO_HW_FIRST
                            }
                            uiState.update { it.copy(decoderLabel = label, videoDecoderName = label) }
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setDecoderPreference(pref)
                            }
                            rebuildPlayerPreservingPosition(
                                decoderPref = pref,
                                dolbyMode = uiState.value.dolbyDecoderLabel
                            )
                        },
                        onDolbyDecoderChange = { mode ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(dolbyDecoderLabel = mode) }
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setDolbyDecoderMode(mode)
                            }
                            val pref = if (uiState.value.decoderLabel == "FFmpeg") {
                                DecoderPreference.PREFER_FFMPEG
                            } else {
                                DecoderPreference.AUTO_HW_FIRST
                            }
                            rebuildPlayerPreservingPosition(decoderPref = pref, dolbyMode = mode)
                        },
                        onVolumeNormalizationChange = { enabled ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(volumeNormalizationEnabled = enabled) }
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setVolumeNormalizationEnabled(enabled)
                            }
                            exoPlayer?.audioSessionId?.let(::attachAudioEffects)
                        },
                        onGesturesEnabledChange = { enabled ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(gesturesEnabled = enabled) }
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setPlayerGesturesEnabled(enabled)
                            }
                        },
                        onHudAutoHideSecondsChange = { sec ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(autoHideSeconds = sec) }
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setHudAutoHideSeconds(sec)
                            }
                        },
                        onAlwaysShowClockChange = { enabled ->
                            lastInteractionMs = System.currentTimeMillis()
                            uiState.update { it.copy(alwaysShowClock = enabled) }
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setAlwaysShowClock(enabled)
                            }
                        },
                        onSubtitleAppearanceChange = { scalePercent, colorLabel, bgMode ->
                            lastInteractionMs = System.currentTimeMillis()
                            val fontSizeSp = 18f * (scalePercent.coerceIn(75, 200) / 100f)
                            val alpha = when (bgMode) {
                                "Без фона" -> 0f
                                "Чёрный" -> 1.0f
                                else -> 0.53f
                            }
                            uiState.update {
                                it.copy(
                                    subtitleScalePercent = scalePercent,
                                    subtitleColor = colorLabel,
                                    subtitleBgMode = bgMode,
                                    subtitleFontSizeSp = fontSizeSp,
                                    subtitleBgAlpha = alpha
                                )
                            }
                            applySubtitleStyle(scalePercent, colorLabel, bgMode)
                            lifecycleScope.launch {
                                appContainer.settingsDataStore.setSubtitleAppearance(scalePercent, colorLabel, bgMode)
                            }
                        },
                        onSubtitleDelayChange = { delayMs ->
                            lastInteractionMs = System.currentTimeMillis()
                            updateSubtitleDelay(delayMs)
                        },
                        onVolumeAdjustDelta = ::adjustVolumeDelta,
                        onBoostChange = ::applyVolumeBoost,
                        onBrightnessAdjustDelta = ::adjustBrightnessDelta,
                        onSelectEpisode = ::loadEpisodeByIndex,
                        onEnterPip = ::enterPipMode,
                        onOpenExternal = ::launchExternalPlayer,
                        onBack = { finish() },
                        onModalVisibilityChange = { open ->
                            hasOpenModal = open
                            if (open) lastInteractionMs = System.currentTimeMillis()
                        }
                    )
                }
            }
        }

        startCurrentMedia()
    }

    private fun createMediaSourceFactory(
        dataSourceFactory: DefaultDataSource.Factory
    ): DefaultMediaSourceFactory {
        val baseExtractors = DefaultExtractorsFactory()
            .setSubtitleParserFactory(DefaultSubtitleParserFactory())
            .experimentalSetTextTrackTranscodingEnabled(true)
        val offsetExtractors = OffsetExtractorsFactory(
            delayController = subtitleDelayController,
            baseFactory = baseExtractors
        )
        val offsetSubtitleParserFactory = OffsetSubtitleParserFactory(
            delayController = subtitleDelayController,
            delegate = DefaultSubtitleParserFactory()
        )
        return DefaultMediaSourceFactory(dataSourceFactory, offsetExtractors)
            .setSubtitleParserFactory(offsetSubtitleParserFactory)
            .experimentalParseSubtitlesDuringExtraction(true)
    }

    private fun initPlayer(
        decoderPreference: DecoderPreference = appContainer.currentSettings.decoderPreference,
        dolbyDecoderMode: String = appContainer.currentSettings.dolbyDecoderMode
    ) {
        val displaySupportsDv = currentDisplaySupportsDolbyVision()
        val hasHardwareHevc = VideoCodecSupport.hasHardwareHevc()
        val extMode = when {
            decoderPreference == DecoderPreference.PREFER_FFMPEG ->
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            !displaySupportsDv && hasHardwareHevc ->
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            !displaySupportsDv ->
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            dolbyDecoderMode == "FFmpeg" ->
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            else ->
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
        }

        val renderersFactory = FfmpegRenderersFactory(this)
            .setExtensionRendererMode(extMode)
            .setEnableDecoderFallback(true)
            .setAllowedVideoJoiningTimeMs(5000L)

        val okHttpDsFactory = OkHttpDataSource.Factory(appContainer.baseHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(this, okHttpDsFactory)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(createMediaSourceFactory(dataSourceFactory))
            .build()

        if (!displaySupportsDv) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setPreferredVideoMimeType(MimeTypes.VIDEO_H265)
                .build()
            uiState.update { it.copy(dvFallbackActive = true) }
        }

        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                uiState.update { it.copy(videoDecoderName = decoderName) }
            }
        })

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                uiState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                uiState.update { it.copy(playWhenReady = playWhenReady) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                durationMsState.longValue = player.duration.coerceAtLeast(0L)
                uiState.update {
                    it.copy(
                        isBuffering = buffering,
                        playWhenReady = player.playWhenReady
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

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                ) {
                    clearSubtitleViewCues()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                currentVideoSize = videoSize
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val resolution = "${videoSize.width}×${videoSize.height}"
                    val badge = "${videoSize.height}p"
                    uiState.update {
                        it.copy(
                            codecBadge = badge,
                            videoResolution = resolution
                        )
                    }
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                attachAudioEffects(audioSessionId)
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
        attachAudioEffects(player.audioSessionId)
        startTickerLoops()
    }

    private fun rebuildPlayerPreservingPosition(
        decoderPref: DecoderPreference,
        dolbyMode: String
    ) {
        val url = currentStreamUrl ?: return
        val oldPlayer = exoPlayer
        val pos = oldPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val wasPlaying = oldPlayer?.isPlaying ?: true
        val speed = uiState.value.playbackSpeed

        releaseAudioEffects()
        clearSubtitleViewCues()
        tickerJob?.cancel()
        adSkipJob?.cancel()
        oldPlayer?.release()
        exoPlayer = null

        initPlayer(decoderPreference = decoderPref, dolbyDecoderMode = dolbyMode)
        exoPlayer?.playbackParameters = PlaybackParameters(speed)
        playUrl(url, currentStreamHeaders, currentStreamSubtitles, pos)
        exoPlayer?.playWhenReady = wasPlaying
    }

    private fun startCurrentMedia() {
        reserveFallbackAttempted = false
        val ep = uiState.value.episodes.getOrNull(uiState.value.currentEpisodeIndex)
        val season = ep?.season ?: launchRequest.initialSeason
        val episode = ep?.episode ?: launchRequest.initialEpisode
        val epTitle = ep?.title?.trim().orEmpty()
        val subtitleLine = when {
            season > 0 && episode > 0 && epTitle.isNotBlank() -> "Сезон $season, Серия $episode «$epTitle»"
            season > 0 && episode > 0 -> "Сезон $season, Серия $episode"
            epTitle.isNotBlank() -> epTitle
            else -> ""
        }

        val epContainer = ep?.containerFormat?.takeIf { it.isNotBlank() }
            ?: ep?.fileName?.let { TorrServeClient.containerFormatFromFileName(it) }
            ?: launchRequest.initialContainerFormat?.takeIf { it.isNotBlank() }
            ?: ""
        currentKnownContainer = epContainer
        currentTorrentFileId = ep?.torrentFileIndex ?: launchRequest.initialTorrentFileIndex ?: 0

        uiState.update {
            it.copy(
                subtitleLine = subtitleLine,
                currentFileName = ep?.fileName.orEmpty(),
                streamContainerFormat = epContainer,
                codecBadge = "",
                activeAudioLabel = "",
                isBuffering = true,
                errorMessage = null,
                torrStageText = if (launchRequest.sourceType == DownloadSourceType.TORRENT.name) "Запуск TorrServe..." else ""
            )
        }

        lifecycleScope.launch {
            val isTorrent = launchRequest.sourceType == DownloadSourceType.TORRENT.name
            val initialHash = currentTorrentHash.orEmpty()
            val savedProgress = if (isTorrent && initialHash.isNotBlank() && currentTorrentFileId > 0) {
                appContainer.libraryDao.getTorrentFileProgress(initialHash, currentTorrentFileId)
            } else {
                appContainer.libraryDao.getProgress(
                    WatchProgressEntity.buildId(
                        launchRequest.movieId,
                        launchRequest.sourceType,
                        season,
                        episode
                    )
                )
            }
            val resumePos = savedProgress?.positionMs
                ?.takeIf { it > 3000L && (savedProgress.durationMs <= 0L || it < savedProgress.durationMs * 0.95) }
                ?: launchRequest.startPositionMs

            val localPath = ep?.localMediaPath ?: launchRequest.initialLocalPath
            if (!localPath.isNullOrBlank()) {
                val delayKey = SubtitleDelayEntity.buildMovieKey(launchRequest.movieId)
                val savedDelayMs = appContainer.libraryDao.getSubtitleDelayMs(delayKey) ?: 0L
                applySubtitleDelayState(savedDelayMs)
                val subs = launchRequest.externalSubtitles.map {
                    ExternalSubtitle(it.label, it.language, it.url, it.isDefault)
                }
                val fileUri = Uri.fromFile(File(localPath)).toString()
                playUrl(fileUri, emptyMap(), subs, resumePos)
                return@launch
            }

            if (isTorrent) {
                val magnet = launchRequest.initialTorrentLink ?: launchRequest.initialPlaybackKey
                uiState.update { it.copy(torrStageText = "Запуск TorrServe...") }
                val torrResult = appContainer.torrServeManager.ensureReady()
                if (torrResult.isFailure) {
                    uiState.update {
                        it.copy(
                            isBuffering = false,
                            torrStageText = "",
                            errorMessage = torrResult.exceptionOrNull()?.message
                        )
                    }
                    return@launch
                }
                uiState.update { it.copy(torrStageText = "Получение метаданных...") }
                val client = appContainer.torrServeClient
                val added = client.addTorrentWithStats(magnet, launchRequest.title, launchRequest.posterUrl.orEmpty())
                    .getOrElse { err ->
                        uiState.update {
                            it.copy(
                                isBuffering = false,
                                torrStageText = "",
                                errorMessage = err.message
                            )
                        }
                        return@launch
                    }
                val resolvedHash = added.hash.ifBlank { initialHash }.lowercase(Locale.ROOT)
                currentTorrentHash = resolvedHash

                var targetFileId = ep?.torrentFileIndex ?: launchRequest.initialTorrentFileIndex ?: 0
                var targetFileName = ep?.fileName.orEmpty()
                val filesFromAdd = added.files
                val matchedFromAdd = if (targetFileId > 0) {
                    filesFromAdd.firstOrNull { it.id == targetFileId }
                } else {
                    filesFromAdd.firstOrNull()
                }
                if (matchedFromAdd != null) {
                    targetFileId = matchedFromAdd.id
                    if (targetFileName.isBlank()) targetFileName = matchedFromAdd.fileName
                    currentFileSizeBytes = matchedFromAdd.length
                } else if (targetFileId <= 0) {
                    val stat = client.getStreamStat(resolvedHash.ifBlank { magnet }).getOrNull()
                        ?: client.getStreamStat(magnet).getOrNull()
                    val picked = stat?.files?.firstOrNull()
                    if (picked != null) {
                        targetFileId = picked.id
                        targetFileName = picked.fileName
                        currentFileSizeBytes = picked.length
                    } else {
                        targetFileId = 1
                    }
                }
                currentTorrentFileId = targetFileId
                val extContainer = TorrServeClient.containerFormatFromFileName(targetFileName)
                    ?: currentKnownContainer
                currentKnownContainer = extContainer
                uiState.update {
                    it.copy(
                        currentFileName = targetFileName,
                        streamContainerFormat = extContainer,
                        torrStageText = "Подключение к пирам..."
                    )
                }

                val torrentResumePos = if (resolvedHash.isNotBlank() && resolvedHash != initialHash) {
                    appContainer.libraryDao.getTorrentFileProgress(resolvedHash, targetFileId)
                        ?.positionMs
                        ?.takeIf { it > 3000L }
                        ?: resumePos
                } else {
                    resumePos
                }

                val delayKey = if (resolvedHash.isNotBlank() && targetFileId > 0) {
                    SubtitleDelayEntity.buildTorrentKey(resolvedHash, targetFileId)
                } else {
                    SubtitleDelayEntity.buildMovieKey(launchRequest.movieId)
                }
                val savedDelayMs = appContainer.libraryDao.getSubtitleDelayMs(delayKey) ?: 0L
                applySubtitleDelayState(savedDelayMs)

                val streamUrl = client.buildStreamPlayUrl(resolvedHash.ifBlank { magnet }, targetFileId)
                startTorrBufferMonitor(resolvedHash, magnet)
                playUrl(streamUrl, emptyMap(), emptyList(), torrentResumePos)
                return@launch
            }

            val savedMovieDelayMs = appContainer.libraryDao
                .getSubtitleDelayMs(SubtitleDelayEntity.buildMovieKey(launchRequest.movieId)) ?: 0L
            applySubtitleDelayState(savedMovieDelayMs)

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
        currentStreamHeaders = headers
        currentStreamSubtitles = subtitles

        val useIpv4 = currentResolvedStream?.ipHint.equals("IPv4", ignoreCase = true)
        val httpClient = if (useIpv4) appContainer.ipv4HttpClient else appContainer.baseHttpClient
        val okHttpFactory = OkHttpDataSource.Factory(httpClient)
        if (headers.isNotEmpty()) {
            okHttpFactory.setDefaultRequestProperties(headers)
        }
        val mediaSourceFactory = createMediaSourceFactory(DefaultDataSource.Factory(this, okHttpFactory))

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

        val detected = detectContainerFormat(url, null)
        uiState.update {
            it.copy(streamContainerFormat = currentKnownContainer.ifBlank { detected })
        }

        val player = exoPlayer ?: return
        clearSubtitleViewCues()
        player.setMediaSource(mediaSourceFactory.createMediaSource(mediaItem))
        player.prepare()
        if (startPositionMs > 0L) {
            player.seekTo(startPositionMs)
        }
        player.playWhenReady = true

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
        val rawAudioList = mutableListOf<PlayerTrackOption>()
        val subList = mutableListOf<PlayerTrackOption>()

        var selectedVideoFormat: Format? = null
        var fallbackVideoFormat: Format? = null
        var selectedAudioFormat: Format? = null
        var fallbackAudioFormat: Format? = null

        for ((gIdx, group) in tracks.groups.withIndex()) {
            when (group.type) {
                C.TRACK_TYPE_VIDEO -> {
                    for (tIdx in 0 until group.length) {
                        if (!group.isTrackSupported(tIdx)) continue
                        val fmt = group.getTrackFormat(tIdx)
                        if (fallbackVideoFormat == null) fallbackVideoFormat = fmt
                        val selected = group.isTrackSelected(tIdx)
                        if (selected) selectedVideoFormat = fmt
                        if (fmt.height > 0) {
                            qualities.add(
                                PlayerQualityOption(
                                    id = "track_${gIdx}_$tIdx",
                                    label = "${fmt.height}p",
                                    height = fmt.height,
                                    groupIndex = gIdx,
                                    trackIndex = tIdx,
                                    isSelected = selected
                                )
                            )
                        }
                    }
                }

                C.TRACK_TYPE_AUDIO -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        if (fallbackAudioFormat == null) fallbackAudioFormat = fmt
                        val selected = group.isTrackSelected(tIdx)
                        if (selected) selectedAudioFormat = fmt
                        val mappedLabel = collapsAudioLabels[tIdx]
                        val langCode = fmt.language.orEmpty()
                        val fallbackLabel = fmt.label?.takeIf { it.isNotBlank() }
                            ?: formatLanguageName(langCode).takeIf { it.isNotBlank() }
                            ?: "Дорожка ${rawAudioList.size + 1}"
                        rawAudioList.add(
                            PlayerTrackOption(
                                id = "aud_${gIdx}_$tIdx",
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = mappedLabel ?: fallbackLabel,
                                isSelected = selected,
                                language = langCode,
                                channelCount = fmt.channelCount,
                                codecs = fmt.sampleMimeType ?: fmt.codecs.orEmpty()
                            )
                        )
                    }
                }

                C.TRACK_TYPE_TEXT -> {
                    for (tIdx in 0 until group.length) {
                        val fmt = group.getTrackFormat(tIdx)
                        val langCode = fmt.language.orEmpty()
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: formatLanguageName(langCode).takeIf { it.isNotBlank() }
                            ?: "Субтитры ${subList.size + 1}"
                        subList.add(
                            PlayerTrackOption(
                                id = "sub_${gIdx}_$tIdx",
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = label,
                                isSelected = group.isTrackSelected(tIdx),
                                language = langCode
                            )
                        )
                    }
                }
            }
        }

        val deduplicatedAudio = PlayerTrackDeduplicator.deduplicateAudioTracks(rawAudioList)
        val activeVideo = selectedVideoFormat ?: fallbackVideoFormat
        val activeAudioFmt = selectedAudioFormat ?: fallbackAudioFormat
        val selectedAudioOpt = deduplicatedAudio.firstOrNull { it.isSelected } ?: deduplicatedAudio.firstOrNull()

        currentVideoBitrateBps = activeVideo?.bitrate?.takeIf { it > 0 } ?: currentVideoBitrateBps
        currentAudioBitrateBps = activeAudioFmt?.bitrate?.takeIf { it > 0 } ?: currentAudioBitrateBps

        val activeAudioDisplay = selectedAudioOpt?.label
            ?.takeIf { it.isNotBlank() }
            ?: formatLanguageName(activeAudioFmt?.language.orEmpty())

        val channelsLabel = formatChannelLayout(
            activeAudioFmt?.channelCount?.takeIf { it > 0 } ?: selectedAudioOpt?.channelCount ?: 0
        )

        uiState.update { cur ->
            val mergedQualities = if (qualities.isNotEmpty()) {
                qualities.distinctBy { it.height }.sortedByDescending { it.height }
            } else {
                cur.qualities
            }
            val heightBadge = activeVideo?.height?.takeIf { it > 0 }?.let { "${it}p" } ?: cur.codecBadge
            val resolutionLabel = if (activeVideo != null && activeVideo.width > 0 && activeVideo.height > 0) {
                "${activeVideo.width}×${activeVideo.height}"
            } else {
                cur.videoResolution
            }
            val detectedContainer = detectContainerFormat(currentStreamUrl.orEmpty(), activeVideo)
            cur.copy(
                qualities = mergedQualities,
                audioTracks = deduplicatedAudio,
                subtitleTracks = subList,
                codecBadge = heightBadge,
                streamContainerFormat = currentKnownContainer.ifBlank { detectedContainer },
                videoCodec = formatVideoCodecLabel(activeVideo),
                videoResolution = resolutionLabel,
                videoDynamicRange = detectDynamicRange(activeVideo),
                audioChannelsLabel = channelsLabel,
                audioCodec = formatAudioCodecLabel(activeAudioFmt),
                activeAudioLabel = activeAudioDisplay,
                torrBitrateText = formatBitrateText()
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
        clearSubtitleViewCues()
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        player.trackSelectionParameters = builder.build()
        if (option != null) {
            player.seekTo(player.currentPosition.coerceAtLeast(0L))
        }
    }

    private fun clearSubtitleViewCues() {
        playerViewRef?.subtitleView?.setCues(emptyList())
    }

    private fun currentSubtitleDelayKey(): String {
        val isTorrent = launchRequest.sourceType == DownloadSourceType.TORRENT.name
        val tHash = currentTorrentHash.orEmpty().lowercase(Locale.ROOT)
        val tFileId = currentTorrentFileId
        return if (isTorrent && tHash.isNotBlank() && tFileId > 0) {
            SubtitleDelayEntity.buildTorrentKey(tHash, tFileId)
        } else {
            SubtitleDelayEntity.buildMovieKey(launchRequest.movieId)
        }
    }

    private fun applySubtitleDelayState(delayMs: Long) {
        val clamped = subtitleDelayController.setDelayMs(delayMs)
        uiState.update { it.copy(subtitleDelayMs = clamped) }
    }

    private fun updateSubtitleDelay(delayMs: Long) {
        val clamped = subtitleDelayController.setDelayMs(delayMs)
        uiState.update { it.copy(subtitleDelayMs = clamped) }
        clearSubtitleViewCues()
        exoPlayer?.let { player ->
            val pos = player.currentPosition.coerceAtLeast(0L)
            player.seekTo(pos)
        }
        val key = currentSubtitleDelayKey()
        lifecycleScope.launch(Dispatchers.IO) {
            if (clamped == 0L) {
                appContainer.libraryDao.deleteSubtitleDelay(key)
            } else {
                appContainer.libraryDao.upsertSubtitleDelay(
                    SubtitleDelayEntity(
                        delayKey = key,
                        delayMs = clamped,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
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
                positionMsState.longValue = p.currentPosition.coerceAtLeast(0L)
                durationMsState.longValue = p.duration.coerceAtLeast(0L)
                bufferedPositionMsState.longValue = p.bufferedPosition.coerceAtLeast(0L)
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

    private fun startTorrBufferMonitor(hash: String, magnet: String) {
        torrCacheJob?.cancel()
        if (hash.isBlank() && magnet.isBlank()) return
        val statQuery = hash.ifBlank { magnet }
        torrCacheJob = lifecycleScope.launch {
            while (isActive) {
                val cache = if (hash.isNotBlank()) {
                    appContainer.torrServeClient.getCacheState(hash).getOrNull()
                } else null
                val stat = appContainer.torrServeClient.getStreamStat(statQuery).getOrNull()
                    ?: if (magnet.isNotBlank() && magnet != statQuery) {
                        appContainer.torrServeClient.getStreamStat(magnet).getOrNull()
                    } else null
                if (cache != null || stat != null) {
                    val configuredLimitBytes = appContainer.currentSettings.torrBufferSizeMb.toLong() * 1024L * 1024L
                    val capacityBytes = cache?.capacityBytes?.takeIf { it > 0L } ?: configuredLimitBytes
                    val filledBytes = cache?.filledBytes?.takeIf { it > 0L } ?: stat?.preloadedBytes ?: 0L
                    val filledMb = filledBytes / (1024f * 1024f)
                    val limitMb = capacityBytes / (1024f * 1024f)
                    val pct = if (capacityBytes > 0L) {
                        ((filledBytes * 100f) / capacityBytes).toInt().coerceIn(0, 100)
                    } else 0
                    val activePeers = stat?.activePeers ?: 0
                    val totalPeers = stat?.totalPeers ?: 0
                    val speedBytes = stat?.downloadSpeed ?: 0L
                    val speedText = when {
                        speedBytes >= 1024L * 1024L ->
                            String.format(Locale.US, "%.1f МБ/с", speedBytes / (1024f * 1024f))
                        speedBytes > 0L ->
                            String.format(Locale.US, "%.0f КБ/с", speedBytes / 1024f)
                        else -> ""
                    }
                    val stageText = when {
                        uiState.value.isBuffering && activePeers == 0 -> "Поиск пиров"
                        uiState.value.isBuffering -> "Буферизация"
                        else -> "Кэш"
                    }
                    uiState.update {
                        it.copy(
                            torrStageText = stageText,
                            torrBufferPercent = pct,
                            torrActivePeers = activePeers,
                            torrTotalPeers = totalPeers,
                            torrSpeedText = speedText,
                            torrBitrateText = formatBitrateText(),
                            torrBufferText = String.format(
                                Locale.US,
                                "Буфер: %d%% · %.1f / %.0f МБ · Пиры: %d/%d",
                                pct,
                                filledMb,
                                limitMb,
                                activePeers,
                                totalPeers
                            )
                        )
                    }
                }
                delay(1500L)
            }
        }
    }

    private fun formatBitrateText(): String {
        val totalBps = currentVideoBitrateBps.toLong() + currentAudioBitrateBps.toLong()
        if (totalBps > 0L) {
            val mbps = totalBps / 1_000_000f
            return if (mbps >= 1f) {
                String.format(Locale.US, "%.1f Мбит/с", mbps)
            } else {
                String.format(Locale.US, "%d Кбит/с", totalBps / 1000L)
            }
        }
        val durMs = durationMsState.longValue
        if (currentFileSizeBytes > 0L && durMs > 10_000L) {
            val avgMbps = (currentFileSizeBytes * 8f) / (durMs / 1000f) / 1_000_000f
            return String.format(Locale.US, "%.1f Мбит/с", avgMbps)
        }
        return ""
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
        val pos = player.currentPosition.coerceAtLeast(0L)
        clearSubtitleViewCues()
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setPreferredVideoMimeType(MimeTypes.VIDEO_H265)
            .build()
        uiState.update { it.copy(dvFallbackActive = true, errorMessage = null) }
        player.prepare()
        if (pos > 0L) player.seekTo(pos)
        player.playWhenReady = true
    }

    private fun attachAudioEffects(sessionId: Int) {
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        val normEnabled = uiState.value.volumeNormalizationEnabled
        val boost = uiState.value.volumeBoostPercent
        runCatching {
            loudnessEnhancer?.release()
            loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                val baseNormMb = if (normEnabled && boost == 100) 250 else 0
                val gainMb = ((boost - 100).coerceIn(0, 100)) * 15 + baseNormMb
                setTargetGain(gainMb)
                enabled = gainMb > 0
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                (dynamicsProcessing as? DynamicsProcessing)?.release()
                if (normEnabled) {
                    val cfg = DynamicsProcessing.Config.Builder(
                        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                        2,
                        false,
                        0,
                        false,
                        0,
                        false,
                        0,
                        true
                    ).setLimiterAllChannelsTo(
                        DynamicsProcessing.Limiter(
                            true,
                            true,
                            0,
                            2f,
                            80f,
                            8f,
                            -3f,
                            3f
                        )
                    ).build()
                    dynamicsProcessing = DynamicsProcessing(0, sessionId, cfg).apply {
                        enabled = true
                    }
                } else {
                    dynamicsProcessing = null
                }
            }
        }
    }

    private fun releaseAudioEffects() {
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { (dynamicsProcessing as? DynamicsProcessing)?.release() }
            dynamicsProcessing = null
        }
    }

    private fun applyVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(100, 200)
        uiState.update { it.copy(volumeBoostPercent = clamped) }
        runCatching {
            val normBonus = if (uiState.value.volumeNormalizationEnabled && clamped == 100) 250 else 0
            val gainMb = (clamped - 100) * 15 + normBonus
            loudnessEnhancer?.apply {
                setTargetGain(gainMb)
                enabled = gainMb > 0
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

    private fun applySubtitleStyle(scalePercent: Int, colorLabel: String, bgMode: String) {
        val sv = playerViewRef?.subtitleView ?: return
        val scaleFactor = scalePercent.coerceIn(75, 200) / 100f
        val textSizeFraction = (SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * scaleFactor)
            .coerceIn(0.03f, 0.14f)
        val textColor = when (colorLabel) {
            "Жёлтый" -> Color.rgb(255, 224, 102)
            "Голубой" -> Color.rgb(92, 225, 230)
            else -> Color.WHITE
        }
        val bgColor = when (bgMode) {
            "Без фона" -> Color.TRANSPARENT
            "Чёрный" -> Color.BLACK
            else -> Color.argb(136, 0, 0, 0)
        }
        sv.setApplyEmbeddedStyles(false)
        sv.setApplyEmbeddedFontSizes(false)
        sv.setFractionalTextSize(textSizeFraction)
        sv.setStyle(
            CaptionStyleCompat(
                textColor,
                bgColor,
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                Typeface.DEFAULT_BOLD
            )
        )
    }

    private fun resolveResizeMode(label: String): Int = when (label) {
        "Обрезать" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        "Растянуть" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    private fun applyResizeModeAndZoom(resizeModeLabel: String, scale: Float) {
        val pv = playerViewRef ?: return
        pv.resizeMode = resolveResizeMode(resizeModeLabel)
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
        val isTorrent = launchRequest.sourceType == DownloadSourceType.TORRENT.name
        val tHash = currentTorrentHash.orEmpty().lowercase(Locale.ROOT)
        val tFileId = ep?.torrentFileIndex ?: currentTorrentFileId

        lifecycleScope.launch {
            val dao = appContainer.libraryDao
            dao.upsertHistory(
                WatchHistoryEntity(
                    movieId = launchRequest.movieId,
                    mediaType = launchRequest.mediaType,
                    title = launchRequest.title,
                    posterUrl = launchRequest.posterUrl,
                    year = launchRequest.year,
                    watchedAt = System.currentTimeMillis()
                )
            )
            val progressId = if (isTorrent && tHash.isNotBlank() && tFileId > 0) {
                WatchProgressEntity.buildTorrentId(tHash, tFileId)
            } else {
                WatchProgressEntity.buildId(
                    launchRequest.movieId,
                    launchRequest.sourceType,
                    season,
                    episode
                )
            }
            dao.upsertProgress(
                WatchProgressEntity(
                    id = progressId,
                    movieId = launchRequest.movieId,
                    mediaType = launchRequest.mediaType,
                    sourceType = launchRequest.sourceType,
                    season = season,
                    episode = episode,
                    positionMs = pos,
                    durationMs = dur,
                    updatedAt = System.currentTimeMillis(),
                    infoHash = if (isTorrent) tHash else "",
                    fileId = if (isTorrent) tFileId else 0
                )
            )
            val nearEnd = dur > 0L && pos >= (dur * 0.90)
            if (markWatchedIfNearEnd && nearEnd) {
                if (isTorrent && tHash.isNotBlank() && tFileId > 0) {
                    dao.upsertEpisodeWatch(
                        EpisodeWatchEntity(
                            id = EpisodeWatchEntity.buildTorrentId(tHash, tFileId),
                            movieId = launchRequest.movieId,
                            season = season,
                            episode = episode,
                            infoHash = tHash,
                            fileId = tFileId
                        )
                    )
                } else if (season > 0 && episode > 0) {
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
        if (!hashToClean.isNullOrBlank() && !isChangingConfigurations) {
            val client = appContainer.torrServeClient
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                client.cleanupPlaybackSession(hashToClean)
            }
        }
        releaseAudioEffects()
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

    private fun detectContainerFormat(url: String, videoFormat: Format?): String {
        val containerMime = videoFormat?.containerMimeType.orEmpty().lowercase(Locale.ROOT)
        if (containerMime.contains("matroska")) return "MKV"
        if (containerMime.contains("mp4")) return "MP4"
        if (containerMime.contains("webm")) return "WEBM"
        if (containerMime.contains("avi") || containerMime.contains("msvideo")) return "AVI"
        if (containerMime.contains("quicktime")) return "MOV"
        if (containerMime.contains("mp2t")) return "TS"
        if (containerMime.contains("mpegurl")) return "HLS"
        if (containerMime.contains("dash")) return "DASH"

        val cleanUrl = url.substringBefore('?').lowercase(Locale.ROOT)
        TorrServeClient.containerFormatFromFileName(cleanUrl)?.let { return it }
        return when {
            cleanUrl.endsWith(".m3u8") -> "HLS"
            cleanUrl.endsWith(".mpd") -> "DASH"
            else -> when (runCatching { Util.inferContentType(Uri.parse(url)) }.getOrNull()) {
                C.CONTENT_TYPE_DASH -> "DASH"
                C.CONTENT_TYPE_HLS -> "HLS"
                else -> ""
            }
        }
    }

    private fun detectDynamicRange(videoFormat: Format?): String {
        if (videoFormat == null) return ""
        val mime = videoFormat.sampleMimeType.orEmpty().lowercase(Locale.ROOT)
        val codecs = videoFormat.codecs.orEmpty().lowercase(Locale.ROOT)
        if (mime == MimeTypes.VIDEO_DOLBY_VISION ||
            codecs.startsWith("dvhe") ||
            codecs.startsWith("dvav") ||
            codecs.startsWith("dvh1") ||
            codecs.startsWith("dva1")
        ) {
            return "Dolby Vision"
        }
        return when (videoFormat.colorInfo?.colorTransfer) {
            C.COLOR_TRANSFER_ST2084 -> "HDR10"
            C.COLOR_TRANSFER_HLG -> "HLG"
            else -> "SDR"
        }
    }

    private fun formatVideoCodecLabel(videoFormat: Format?): String {
        if (videoFormat == null) return ""
        val mime = videoFormat.sampleMimeType.orEmpty().lowercase(Locale.ROOT)
        return when (mime) {
            MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
            MimeTypes.VIDEO_H265 -> "HEVC (H.265)"
            MimeTypes.VIDEO_H264 -> "AVC (H.264)"
            MimeTypes.VIDEO_AV1 -> "AV1"
            MimeTypes.VIDEO_VP9 -> "VP9"
            else -> videoFormat.codecs?.takeIf { it.isNotBlank() } ?: mime.substringAfter('/').uppercase()
        }
    }

    private fun formatAudioCodecLabel(audioFormat: Format?): String {
        if (audioFormat == null) return ""
        val mime = audioFormat.sampleMimeType.orEmpty().lowercase(Locale.ROOT)
        return when (mime) {
            MimeTypes.AUDIO_E_AC3_JOC -> "E-AC3 JOC (Atmos)"
            MimeTypes.AUDIO_E_AC3 -> "E-AC3 (Dolby Digital+)"
            MimeTypes.AUDIO_AC3 -> "AC3 (Dolby Digital)"
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_OPUS -> "Opus"
            MimeTypes.AUDIO_FLAC -> "FLAC"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            else -> audioFormat.codecs?.takeIf { it.isNotBlank() } ?: mime.substringAfter('/').uppercase()
        }
    }

    private fun formatLanguageName(code: String): String = when (code.trim().lowercase()) {
        "ru", "rus" -> "Русский"
        "en", "eng" -> "Английский"
        "uk", "ukr" -> "Украинский"
        "ja", "jpn" -> "Японский"
        "de", "deu", "ger" -> "Немецкий"
        "fr", "fra", "fre" -> "Французский"
        "es", "spa" -> "Испанский"
        "it", "ita" -> "Итальянский"
        "ko", "kor" -> "Корейский"
        "zh", "zho", "chi" -> "Китайский"
        else -> code.uppercase()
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
