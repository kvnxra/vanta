package org.openstream.player.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class PlayerTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean,
    val language: String = "",
    val channelCount: Int = 0,
    val codecs: String = ""
)

@Immutable
data class PlayerQualityOption(
    val id: String,
    val label: String,
    val height: Int,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val directUrl: String? = null,
    val isSelected: Boolean = false
)

object PlayerTrackDeduplicator {
    fun normalizeKey(displayLabel: String, language: String): Pair<String, String> =
        displayLabel.trim().lowercase(Locale.ROOT) to language.trim().lowercase(Locale.ROOT)

    fun deduplicateAudioTracks(tracks: List<PlayerTrackOption>): List<PlayerTrackOption> {
        val deduplicated = mutableListOf<PlayerTrackOption>()
        val indexByKey = HashMap<Pair<String, String>, Int>()
        for (rawTrack in tracks) {
            val track = rawTrack.copy(
                label = rawTrack.label.trim(),
                language = rawTrack.language.trim()
            )
            val key = normalizeKey(track.label, track.language)
            val existingIdx = indexByKey[key]
            if (existingIdx == null) {
                indexByKey[key] = deduplicated.size
                deduplicated.add(track)
            } else if (track.isSelected && !deduplicated[existingIdx].isSelected) {
                deduplicated[existingIdx] = track
            }
        }
        return deduplicated
    }
}

@Immutable
data class PlayerUiState(
    val title: String = "",
    val year: Int? = null,
    val subtitleLine: String = "",
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = true,
    val isBuffering: Boolean = true,
    val isHudVisible: Boolean = true,
    val isLocked: Boolean = false,
    val isInPip: Boolean = false,
    val isLandscape: Boolean = true,
    val isTorrent: Boolean = false,
    val currentFileName: String = "",
    val voiceLabel: String = "",
    val playbackSpeed: Float = 1.0f,
    val zoomScale: Float = 1.0f,
    val resizeModeLabel: String = "По умолчанию",
    val decoderLabel: String = "Аппаратный",
    val dolbyDecoderLabel: String = "FFmpeg",
    val volumeNormalizationEnabled: Boolean = false,
    val gesturesEnabled: Boolean = true,
    val autoHideSeconds: Int = 5,
    val alwaysShowClock: Boolean = false,
    val volumePercent: Int = 60,
    val volumeBoostPercent: Int = 100,
    val brightnessPercent: Int = 50,
    val subtitleFontSizeSp: Float = 18f,
    val subtitleBgAlpha: Float = 0.45f,
    val subtitleScalePercent: Int = 100,
    val subtitleColor: String = "Белый",
    val subtitleBgMode: String = "Полупрозрачный",
    val subtitleDelayMs: Long = 0L,
    val qualities: List<PlayerQualityOption> = emptyList(),
    val audioTracks: List<PlayerTrackOption> = emptyList(),
    val subtitleTracks: List<PlayerTrackOption> = emptyList(),
    val episodes: List<PlayerEpisodeEntry> = emptyList(),
    val currentEpisodeIndex: Int = 0,
    val codecBadge: String = "",
    val dvFallbackActive: Boolean = false,
    val torrBufferText: String? = null,
    val torrStageText: String = "",
    val torrBufferPercent: Int = 0,
    val torrActivePeers: Int = 0,
    val torrTotalPeers: Int = 0,
    val torrSpeedText: String = "",
    val torrBitrateText: String = "",
    val adSkipNotice: String? = null,
    val errorMessage: String? = null,
    val streamContainerFormat: String = "",
    val videoCodec: String = "",
    val videoResolution: String = "",
    val videoDynamicRange: String = "",
    val videoDecoderName: String = "Аппаратный",
    val audioChannelsLabel: String = "",
    val audioCodec: String = "",
    val activeAudioLabel: String = ""
)

private enum class GestureMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK
}

private enum class PlayerSidePage {
    NONE,
    SETTINGS_ROOT,
    SPEED,
    SCALE,
    QUALITY,
    VOLUME_BOOST,
    DECODER,
    SUBTITLE_APPEARANCE,
    AUTO_HIDE,
    GESTURES_AND_NORM,
    STREAM_INFO,
    AUDIO,
    SUBTITLES,
    EPISODES
}

private val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
private val RESIZE_MODES = listOf("По умолчанию", "Обрезать", "Растянуть")
private val SUBTITLE_SCALES = listOf(75, 100, 125, 150, 175, 200)
private val SUBTITLE_COLORS = listOf("Белый", "Жёлтый", "Голубой")
private val SUBTITLE_BG_MODES = listOf("Без фона", "Полупрозрачный", "Чёрный")
private val AUTO_HIDE_OPTIONS = listOf(3, 5, 10)

@Composable
fun PlayerHudOverlay(
    state: PlayerUiState,
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    onUserInteraction: () -> Unit,
    onToggleHud: () -> Unit,
    onToggleLock: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSelectQuality: (PlayerQualityOption) -> Unit,
    onSelectAudio: (PlayerTrackOption) -> Unit,
    onSelectSubtitle: (PlayerTrackOption?) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onResizeModeChange: (String) -> Unit,
    onZoomChange: (Float) -> Unit,
    onDecoderPreferenceChange: (String) -> Unit,
    onDolbyDecoderChange: (String) -> Unit,
    onVolumeNormalizationChange: (Boolean) -> Unit,
    onGesturesEnabledChange: (Boolean) -> Unit,
    onHudAutoHideSecondsChange: (Int) -> Unit,
    onAlwaysShowClockChange: (Boolean) -> Unit,
    onSubtitleAppearanceChange: (Int, String, String) -> Unit,
    onSubtitleDelayChange: (Long) -> Unit,
    onVolumeAdjustDelta: (Float) -> Unit,
    onBoostChange: (Int) -> Unit,
    onBrightnessAdjustDelta: (Float) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onEnterPip: () -> Unit,
    onOpenExternal: () -> Unit,
    onBack: () -> Unit,
    onModalVisibilityChange: (Boolean) -> Unit
) {
    if (state.isInPip) return

    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val reducedMotion = LocalReducedMotion.current

    var activeSidePage by remember { mutableStateOf(PlayerSidePage.NONE) }
    var submenuOpenedFromRoot by remember { mutableStateOf(false) }
    var containerSize by remember { mutableStateOf(IntSize(1920, 1080)) }
    var gestureMode by remember { mutableStateOf(GestureMode.NONE) }
    var gestureSeekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekDragAccumPx by remember { mutableFloatStateOf(0f) }

    var seekFeedbackDeltaSec by remember { mutableIntStateOf(0) }
    var seekFeedbackToken by remember { mutableIntStateOf(0) }

    val latestPositionProvider by rememberUpdatedState(positionMsProvider)
    val latestDurationProvider by rememberUpdatedState(durationMsProvider)

    val isLivePreviewSubmenu = activeSidePage == PlayerSidePage.SCALE ||
        activeSidePage == PlayerSidePage.SUBTITLE_APPEARANCE ||
        activeSidePage == PlayerSidePage.SUBTITLES

    val showPauseDim = !state.playWhenReady &&
        !state.isBuffering &&
        state.errorMessage == null &&
        !isLivePreviewSubmenu

    val pauseDimAlpha by animateFloatAsState(
        targetValue = if (showPauseDim) 0.45f else 0f,
        animationSpec = CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion),
        label = "pause_dim"
    )

    val sideSheetScrimAlpha by animateFloatAsState(
        targetValue = if (activeSidePage != PlayerSidePage.NONE && !isLivePreviewSubmenu) 0.35f else 0f,
        animationSpec = CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion),
        label = "side_sheet_scrim"
    )

    LaunchedEffect(activeSidePage) {
        onModalVisibilityChange(activeSidePage != PlayerSidePage.NONE)
    }

    LaunchedEffect(seekFeedbackToken) {
        if (seekFeedbackToken > 0) {
            delay(700L)
            seekFeedbackDeltaSec = 0
        }
    }

    fun openSidePage(page: PlayerSidePage, fromRoot: Boolean) {
        onUserInteraction()
        submenuOpenedFromRoot = fromRoot
        activeSidePage = page
    }

    fun closeSideSheet() {
        onUserInteraction()
        submenuOpenedFromRoot = false
        activeSidePage = PlayerSidePage.NONE
    }

    fun navigateSideBack() {
        onUserInteraction()
        if (submenuOpenedFromRoot && activeSidePage != PlayerSidePage.SETTINGS_ROOT) {
            submenuOpenedFromRoot = false
            activeSidePage = PlayerSidePage.SETTINGS_ROOT
        } else {
            closeSideSheet()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(state.isLocked, state.gesturesEnabled, activeSidePage) {
                detectTapGestures(
                    onTap = {
                        if (activeSidePage != PlayerSidePage.NONE) {
                            closeSideSheet()
                        } else {
                            onToggleHud()
                        }
                    },
                    onDoubleTap = { offset ->
                        if (state.isLocked || !state.gesturesEnabled) return@detectTapGestures
                        if (activeSidePage != PlayerSidePage.NONE) return@detectTapGestures
                        val width = containerSize.width.coerceAtLeast(1).toFloat()
                        val ratio = offset.x / width
                        onUserInteraction()
                        when {
                            ratio < 0.30f -> {
                                onSeekBy(-10_000L)
                                seekFeedbackDeltaSec = if (seekFeedbackDeltaSec < 0) seekFeedbackDeltaSec - 10 else -10
                                seekFeedbackToken++
                            }
                            ratio > 0.70f -> {
                                onSeekBy(10_000L)
                                seekFeedbackDeltaSec = if (seekFeedbackDeltaSec > 0) seekFeedbackDeltaSec + 10 else 10
                                seekFeedbackToken++
                            }
                            else -> {
                                onPlayPause()
                            }
                        }
                    }
                )
            }
            .pointerInput(state.isLocked, state.gesturesEnabled, activeSidePage) {
                if (state.isLocked || !state.gesturesEnabled || activeSidePage != PlayerSidePage.NONE) return@pointerInput
                detectDragGestures(
                    onDragStart = {
                        gestureMode = GestureMode.NONE
                        seekDragAccumPx = 0f
                        gestureSeekPreviewMs = null
                    },
                    onDragEnd = {
                        if (gestureMode == GestureMode.SEEK) {
                            gestureSeekPreviewMs?.let(onSeekTo)
                        }
                        onUserInteraction()
                        gestureMode = GestureMode.NONE
                        gestureSeekPreviewMs = null
                    },
                    onDragCancel = {
                        gestureMode = GestureMode.NONE
                        gestureSeekPreviewMs = null
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        if (gestureMode == GestureMode.NONE) {
                            gestureMode = when {
                                abs(dragAmount.x) > abs(dragAmount.y) * 1.2f -> GestureMode.SEEK
                                change.position.x < containerSize.width * 0.48f -> GestureMode.BRIGHTNESS
                                else -> GestureMode.VOLUME
                            }
                        }
                        when (gestureMode) {
                            GestureMode.SEEK -> {
                                seekDragAccumPx += dragAmount.x
                                val deltaMs = ((seekDragAccumPx / containerSize.width.coerceAtLeast(1)) * 120_000f).toLong()
                                val target = (latestPositionProvider() + deltaMs)
                                    .coerceIn(0L, latestDurationProvider().coerceAtLeast(0L))
                                gestureSeekPreviewMs = target
                            }
                            GestureMode.BRIGHTNESS -> {
                                val delta = -dragAmount.y / containerSize.height.coerceAtLeast(1).toFloat()
                                onBrightnessAdjustDelta(delta)
                            }
                            GestureMode.VOLUME -> {
                                val delta = -dragAmount.y / containerSize.height.coerceAtLeast(1).toFloat()
                                onVolumeAdjustDelta(delta)
                            }
                            GestureMode.NONE -> Unit
                        }
                    }
                )
            }
    ) {
        // Pause dim overlay (disabled during Scale / Subtitle Appearance live preview)
        if (pauseDimAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = pauseDimAlpha))
            )
        }

        // Double-tap seek indicator (separate from HUD visibility)
        AnimatedVisibility(
            visible = seekFeedbackDeltaSec < 0,
            enter = fadeIn(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            exit = fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 48.dp)
        ) {
            SeekFeedbackPill(
                icon = Icons.Outlined.FastRewind,
                label = "${seekFeedbackDeltaSec} сек"
            )
        }

        AnimatedVisibility(
            visible = seekFeedbackDeltaSec > 0,
            enter = fadeIn(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            exit = fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 48.dp)
        ) {
            SeekFeedbackPill(
                icon = Icons.Outlined.FastForward,
                label = "+${seekFeedbackDeltaSec} сек"
            )
        }

        // Buffering overlay when HUD is hidden or locked (when HUD is visible & unlocked it lives inside the HUD Column flow)
        if (state.isBuffering && state.errorMessage == null && activeSidePage == PlayerSidePage.NONE &&
            (!state.isHudVisible || state.isLocked)
        ) {
            if (state.isTorrent) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 16.dp, start = 76.dp, end = 92.dp)
                ) {
                    TorrentStatusCompactRow(state = state)
                }
            }
            BufferingPlayPauseControl(
                state = state,
                onUserInteraction = onUserInteraction,
                onPlayPause = onPlayPause,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Persistent clock when alwaysShowClock == true and HUD hidden/locked
        if (state.alwaysShowClock && (!state.isHudVisible || state.isLocked) && activeSidePage == PlayerSidePage.NONE) {
            PlayerClockBadge(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 16.dp),
                verticalPadding = 5.dp
            )
        }

        // Gesture feedback pill
        val gesturePillText = when (gestureMode) {
            GestureMode.BRIGHTNESS -> "Яркость: ${state.brightnessPercent}%"
            GestureMode.VOLUME -> if (state.volumeBoostPercent > 100) {
                "Усиление: ${state.volumeBoostPercent}%"
            } else {
                "Громкость: ${state.volumePercent}%"
            }
            GestureMode.SEEK -> gestureSeekPreviewMs?.let {
                "Перемотка: ${formatDuration(it)}"
            }
            GestureMode.NONE -> null
        }

        if (gesturePillText != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp),
                shape = shapeTokens.chip,
                color = semanticColors.playerOverlaySurface
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when (gestureMode) {
                            GestureMode.BRIGHTNESS -> Icons.Outlined.BrightnessMedium
                            GestureMode.VOLUME -> Icons.AutoMirrored.Outlined.VolumeUp
                            else -> Icons.Outlined.PlayArrow
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = gesturePillText,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Ad skip notification pill
        state.adSkipNotice?.let { notice ->
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 64.dp, end = 16.dp),
                shape = shapeTokens.chip,
                color = semanticColors.playerOverlaySurface
            ) {
                Text(
                    text = notice,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Error overlay
        state.errorMessage?.let { err ->
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 420.dp)
                    .padding(24.dp),
                shape = shapeTokens.card,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Ошибка воспроизведения",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = onOpenExternal,
                            shape = shapeTokens.control,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text("Внешний плеер")
                        }
                        Button(
                            onClick = onBack,
                            shape = shapeTokens.control,
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Text("Закрыть")
                        }
                    }
                }
            }
        }

        // Clean Main HUD
        AnimatedVisibility(
            visible = state.isHudVisible && activeSidePage == PlayerSidePage.NONE,
            enter = fadeIn(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            exit = fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion))
        ) {
            if (state.isLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(16.dp)
                ) {
                    PlayerHudIconButton(
                        icon = Icons.Outlined.Lock,
                        contentDescription = "Разблокировать",
                        onClick = {
                            onUserInteraction()
                            onToggleLock()
                        },
                        modifier = Modifier.align(Alignment.TopStart)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0xBD111219),
                                0.25f to Color.Transparent,
                                0.65f to Color.Transparent,
                                1f to Color(0xD6111219)
                            )
                        )
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Bar: Back, Lock, Clock
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PlayerHudIconButton(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Назад",
                            onClick = onBack
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        PlayerHudIconButton(
                            icon = Icons.Outlined.LockOpen,
                            contentDescription = "Блокировать касания",
                            onClick = {
                                onUserInteraction()
                                onToggleLock()
                            }
                        )
                        PlayerClockBadge(verticalPadding = 6.dp)
                    }

                    // Torrent status pill in explicit vertical flow beneath the top bar
                    if (state.isTorrent && state.isBuffering && state.errorMessage == null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            TorrentStatusCompactRow(state = state)
                        }
                    }

                    // Center controls (buffering spinner or playback controls in dedicated free slot)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.isBuffering && state.errorMessage == null) {
                            BufferingPlayPauseControl(
                                state = state,
                                onUserInteraction = onUserInteraction,
                                onPlayPause = onPlayPause
                            )
                        } else if (state.errorMessage == null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                if (state.episodes.size > 1) {
                                    PlayerHudIconButton(
                                        icon = Icons.Outlined.SkipPrevious,
                                        contentDescription = "Предыдущая серия",
                                        enabled = state.currentEpisodeIndex > 0,
                                        buttonSize = 44.dp,
                                        iconSize = 24.dp,
                                        onClick = {
                                            onUserInteraction()
                                            if (state.currentEpisodeIndex > 0) {
                                                onSelectEpisode(state.currentEpisodeIndex - 1)
                                            }
                                        }
                                    )
                                }

                                PlayerHudIconButton(
                                    icon = Icons.Outlined.Replay10,
                                    contentDescription = "Назад на 10 секунд",
                                    buttonSize = 48.dp,
                                    iconSize = 26.dp,
                                    onClick = {
                                        onUserInteraction()
                                        onSeekBy(-10_000L)
                                    }
                                )

                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = ripple(),
                                            role = Role.Button,
                                            onClick = {
                                                onUserInteraction()
                                                onPlayPause()
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (state.playWhenReady && state.isPlaying) {
                                            Icons.Outlined.Pause
                                        } else {
                                            Icons.Outlined.PlayArrow
                                        },
                                        contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                PlayerHudIconButton(
                                    icon = Icons.Outlined.Forward10,
                                    contentDescription = "Вперёд на 10 секунд",
                                    buttonSize = 48.dp,
                                    iconSize = 26.dp,
                                    onClick = {
                                        onUserInteraction()
                                        onSeekBy(10_000L)
                                    }
                                )

                                if (state.episodes.size > 1) {
                                    PlayerHudIconButton(
                                        icon = Icons.Outlined.SkipNext,
                                        contentDescription = "Следующая серия",
                                        enabled = state.currentEpisodeIndex < state.episodes.lastIndex,
                                        buttonSize = 44.dp,
                                        iconSize = 24.dp,
                                        onClick = {
                                            onUserInteraction()
                                            if (state.currentEpisodeIndex < state.episodes.lastIndex) {
                                                onSelectEpisode(state.currentEpisodeIndex + 1)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Bottom section: 2 clean title/meta lines + timeline + 4 buttons
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            val titleLine = buildTitleLine(state)
                            Text(
                                text = titleLine,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            val metaSummary = buildStreamMetadataLine(state)
                            if (metaSummary.isNotBlank()) {
                                Text(
                                    text = metaSummary,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        PlayerTimelineBar(
                            positionMsProvider = positionMsProvider,
                            durationMsProvider = durationMsProvider,
                            onUserInteraction = onUserInteraction,
                            onSeekTo = onSeekTo
                        )

                        // Bottom bar: exactly 4 buttons — Audio, Subtitles, Scale, Settings
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            BottomHudActionButton(
                                icon = Icons.Outlined.Audiotrack,
                                label = "Аудио",
                                onClick = { openSidePage(PlayerSidePage.AUDIO, fromRoot = false) }
                            )
                            BottomHudActionButton(
                                icon = Icons.Outlined.Subtitles,
                                label = "Субтитры",
                                onClick = { openSidePage(PlayerSidePage.SUBTITLES, fromRoot = false) }
                            )
                            BottomHudActionButton(
                                icon = Icons.Outlined.AspectRatio,
                                label = "Масштаб",
                                onClick = { openSidePage(PlayerSidePage.SCALE, fromRoot = false) }
                            )
                            BottomHudActionButton(
                                icon = Icons.Outlined.Settings,
                                label = "Настройки",
                                onClick = { openSidePage(PlayerSidePage.SETTINGS_ROOT, fromRoot = false) }
                            )
                        }
                    }
                }
            }
        }

        // Clickable scrim behind Side Sheet (transparent during Scale / Subtitle Appearance)
        if (activeSidePage != PlayerSidePage.NONE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = sideSheetScrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = ::closeSideSheet
                    )
            )
        }

        // Right-edge Side Sheet (320-360 dp, windowInsets-aware, static header, scrollable body)
        AnimatedVisibility(
            visible = activeSidePage != PlayerSidePage.NONE,
            enter = slideInHorizontally(
                animationSpec = CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion),
                initialOffsetX = { it }
            ) + fadeIn(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            exit = slideOutHorizontally(
                animationSpec = CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion),
                targetOffsetX = { it }
            ) + fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion)),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxHeight()) {
                val sheetWidth = (maxWidth - 24.dp).coerceIn(280.dp, 360.dp)
                val preferredWidth = if (maxWidth >= 384.dp) 340.dp else sheetWidth
                val showBackInHeader = submenuOpenedFromRoot && activeSidePage != PlayerSidePage.SETTINGS_ROOT

                Surface(
                    modifier = Modifier
                        .width(preferredWidth.coerceAtMost(sheetWidth))
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.systemBars))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        ),
                    color = MaterialTheme.colorScheme.surface.copy(
                        alpha = if (isLivePreviewSubmenu) 0.90f else 0.96f
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Static header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = ::navigateSideBack) {
                                Icon(
                                    imageVector = if (showBackInHeader) {
                                        Icons.AutoMirrored.Outlined.ArrowBack
                                    } else {
                                        Icons.Outlined.Close
                                    },
                                    contentDescription = if (showBackInHeader) "Назад" else "Закрыть",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = sidePageTitle(activeSidePage),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        // Scrollable content area only
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            when (activeSidePage) {
                                PlayerSidePage.SETTINGS_ROOT -> SettingsRootContent(
                                    state = state,
                                    onOpenPage = { page -> openSidePage(page, fromRoot = true) },
                                    onEnterPip = {
                                        closeSideSheet()
                                        onEnterPip()
                                    },
                                    onOpenExternal = {
                                        closeSideSheet()
                                        onOpenExternal()
                                    }
                                )

                                PlayerSidePage.SPEED -> SpeedSubmenuContent(
                                    currentSpeed = state.playbackSpeed,
                                    onSelect = { spd ->
                                        onSpeedChange(spd)
                                        navigateSideBack()
                                    }
                                )

                                PlayerSidePage.SCALE -> ScaleSubmenuContent(
                                    resizeModeLabel = state.resizeModeLabel,
                                    zoomScale = state.zoomScale,
                                    onResizeModeChange = onResizeModeChange,
                                    onZoomChange = onZoomChange
                                )

                                PlayerSidePage.QUALITY -> QualitySubmenuContent(
                                    qualities = state.qualities,
                                    onSelect = { q ->
                                        onSelectQuality(q)
                                        if (submenuOpenedFromRoot) navigateSideBack() else closeSideSheet()
                                    }
                                )

                                PlayerSidePage.VOLUME_BOOST -> VolumeBoostSubmenuContent(
                                    volumeBoostPercent = state.volumeBoostPercent,
                                    onBoostChange = onBoostChange
                                )

                                PlayerSidePage.DECODER -> DecoderSubmenuContent(
                                    decoderLabel = state.decoderLabel,
                                    dolbyDecoderLabel = state.dolbyDecoderLabel,
                                    onDecoderPreferenceChange = onDecoderPreferenceChange,
                                    onDolbyDecoderChange = onDolbyDecoderChange
                                )

                                PlayerSidePage.SUBTITLE_APPEARANCE -> SubtitleAppearanceSubmenuContent(
                                    scalePercent = state.subtitleScalePercent,
                                    colorLabel = state.subtitleColor,
                                    bgMode = state.subtitleBgMode,
                                    subtitleDelayMs = state.subtitleDelayMs,
                                    onChange = onSubtitleAppearanceChange,
                                    onDelayChange = { delayMs ->
                                        onUserInteraction()
                                        onSubtitleDelayChange(delayMs)
                                    }
                                )

                                PlayerSidePage.AUTO_HIDE -> AutoHideSubmenuContent(
                                    currentSeconds = state.autoHideSeconds,
                                    onSelect = { sec ->
                                        onHudAutoHideSecondsChange(sec)
                                        navigateSideBack()
                                    }
                                )

                                PlayerSidePage.GESTURES_AND_NORM -> GesturesAndNormSubmenuContent(
                                    gesturesEnabled = state.gesturesEnabled,
                                    volumeNormalizationEnabled = state.volumeNormalizationEnabled,
                                    alwaysShowClock = state.alwaysShowClock,
                                    onGesturesEnabledChange = onGesturesEnabledChange,
                                    onVolumeNormalizationChange = onVolumeNormalizationChange,
                                    onAlwaysShowClockChange = onAlwaysShowClockChange
                                )

                                PlayerSidePage.STREAM_INFO -> StreamInfoContent(state = state)

                                PlayerSidePage.AUDIO -> AudioSubmenuContent(
                                    audioTracks = state.audioTracks,
                                    onSelect = { track ->
                                        onSelectAudio(track)
                                        closeSideSheet()
                                    }
                                )

                                PlayerSidePage.SUBTITLES -> SubtitlesSubmenuContent(
                                    subtitleTracks = state.subtitleTracks,
                                    subtitleDelayMs = state.subtitleDelayMs,
                                    onSelect = { sub ->
                                        onSelectSubtitle(sub)
                                        closeSideSheet()
                                    },
                                    onDelayChange = { delayMs ->
                                        onUserInteraction()
                                        onSubtitleDelayChange(delayMs)
                                    }
                                )

                                PlayerSidePage.EPISODES -> EpisodesSubmenuContent(
                                    episodes = state.episodes,
                                    currentEpisodeIndex = state.currentEpisodeIndex,
                                    onSelect = { idx ->
                                        onSelectEpisode(idx)
                                        closeSideSheet()
                                    }
                                )

                                PlayerSidePage.NONE -> Unit
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekFeedbackPill(
    icon: ImageVector,
    label: String
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        shape = shapeTokens.card,
        color = semanticColors.playerOverlaySurface
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun BufferingPlayPauseControl(
    state: PlayerUiState,
    onUserInteraction: () -> Unit,
    onPlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semanticColors = LocalOpenStreamColors.current
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(72.dp),
            strokeWidth = 3.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Surface(
            shape = CircleShape,
            color = semanticColors.playerOverlaySurface,
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    role = Role.Button,
                    onClick = {
                        onUserInteraction()
                        onPlayPause()
                    }
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (state.playWhenReady) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = if (state.playWhenReady) "Пауза" else "Воспроизвести",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun TorrentStatusCompactRow(state: PlayerUiState) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val stage = state.torrStageText.ifBlank { "Буферизация" }
    val peersText = if (state.torrTotalPeers > 0 || state.torrActivePeers > 0) {
        "${state.torrActivePeers}/${state.torrTotalPeers}"
    } else ""

    Surface(
        shape = shapeTokens.chip,
        color = semanticColors.playerOverlaySurface
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TorrentMetricChip(icon = Icons.Outlined.Sync, text = stage)
            if (state.torrBufferPercent > 0) {
                TorrentMetricChip(icon = Icons.Outlined.DataUsage, text = "${state.torrBufferPercent}%")
            }
            if (peersText.isNotBlank()) {
                TorrentMetricChip(icon = Icons.Outlined.Group, text = peersText)
            }
            if (state.torrSpeedText.isNotBlank()) {
                TorrentMetricChip(icon = Icons.Outlined.Speed, text = state.torrSpeedText)
            }
            if (state.torrBitrateText.isNotBlank()) {
                TorrentMetricChip(icon = Icons.Outlined.GraphicEq, text = state.torrBitrateText)
            }
        }
    }
}

@Composable
private fun TorrentMetricChip(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BottomHudActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        onClick = onClick,
        shape = shapeTokens.chip,
        color = semanticColors.playerOverlaySurface
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 40.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SettingsRootContent(
    state: PlayerUiState,
    onOpenPage: (PlayerSidePage) -> Unit,
    onEnterPip: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val speedLabel = if (state.playbackSpeed == 1.0f || state.playbackSpeed == 2.0f) {
        "${state.playbackSpeed.toInt()}×"
    } else {
        "${state.playbackSpeed}×"
    }
    val scaleLabel = if (abs(state.zoomScale - 1.0f) > 0.02f) {
        "${state.resizeModeLabel} · ${(state.zoomScale * 100).roundToInt()}%"
    } else {
        state.resizeModeLabel
    }
    val selectedQualityLabel = state.qualities.firstOrNull { it.isSelected }?.label.orEmpty()
    val gesturesSummary = buildString {
        append(if (state.gesturesEnabled) "Вкл" else "Выкл")
        append(" · ")
        append(if (state.volumeNormalizationEnabled) "Норм." else "Без норм.")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp)
    ) {
        if (state.episodes.size > 1) {
            SettingsMenuRow(
                icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                title = "Серии",
                value = "${state.currentEpisodeIndex + 1}/${state.episodes.size}",
                onClick = { onOpenPage(PlayerSidePage.EPISODES) }
            )
        }
        SettingsMenuRow(
            icon = Icons.Outlined.Speed,
            title = "Скорость",
            value = speedLabel,
            onClick = { onOpenPage(PlayerSidePage.SPEED) }
        )
        SettingsMenuRow(
            icon = Icons.Outlined.AspectRatio,
            title = "Масштаб картинки",
            value = scaleLabel,
            onClick = { onOpenPage(PlayerSidePage.SCALE) }
        )
        if (state.qualities.size > 1) {
            SettingsMenuRow(
                icon = Icons.Outlined.HighQuality,
                title = "Качество",
                value = selectedQualityLabel.ifBlank { "Авто" },
                onClick = { onOpenPage(PlayerSidePage.QUALITY) }
            )
        }
        SettingsMenuRow(
            icon = Icons.AutoMirrored.Outlined.VolumeUp,
            title = "Усиление громкости",
            value = "${state.volumeBoostPercent}%",
            onClick = { onOpenPage(PlayerSidePage.VOLUME_BOOST) }
        )
        SettingsMenuRow(
            icon = Icons.Outlined.Memory,
            title = "Декодер видео и Dolby",
            value = "${state.decoderLabel} · ${state.dolbyDecoderLabel}",
            onClick = { onOpenPage(PlayerSidePage.DECODER) }
        )
        SettingsMenuRow(
            icon = Icons.Outlined.Subtitles,
            title = "Вид субтитров",
            value = "${state.subtitleScalePercent}% · ${state.subtitleColor}",
            onClick = { onOpenPage(PlayerSidePage.SUBTITLE_APPEARANCE) }
        )
        SettingsMenuRow(
            icon = Icons.Outlined.Timer,
            title = "Автоскрытие панели",
            value = "${state.autoHideSeconds} сек",
            onClick = { onOpenPage(PlayerSidePage.AUTO_HIDE) }
        )
        SettingsMenuRow(
            icon = Icons.Outlined.TouchApp,
            title = "Жесты и выравнивание громкости",
            value = gesturesSummary,
            onClick = { onOpenPage(PlayerSidePage.GESTURES_AND_NORM) }
        )
        SettingsMenuRow(
            icon = Icons.Outlined.Info,
            title = "Информация о потоке",
            value = state.streamContainerFormat,
            onClick = { onOpenPage(PlayerSidePage.STREAM_INFO) }
        )

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 6.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )

        SettingsMenuRow(
            icon = Icons.Outlined.PictureInPictureAlt,
            title = "PiP",
            value = "",
            showChevron = false,
            onClick = onEnterPip
        )
        SettingsMenuRow(
            icon = Icons.AutoMirrored.Outlined.OpenInNew,
            title = "Внешний плеер",
            value = "",
            showChevron = false,
            onClick = onOpenExternal
        )
    }
}

@Composable
private fun SettingsMenuRow(
    icon: ImageVector,
    title: String,
    value: String,
    showChevron: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            if (value.isNotBlank()) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(max = 136.dp)
                )
            }
            if (showChevron) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SpeedSubmenuContent(
    currentSpeed: Float,
    onSelect: (Float) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(
            items = SPEED_STEPS,
            key = { _, spd -> "spd_$spd" }
        ) { _, spd ->
            val label = if (spd == 1.0f || spd == 2.0f) "${spd.toInt()}×" else "${spd}×"
            SheetSelectRow(
                title = label,
                selected = abs(currentSpeed - spd) < 0.01f,
                onClick = { onSelect(spd) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScaleSubmenuContent(
    resizeModeLabel: String,
    zoomScale: Float,
    onResizeModeChange: (String) -> Unit,
    onZoomChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingSectionTitle("Режим кадра")
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RESIZE_MODES.forEach { mode ->
                ModalChoiceChip(
                    label = mode,
                    selected = resizeModeLabel == mode,
                    onClick = { onResizeModeChange(mode) }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SettingSectionTitle("Зум: ${(zoomScale * 100).roundToInt()}%")
            TextButton(onClick = { onZoomChange(1.0f) }) {
                Text("100%")
            }
        }
        Slider(
            value = zoomScale.coerceIn(1.0f, 1.8f),
            onValueChange = onZoomChange,
            valueRange = 1.0f..1.8f
        )
    }
}

@Composable
private fun QualitySubmenuContent(
    qualities: List<PlayerQualityOption>,
    onSelect: (PlayerQualityOption) -> Unit
) {
    if (qualities.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Text(
                text = "Доступно одно качество потока",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(
                items = qualities,
                key = { idx, q -> "${q.id}_$idx" },
                contentType = { _, _ -> "quality_row" }
            ) { _, q ->
                SheetSelectRow(
                    title = q.label,
                    selected = q.isSelected,
                    onClick = { onSelect(q) }
                )
            }
        }
    }
}

@Composable
private fun VolumeBoostSubmenuContent(
    volumeBoostPercent: Int,
    onBoostChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SettingSectionTitle("Усиление: $volumeBoostPercent%")
            TextButton(onClick = { onBoostChange(100) }) {
                Text("100%")
            }
        }
        Slider(
            value = volumeBoostPercent.toFloat().coerceIn(100f, 200f),
            onValueChange = { onBoostChange(it.roundToInt()) },
            valueRange = 100f..200f
        )
        Text(
            text = "Диапазон усиления громкости: 100%–200%.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DecoderSubmenuContent(
    decoderLabel: String,
    dolbyDecoderLabel: String,
    onDecoderPreferenceChange: (String) -> Unit,
    onDolbyDecoderChange: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingSectionTitle("Видеодекодер")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Аппаратный", "FFmpeg").forEach { dec ->
                ModalChoiceChip(
                    label = dec,
                    selected = decoderLabel == dec,
                    onClick = { onDecoderPreferenceChange(dec) }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        SettingSectionTitle("Декодер Dolby-звука")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("FFmpeg", "Системный").forEach { mode ->
                ModalChoiceChip(
                    label = mode,
                    selected = dolbyDecoderLabel == mode,
                    onClick = { onDolbyDecoderChange(mode) }
                )
            }
        }
    }
}

@Composable
private fun SubtitleAppearanceSubmenuContent(
    scalePercent: Int,
    colorLabel: String,
    bgMode: String,
    subtitleDelayMs: Long,
    onChange: (Int, String, String) -> Unit,
    onDelayChange: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StepperSettingRow(
            label = "Размер",
            valueLabel = "$scalePercent%",
            onPrev = {
                val idx = SUBTITLE_SCALES.indexOf(scalePercent).takeIf { it >= 0 } ?: 1
                val nextIdx = (idx - 1 + SUBTITLE_SCALES.size) % SUBTITLE_SCALES.size
                onChange(SUBTITLE_SCALES[nextIdx], colorLabel, bgMode)
            },
            onNext = {
                val idx = SUBTITLE_SCALES.indexOf(scalePercent).takeIf { it >= 0 } ?: 1
                val nextIdx = (idx + 1) % SUBTITLE_SCALES.size
                onChange(SUBTITLE_SCALES[nextIdx], colorLabel, bgMode)
            }
        )

        StepperSettingRow(
            label = "Цвет",
            valueLabel = colorLabel,
            onPrev = {
                val idx = SUBTITLE_COLORS.indexOf(colorLabel).takeIf { it >= 0 } ?: 0
                val nextIdx = (idx - 1 + SUBTITLE_COLORS.size) % SUBTITLE_COLORS.size
                onChange(scalePercent, SUBTITLE_COLORS[nextIdx], bgMode)
            },
            onNext = {
                val idx = SUBTITLE_COLORS.indexOf(colorLabel).takeIf { it >= 0 } ?: 0
                val nextIdx = (idx + 1) % SUBTITLE_COLORS.size
                onChange(scalePercent, SUBTITLE_COLORS[nextIdx], bgMode)
            }
        )

        StepperSettingRow(
            label = "Фон",
            valueLabel = bgMode,
            onPrev = {
                val idx = SUBTITLE_BG_MODES.indexOf(bgMode).takeIf { it >= 0 } ?: 1
                val nextIdx = (idx - 1 + SUBTITLE_BG_MODES.size) % SUBTITLE_BG_MODES.size
                onChange(scalePercent, colorLabel, SUBTITLE_BG_MODES[nextIdx])
            },
            onNext = {
                val idx = SUBTITLE_BG_MODES.indexOf(bgMode).takeIf { it >= 0 } ?: 1
                val nextIdx = (idx + 1) % SUBTITLE_BG_MODES.size
                onChange(scalePercent, colorLabel, SUBTITLE_BG_MODES[nextIdx])
            }
        )

        val previewTextColor = when (colorLabel) {
            "Жёлтый" -> Color(0xFFFFE066)
            "Голубой" -> Color(0xFF5CE1E6)
            else -> Color.White
        }
        val previewBgColor = when (bgMode) {
            "Без фона" -> Color.Transparent
            "Чёрный" -> Color.Black
            else -> Color(0x88000000)
        }
        val previewFontSp = (18f * (scalePercent.coerceIn(75, 200) / 100f)).sp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = previewBgColor
            ) {
                Text(
                    text = "Пример субтитров",
                    fontSize = previewFontSp,
                    fontWeight = FontWeight.Bold,
                    color = previewTextColor,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(top = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )

        SubtitleSyncPanel(
            delayMs = subtitleDelayMs,
            onDelayChange = onDelayChange
        )
    }
}

@Composable
private fun AutoHideSubmenuContent(
    currentSeconds: Int,
    onSelect: (Int) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(
            items = AUTO_HIDE_OPTIONS,
            key = { _, sec -> "ah_$sec" }
        ) { _, sec ->
            SheetSelectRow(
                title = "$sec сек",
                selected = currentSeconds == sec,
                onClick = { onSelect(sec) }
            )
        }
    }
}

@Composable
private fun GesturesAndNormSubmenuContent(
    gesturesEnabled: Boolean,
    volumeNormalizationEnabled: Boolean,
    alwaysShowClock: Boolean,
    onGesturesEnabledChange: (Boolean) -> Unit,
    onVolumeNormalizationChange: (Boolean) -> Unit,
    onAlwaysShowClockChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ToggleSettingRow(
            title = "Жесты",
            subtitle = if (gesturesEnabled) "Включены" else "Выключены",
            checked = gesturesEnabled,
            onCheckedChange = onGesturesEnabledChange
        )
        ToggleSettingRow(
            title = "Выравнивание громкости",
            subtitle = if (volumeNormalizationEnabled) "Включено" else "Выключено",
            checked = volumeNormalizationEnabled,
            onCheckedChange = onVolumeNormalizationChange
        )
        ToggleSettingRow(
            title = "Всегда показывать часы",
            subtitle = if (alwaysShowClock) "Включено" else "Отключено",
            checked = alwaysShowClock,
            onCheckedChange = onAlwaysShowClockChange
        )
    }
}

@Composable
private fun StreamInfoContent(state: PlayerUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        InfoSectionHeader("Общие")
        InfoKeyValueRow("Плеер", "ExoPlayer")
        InfoKeyValueRow("Формат", state.streamContainerFormat.ifBlank { "—" })
        if (state.currentFileName.isNotBlank()) {
            InfoKeyValueRow("Файл", state.currentFileName)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        InfoSectionHeader("Видео")
        InfoKeyValueRow("Кодек", state.videoCodec.ifBlank { "—" })
        InfoKeyValueRow("Разрешение", state.videoResolution.ifBlank { "—" })
        InfoKeyValueRow("Диапазон", state.videoDynamicRange.ifBlank { "—" })
        InfoKeyValueRow("Декодер", state.videoDecoderName.ifBlank { state.decoderLabel })

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        InfoSectionHeader("Звук")
        InfoKeyValueRow("Дорожка", state.activeAudioLabel.ifBlank { "—" })
        InfoKeyValueRow("Каналы", state.audioChannelsLabel.ifBlank { "—" })
        InfoKeyValueRow("Кодек", state.audioCodec.ifBlank { "—" })
    }
}

@Composable
private fun AudioSubmenuContent(
    audioTracks: List<PlayerTrackOption>,
    onSelect: (PlayerTrackOption) -> Unit
) {
    if (audioTracks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Text(
                text = "Встроенная дорожка по умолчанию",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(
                items = audioTracks,
                key = { idx, t -> "${t.id}_$idx" },
                contentType = { _, _ -> "audio_row" }
            ) { _, track ->
                val sub = buildList {
                    if (track.language.isNotBlank()) add(track.language.uppercase())
                    val ch = formatChannelLayout(track.channelCount)
                    if (ch.isNotBlank()) add(ch)
                }.joinToString(" · ")
                SheetSelectRow(
                    title = if (sub.isNotBlank()) "${track.label} ($sub)" else track.label,
                    selected = track.isSelected,
                    onClick = { onSelect(track) }
                )
            }
        }
    }
}

@Composable
private fun SubtitlesSubmenuContent(
    subtitleTracks: List<PlayerTrackOption>,
    subtitleDelayMs: Long,
    onSelect: (PlayerTrackOption?) -> Unit,
    onDelayChange: (Long) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "subs_off", contentType = "subtitle_row") {
            SheetSelectRow(
                title = "Выключены",
                selected = subtitleTracks.none { it.isSelected },
                onClick = { onSelect(null) }
            )
        }
        itemsIndexed(
            items = subtitleTracks,
            key = { idx, sub -> "${sub.id}_$idx" },
            contentType = { _, _ -> "subtitle_row" }
        ) { _, sub ->
            SheetSelectRow(
                title = sub.label,
                selected = sub.isSelected,
                onClick = { onSelect(sub) }
            )
        }
        item(key = "subtitle_sync_panel", contentType = "subtitle_sync") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                SubtitleSyncPanel(
                    delayMs = subtitleDelayMs,
                    onDelayChange = onDelayChange
                )
            }
        }
    }
}

@Composable
private fun SubtitleSyncPanel(
    delayMs: Long,
    onDelayChange: (Long) -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SettingSectionTitle("Синхронизация субтитров")
            TextButton(
                onClick = { onDelayChange(0L) },
                enabled = delayMs != 0L,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("Сброс")
            }
        }

        Surface(
            shape = shapeTokens.control,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = formatSubtitleDelayLabel(delayMs),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (delayMs == 0L) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                -SubtitleDelayController.STEP_COARSE_MS to "-0.5 с",
                -SubtitleDelayController.STEP_FINE_MS to "-0.1 с",
                SubtitleDelayController.STEP_FINE_MS to "+0.1 с",
                SubtitleDelayController.STEP_COARSE_MS to "+0.5 с"
            ).forEach { (deltaMs, label) ->
                OutlinedButton(
                    onClick = {
                        onDelayChange(SubtitleDelayController.clampDelayMs(delayMs + deltaMs))
                    },
                    shape = shapeTokens.control,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

internal fun formatSubtitleDelayLabel(delayMs: Long): String {
    if (delayMs == 0L) return "0.0 с"
    val seconds = delayMs / 1000.0
    return String.format(Locale.US, "%+.1f с", seconds)
}

@Composable
private fun EpisodesSubmenuContent(
    episodes: List<PlayerEpisodeEntry>,
    currentEpisodeIndex: Int,
    onSelect: (Int) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(
            items = episodes,
            key = { idx, ep -> "pep_${ep.season}_${ep.episode}_${ep.torrentFileIndex ?: 0}_$idx" },
            contentType = { _, _ -> "episode_row" }
        ) { idx, ep ->
            val label = when {
                ep.season > 0 && ep.episode > 0 && ep.title.isNotBlank() ->
                    "Сезон ${ep.season}, Серия ${ep.episode} «${ep.title}»"
                ep.season > 0 && ep.episode > 0 ->
                    "Сезон ${ep.season}, Серия ${ep.episode}"
                ep.fileName.isNotBlank() -> ep.fileName
                else -> ep.title.ifBlank { "Серия ${idx + 1}" }
            }
            SheetSelectRow(
                title = label,
                selected = idx == currentEpisodeIndex,
                onClick = { onSelect(idx) }
            )
        }
    }
}

@Composable
private fun PlayerClockBadge(
    modifier: Modifier = Modifier,
    verticalPadding: Dp = 6.dp
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    var currentClock by remember { mutableStateOf(formatNowClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            currentClock = formatNowClock()
            delay(10_000L)
        }
    }

    Surface(
        modifier = modifier,
        shape = shapeTokens.badge,
        color = semanticColors.playerOverlaySurface
    ) {
        Text(
            text = currentClock,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = verticalPadding),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PlayerTimelineBar(
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    onUserInteraction: () -> Unit,
    onSeekTo: (Long) -> Unit
) {
    var scrubbingPosition by remember { mutableStateOf<Float?>(null) }
    val positionMs = positionMsProvider()
    val durationMs = durationMsProvider()
    val durationFloat = durationMs.coerceAtLeast(1L).toFloat()
    val displayPos = scrubbingPosition?.toLong() ?: positionMs

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = formatDuration(displayPos),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Slider(
            value = (scrubbingPosition ?: positionMs.toFloat()).coerceIn(0f, durationFloat),
            onValueChange = {
                onUserInteraction()
                scrubbingPosition = it
            },
            onValueChangeFinished = {
                onUserInteraction()
                scrubbingPosition?.let { onSeekTo(it.toLong()) }
                scrubbingPosition = null
            },
            valueRange = 0f..durationFloat,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
        )
        Text(
            text = formatDuration(durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PlayerHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    buttonSize: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    onClick: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = semanticColors.playerOverlaySurface
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(buttonSize)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun StepperSettingRow(
    label: String,
    valueLabel: String,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        shape = shapeTokens.control,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrev) {
                    Icon(
                        Icons.Outlined.ChevronLeft,
                        contentDescription = "Назад",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.widthIn(min = 80.dp),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onNext) {
                    Icon(
                        Icons.Outlined.ChevronRight,
                        contentDescription = "Вперёд",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun InfoKeyValueRow(key: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(max = 160.dp)
        )
    }
}

@Composable
private fun SettingSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun ModalChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        shape = shapeTokens.chip,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        onClick = { onCheckedChange(!checked) },
        shape = shapeTokens.control,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SheetSelectRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Активно",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun sidePageTitle(page: PlayerSidePage): String = when (page) {
    PlayerSidePage.SETTINGS_ROOT -> "Настройки плеера"
    PlayerSidePage.SPEED -> "Скорость"
    PlayerSidePage.SCALE -> "Масштаб картинки"
    PlayerSidePage.QUALITY -> "Качество"
    PlayerSidePage.VOLUME_BOOST -> "Усиление громкости"
    PlayerSidePage.DECODER -> "Декодер видео и Dolby"
    PlayerSidePage.SUBTITLE_APPEARANCE -> "Вид субтитров"
    PlayerSidePage.AUTO_HIDE -> "Автоскрытие панели"
    PlayerSidePage.GESTURES_AND_NORM -> "Жесты и выравнивание"
    PlayerSidePage.STREAM_INFO -> "Информация о потоке"
    PlayerSidePage.AUDIO -> "Аудиодорожки"
    PlayerSidePage.SUBTITLES -> "Субтитры"
    PlayerSidePage.EPISODES -> "Выбор серии"
    PlayerSidePage.NONE -> ""
}

private fun buildTitleLine(state: PlayerUiState): String = buildString {
    append(state.title)
    if (state.subtitleLine.isNotBlank()) {
        append(" · ")
        append(state.subtitleLine)
    } else {
        state.year?.takeIf { it > 0 }?.let { y ->
            if (!state.title.contains("($y)")) {
                append(" ($y)")
            }
        }
    }
}

private fun buildStreamMetadataLine(state: PlayerUiState): String {
    return buildList {
        if (state.codecBadge.isNotBlank()) add(state.codecBadge)
        if (state.streamContainerFormat.isNotBlank()) add(state.streamContainerFormat)
        val audioOrVoice = state.activeAudioLabel.ifBlank { state.voiceLabel }
        if (audioOrVoice.isNotBlank()) add(audioOrVoice)
        if (state.dvFallbackActive) add("DV→HEVC")
    }.joinToString(" · ")
}

internal fun formatChannelLayout(channelCount: Int): String = when (channelCount) {
    1 -> "1.0"
    2 -> "2.0"
    6 -> "5.1"
    8 -> "7.1"
    in 3..16 -> "${channelCount}.0"
    else -> ""
}

private fun formatNowClock(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}
