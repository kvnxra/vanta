package org.openstream.player.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    val isBuffering: Boolean = true,
    val isHudVisible: Boolean = true,
    val isLocked: Boolean = false,
    val isInPip: Boolean = false,
    val isLandscape: Boolean = true,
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
    val qualities: List<PlayerQualityOption> = emptyList(),
    val audioTracks: List<PlayerTrackOption> = emptyList(),
    val subtitleTracks: List<PlayerTrackOption> = emptyList(),
    val episodes: List<PlayerEpisodeEntry> = emptyList(),
    val currentEpisodeIndex: Int = 0,
    val codecBadge: String = "",
    val dvFallbackActive: Boolean = false,
    val torrBufferText: String? = null,
    val adSkipNotice: String? = null,
    val errorMessage: String? = null,
    val streamContainerFormat: String = "HLS",
    val videoCodec: String = "—",
    val videoResolution: String = "—",
    val videoDynamicRange: String = "SDR",
    val videoDecoderName: String = "Аппаратный",
    val audioChannelsLabel: String = "—",
    val audioCodec: String = "—",
    val activeAudioLabel: String = ""
)

private enum class GestureMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    SEEK
}

private enum class PlayerOverlayModal {
    NONE,
    SETTINGS,
    SUBTITLE_APPEARANCE,
    STREAM_INFO,
    EPISODES,
    QUALITY,
    AUDIO,
    SUBTITLES
}

private val SPEED_STEPS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
private val RESIZE_MODES = listOf("По умолчанию", "Обрезать", "Растянуть")
private val SUBTITLE_SCALES = listOf(75, 100, 125, 150, 175, 200)
private val SUBTITLE_COLORS = listOf("Белый", "Жёлтый", "Голубой")
private val SUBTITLE_BG_MODES = listOf("Без фона", "Полупрозрачный", "Чёрный")
private val AUTO_HIDE_OPTIONS = listOf(3, 5, 10)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerHudOverlay(
    state: PlayerUiState,
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    onUserInteraction: () -> Unit,
    onToggleHud: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleOrientation: () -> Unit,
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

    var activeModal by remember { mutableStateOf(PlayerOverlayModal.NONE) }
    var containerSize by remember { mutableStateOf(IntSize(1920, 1080)) }
    var gestureMode by remember { mutableStateOf(GestureMode.NONE) }
    var gestureSeekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekDragAccumPx by remember { mutableFloatStateOf(0f) }
    val latestPositionProvider by rememberUpdatedState(positionMsProvider)
    val latestDurationProvider by rememberUpdatedState(durationMsProvider)

    LaunchedEffect(activeModal) {
        onModalVisibilityChange(activeModal != PlayerOverlayModal.NONE)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(state.isLocked, state.gesturesEnabled) {
                detectTapGestures(
                    onTap = { onToggleHud() },
                    onDoubleTap = { offset ->
                        if (state.isLocked || !state.gesturesEnabled) return@detectTapGestures
                        onUserInteraction()
                        if (offset.x < containerSize.width / 2f) {
                            onSeekBy(-10_000L)
                        } else {
                            onSeekBy(10_000L)
                        }
                    }
                )
            }
            .pointerInput(state.isLocked, state.gesturesEnabled) {
                if (state.isLocked || !state.gesturesEnabled) return@pointerInput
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
                                kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y) * 1.2f ->
                                    GestureMode.SEEK
                                change.position.x < containerSize.width * 0.48f ->
                                    GestureMode.BRIGHTNESS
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
        // Buffering spinner only
        if (state.isBuffering && state.errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Persistent clock overlay when alwaysShowClock == true and HUD hidden/locked
        if (state.alwaysShowClock && (!state.isHudVisible || state.isLocked)) {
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

        // Minimal Main HUD
        AnimatedVisibility(
            visible = state.isHudVisible,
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
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Bar: Back, Title/Episode info or Spacer, Lock, Orientation, Clock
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
                        PlayerHudIconButton(
                            icon = Icons.Outlined.ScreenRotation,
                            contentDescription = "Повернуть экран",
                            onClick = {
                                onUserInteraction()
                                onToggleOrientation()
                            }
                        )
                        PlayerClockBadge(verticalPadding = 6.dp)
                    }

                    // Center controls: -10s, Play/Pause, +10s
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!state.isBuffering && state.errorMessage == null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(28.dp)
                            ) {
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
                                        imageVector = if (state.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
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
                            }
                        }
                    }

                    // Bottom section: Title & meta + timeline + controls
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            val titleWithYear = buildString {
                                append(state.title)
                                state.year?.takeIf { it > 0 }?.let { y ->
                                    if (!state.title.contains("($y)")) {
                                        append(" ($y)")
                                    }
                                }
                                if (state.subtitleLine.isNotBlank()) {
                                    append(" · ")
                                    append(state.subtitleLine)
                                }
                            }
                            Text(
                                text = titleWithYear,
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

                            state.torrBufferText?.takeIf { it.isNotBlank() }?.let { torrLine ->
                                Text(
                                    text = torrLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Isolated timeline composable: position/duration reads recompose only this bar.
                        PlayerTimelineBar(
                            positionMsProvider = positionMsProvider,
                            durationMsProvider = durationMsProvider,
                            onUserInteraction = onUserInteraction,
                            onSeekTo = onSeekTo
                        )

                        // Compact bottom control bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (state.episodes.size > 1) {
                                    PlayerHudIconButton(
                                        icon = Icons.Outlined.SkipPrevious,
                                        contentDescription = "Предыдущая серия",
                                        enabled = state.currentEpisodeIndex > 0,
                                        onClick = {
                                            onUserInteraction()
                                            if (state.currentEpisodeIndex > 0) {
                                                onSelectEpisode(state.currentEpisodeIndex - 1)
                                            }
                                        }
                                    )
                                    PlayerHudIconButton(
                                        icon = Icons.Outlined.SkipNext,
                                        contentDescription = "Следующая серия",
                                        enabled = state.currentEpisodeIndex < state.episodes.lastIndex,
                                        onClick = {
                                            onUserInteraction()
                                            if (state.currentEpisodeIndex < state.episodes.lastIndex) {
                                                onSelectEpisode(state.currentEpisodeIndex + 1)
                                            }
                                        }
                                    )
                                    PlayerHudIconButton(
                                        icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                                        contentDescription = "Список серий",
                                        onClick = {
                                            onUserInteraction()
                                            activeModal = PlayerOverlayModal.EPISODES
                                        }
                                    )
                                }
                                PlayerHudIconButton(
                                    icon = Icons.Outlined.Info,
                                    contentDescription = "Информация о потоке",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.STREAM_INFO
                                    }
                                )
                                PlayerHudIconButton(
                                    icon = Icons.Outlined.Settings,
                                    contentDescription = "Настройки плеера",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.SETTINGS
                                    }
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PlayerHudIconButton(
                                    icon = Icons.Outlined.Audiotrack,
                                    contentDescription = "Аудиодорожки",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.AUDIO
                                    }
                                )
                                PlayerHudIconButton(
                                    icon = Icons.Outlined.Subtitles,
                                    contentDescription = "Субтитры",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.SUBTITLES
                                    }
                                )
                                PlayerHudIconButton(
                                    icon = Icons.Outlined.HighQuality,
                                    contentDescription = "Качество",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.QUALITY
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Scrollable Modal Dialog: "Настройки плеера"
        if (activeModal == PlayerOverlayModal.SETTINGS) {
            PlayerSettingsDialog(
                state = state,
                onDismiss = { activeModal = PlayerOverlayModal.NONE },
                onSpeedChange = onSpeedChange,
                onResizeModeChange = onResizeModeChange,
                onZoomChange = onZoomChange,
                onDecoderPreferenceChange = onDecoderPreferenceChange,
                onBoostChange = onBoostChange,
                onOpenSubtitleAppearance = { activeModal = PlayerOverlayModal.SUBTITLE_APPEARANCE },
                onDolbyDecoderChange = onDolbyDecoderChange,
                onVolumeNormalizationChange = onVolumeNormalizationChange,
                onGesturesEnabledChange = onGesturesEnabledChange,
                onHudAutoHideSecondsChange = onHudAutoHideSecondsChange,
                onAlwaysShowClockChange = onAlwaysShowClockChange,
                onOpenQuality = { activeModal = PlayerOverlayModal.QUALITY },
                onOpenAudio = { activeModal = PlayerOverlayModal.AUDIO },
                onOpenSubtitles = { activeModal = PlayerOverlayModal.SUBTITLES },
                onEnterPip = {
                    activeModal = PlayerOverlayModal.NONE
                    onEnterPip()
                },
                onOpenExternal = {
                    activeModal = PlayerOverlayModal.NONE
                    onOpenExternal()
                }
            )
        }

        // Dialog: "Вид субтитров"
        if (activeModal == PlayerOverlayModal.SUBTITLE_APPEARANCE) {
            SubtitleAppearanceDialog(
                scalePercent = state.subtitleScalePercent,
                colorLabel = state.subtitleColor,
                bgMode = state.subtitleBgMode,
                onChange = onSubtitleAppearanceChange,
                onDismiss = { activeModal = PlayerOverlayModal.SETTINGS }
            )
        }

        // Dialog: "Информация о потоке"
        if (activeModal == PlayerOverlayModal.STREAM_INFO) {
            StreamInfoDialog(
                state = state,
                onDismiss = { activeModal = PlayerOverlayModal.NONE }
            )
        }

        // Bottom Sheets for Quality, Audio, Subtitles, Episodes
        if (activeModal in setOf(
                PlayerOverlayModal.QUALITY,
                PlayerOverlayModal.AUDIO,
                PlayerOverlayModal.SUBTITLES,
                PlayerOverlayModal.EPISODES
            )
        ) {
            ModalBottomSheet(
                onDismissRequest = { activeModal = PlayerOverlayModal.NONE },
                shape = shapeTokens.sheetTop,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                when (activeModal) {
                    PlayerOverlayModal.QUALITY -> {
                        SheetHeader("Качество видео")
                        if (state.qualities.isEmpty()) {
                            Text(
                                text = "Автоматический поток (HLS/DASH)",
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                                itemsIndexed(
                                    items = state.qualities,
                                    key = { idx, q -> "${q.id}_$idx" },
                                    contentType = { _, _ -> "quality_row" }
                                ) { _, q ->
                                    SheetSelectRow(
                                        title = q.label,
                                        selected = q.isSelected,
                                        onClick = {
                                            onSelectQuality(q)
                                            activeModal = PlayerOverlayModal.NONE
                                        }
                                    )
                                }
                            }
                        }
                    }

                    PlayerOverlayModal.AUDIO -> {
                        SheetHeader("Аудиодорожки")
                        if (state.audioTracks.isEmpty()) {
                            Text(
                                text = "Встроенная дорожка по умолчанию",
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                                itemsIndexed(
                                    items = state.audioTracks,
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
                                        onClick = {
                                            onSelectAudio(track)
                                            activeModal = PlayerOverlayModal.NONE
                                        }
                                    )
                                }
                            }
                        }
                    }

                    PlayerOverlayModal.SUBTITLES -> {
                        SheetHeader("Субтитры")
                        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                            item(key = "subs_off", contentType = "subtitle_row") {
                                SheetSelectRow(
                                    title = "Выключены",
                                    selected = state.subtitleTracks.none { it.isSelected },
                                    onClick = {
                                        onSelectSubtitle(null)
                                        activeModal = PlayerOverlayModal.NONE
                                    }
                                )
                            }
                            itemsIndexed(
                                items = state.subtitleTracks,
                                key = { idx, sub -> "${sub.id}_$idx" },
                                contentType = { _, _ -> "subtitle_row" }
                            ) { _, sub ->
                                SheetSelectRow(
                                    title = sub.label,
                                    selected = sub.isSelected,
                                    onClick = {
                                        onSelectSubtitle(sub)
                                        activeModal = PlayerOverlayModal.NONE
                                    }
                                )
                            }
                        }
                    }

                    PlayerOverlayModal.EPISODES -> {
                        SheetHeader("Выбор серии")
                        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                            itemsIndexed(
                                items = state.episodes,
                                key = { idx, ep -> "pep_${ep.season}_${ep.episode}_$idx" },
                                contentType = { _, _ -> "episode_row" }
                            ) { idx, ep ->
                                SheetSelectRow(
                                    title = "S${ep.season} E${ep.episode} — ${ep.title.ifBlank { "Серия ${ep.episode}" }}",
                                    selected = idx == state.currentEpisodeIndex,
                                    onClick = {
                                        onSelectEpisode(idx)
                                        activeModal = PlayerOverlayModal.NONE
                                    }
                                )
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun PlayerClockBadge(
    modifier: Modifier = Modifier,
    verticalPadding: androidx.compose.ui.unit.Dp = 6.dp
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
    buttonSize: androidx.compose.ui.unit.Dp = 44.dp,
    iconSize: androidx.compose.ui.unit.Dp = 22.dp,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSettingsDialog(
    state: PlayerUiState,
    onDismiss: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onResizeModeChange: (String) -> Unit,
    onZoomChange: (Float) -> Unit,
    onDecoderPreferenceChange: (String) -> Unit,
    onBoostChange: (Int) -> Unit,
    onOpenSubtitleAppearance: () -> Unit,
    onDolbyDecoderChange: (String) -> Unit,
    onVolumeNormalizationChange: (Boolean) -> Unit,
    onGesturesEnabledChange: (Boolean) -> Unit,
    onHudAutoHideSecondsChange: (Int) -> Unit,
    onAlwaysShowClockChange: (Boolean) -> Unit,
    onOpenQuality: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 540.dp)
                .heightIn(max = 560.dp)
                .padding(16.dp),
            shape = shapeTokens.card,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Настройки плеера",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Готово")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModalChoiceChip("Качество", false, onOpenQuality)
                    ModalChoiceChip("Аудио", false, onOpenAudio)
                    ModalChoiceChip("Субтитры", false, onOpenSubtitles)
                    ModalChoiceChip("PiP", false, onEnterPip)
                    ModalChoiceChip("Внешний плеер", false, onOpenExternal)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SettingSectionTitle("Скорость")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SPEED_STEPS.forEach { spd ->
                        val label = if (spd == 1.0f || spd == 2.0f) "${spd.toInt()}×" else "${spd}×"
                        ModalChoiceChip(
                            label = label,
                            selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.01f,
                            onClick = { onSpeedChange(spd) }
                        )
                    }
                }

                SettingSectionTitle("Масштаб картинки")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RESIZE_MODES.forEach { mode ->
                        ModalChoiceChip(
                            label = mode,
                            selected = state.resizeModeLabel == mode,
                            onClick = { onResizeModeChange(mode) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Зум: ${(state.zoomScale * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(84.dp)
                    )
                    Slider(
                        value = state.zoomScale.coerceIn(1.0f, 1.8f),
                        onValueChange = { onZoomChange(it) },
                        valueRange = 1.0f..1.8f,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onZoomChange(1.0f) }) {
                        Text("100%")
                    }
                }

                SettingSectionTitle("Декодер")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Аппаратный", "FFmpeg").forEach { dec ->
                        ModalChoiceChip(
                            label = dec,
                            selected = state.decoderLabel == dec,
                            onClick = { onDecoderPreferenceChange(dec) }
                        )
                    }
                }

                SettingSectionTitle("Громкость (усиление ${state.volumeBoostPercent}%)")
                Slider(
                    value = state.volumeBoostPercent.toFloat().coerceIn(100f, 200f),
                    onValueChange = { onBoostChange(it.roundToInt()) },
                    valueRange = 100f..200f
                )

                Surface(
                    onClick = onOpenSubtitleAppearance,
                    shape = shapeTokens.control,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Вид субтитров", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                "${state.subtitleScalePercent}% · ${state.subtitleColor} · ${state.subtitleBgMode}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                SettingSectionTitle("Декодер Dolby-звука")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("FFmpeg", "Системный").forEach { mode ->
                        ModalChoiceChip(
                            label = mode,
                            selected = state.dolbyDecoderLabel == mode,
                            onClick = { onDolbyDecoderChange(mode) }
                        )
                    }
                }

                ToggleSettingRow(
                    title = "Выравнивание громкости",
                    subtitle = if (state.volumeNormalizationEnabled) "Включено" else "Выключено",
                    checked = state.volumeNormalizationEnabled,
                    onCheckedChange = onVolumeNormalizationChange
                )

                ToggleSettingRow(
                    title = "Жесты",
                    subtitle = if (state.gesturesEnabled) "Включены" else "Выключены",
                    checked = state.gesturesEnabled,
                    onCheckedChange = onGesturesEnabledChange
                )

                SettingSectionTitle("Автоскрытие панели")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AUTO_HIDE_OPTIONS.forEach { sec ->
                        ModalChoiceChip(
                            label = "$sec сек",
                            selected = state.autoHideSeconds == sec,
                            onClick = { onHudAutoHideSecondsChange(sec) }
                        )
                    }
                }

                ToggleSettingRow(
                    title = "Всегда показывать часы",
                    subtitle = if (state.alwaysShowClock) "Включено" else "Отключено",
                    checked = state.alwaysShowClock,
                    onCheckedChange = onAlwaysShowClockChange
                )
            }
        }
    }
}

@Composable
private fun SubtitleAppearanceDialog(
    scalePercent: Int,
    colorLabel: String,
    bgMode: String,
    onChange: (Int, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 300.dp, max = 460.dp)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = shapeTokens.card,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Вид субтитров",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TextButton(onClick = onDismiss) {
                            Text("Закрыть")
                        }
                    }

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
                }
            }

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
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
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
                    modifier = Modifier.widthIn(min = 96.dp),
                    textAlign = TextAlign.Center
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
private fun StreamInfoDialog(
    state: PlayerUiState,
    onDismiss: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 500.dp)
                .heightIn(max = 520.dp)
                .padding(16.dp),
            shape = shapeTokens.card,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Информация о потоке",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Закрыть")
                    }
                }

                InfoSectionHeader("Общие")
                InfoKeyValueRow("Плеер", "ExoPlayer")
                InfoKeyValueRow("Формат", state.streamContainerFormat)

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                InfoSectionHeader("Видео")
                InfoKeyValueRow("Кодек", state.videoCodec)
                InfoKeyValueRow("Разрешение", state.videoResolution)
                InfoKeyValueRow("Диапазон", state.videoDynamicRange)
                InfoKeyValueRow("Декодер", state.videoDecoderName.ifBlank { state.decoderLabel })

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                InfoSectionHeader("Звук")
                InfoKeyValueRow("Каналы", state.audioChannelsLabel)
                InfoKeyValueRow("Кодек", state.audioCodec)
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
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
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
                Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SheetHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
    )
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
                .heightIn(min = 52.dp)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Активно",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private fun buildStreamMetadataLine(state: PlayerUiState): String {
    return buildList {
        if (state.codecBadge.isNotBlank()) add(state.codecBadge)
        if (state.activeAudioLabel.isNotBlank()) add(state.activeAudioLabel)
        if (state.audioChannelsLabel.isNotBlank() && state.audioChannelsLabel != "—") add(state.audioChannelsLabel)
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
