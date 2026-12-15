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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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

data class PlayerUiState(
    val title: String = "",
    val year: Int? = null,
    val subtitleLine: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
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

    var activeModal by remember { mutableStateOf(PlayerOverlayModal.NONE) }
    var containerSize by remember { mutableStateOf(IntSize(1920, 1080)) }
    var gestureMode by remember { mutableStateOf(GestureMode.NONE) }
    var gestureSeekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekDragAccumPx by remember { mutableFloatStateOf(0f) }
    var scrubbingPosition by remember { mutableStateOf<Float?>(null) }
    var currentClock by remember { mutableStateOf(formatNowClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            currentClock = formatNowClock()
            delay(10_000L)
        }
    }

    LaunchedEffect(activeModal) {
        onModalVisibilityChange(activeModal != PlayerOverlayModal.NONE)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(state.isLocked, state.gesturesEnabled, state.durationMs, state.positionMs) {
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
            .pointerInput(state.isLocked, state.gesturesEnabled, state.durationMs) {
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
                                val target = (state.positionMs + deltaMs).coerceIn(0L, state.durationMs.coerceAtLeast(0L))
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
        // Buffering spinner only (center play/pause stays hidden while buffering)
        if (state.isBuffering && state.errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color(0xFF8B9FFF)
            )
        }

        // Persistent clock overlay when alwaysShowClock == true and HUD hidden/locked
        if (state.alwaysShowClock && (!state.isHudVisible || state.isLocked)) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 12.dp, end = 16.dp),
                shape = RoundedCornerShape(10.dp),
                color = Color(0x990D0D11)
            ) {
                Text(
                    text = currentClock,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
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
                shape = RoundedCornerShape(24.dp),
                color = Color(0xCC0D0D11)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when (gestureMode) {
                            GestureMode.BRIGHTNESS -> Icons.Rounded.BrightnessMedium
                            GestureMode.VOLUME -> Icons.AutoMirrored.Rounded.VolumeUp
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = null,
                        tint = Color(0xFF8B9FFF)
                    )
                    Text(
                        text = gesturePillText,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White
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
                shape = RoundedCornerShape(16.dp),
                color = Color(0xCC16161E)
            ) {
                Text(
                    text = notice,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFF8B9FFF)
                )
            }
        }

        // Error overlay
        state.errorMessage?.let { err ->
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xEE16161E)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Ошибка воспроизведения",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xCCFFFFFF)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = onOpenExternal) {
                            Text("Внешний плеер")
                        }
                        TextButton(onClick = onBack) {
                            Text("Закрыть")
                        }
                    }
                }
            }
        }

        // Main HUD
        AnimatedVisibility(
            visible = state.isHudVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (state.isLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(16.dp)
                ) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopStart),
                        shape = CircleShape,
                        color = Color(0xAA0D0D11)
                    ) {
                        IconButton(
                            onClick = {
                                onUserInteraction()
                                onToggleLock()
                            }
                        ) {
                            Icon(Icons.Rounded.Lock, contentDescription = "Разблокировать", tint = Color.White)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0xCC000000),
                                0.24f to Color.Transparent,
                                0.62f to Color.Transparent,
                                1f to Color(0xDD000000)
                            )
                        )
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Bar: Back, Lock, Orientation, Clock on the right
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularHudIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Назад",
                            onClick = onBack
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        CircularHudIconButton(
                            icon = Icons.Rounded.LockOpen,
                            contentDescription = "Блокировать касания",
                            onClick = {
                                onUserInteraction()
                                onToggleLock()
                            }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularHudIconButton(
                            icon = Icons.Rounded.ScreenRotation,
                            contentDescription = "Повернуть экран",
                            onClick = {
                                onUserInteraction()
                                onToggleOrientation()
                            }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0x990D0D11)
                        ) {
                            Text(
                                text = currentClock,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }

                    // Center Play/Pause only when NOT buffering
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!state.isBuffering && state.errorMessage == null) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF8B9FFF).copy(alpha = 0.92f))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {
                                            onUserInteraction()
                                            onPlayPause()
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести",
                                    tint = Color.Black,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                    }

                    // Bottom section: Left info block above seekbar + seekbar + row of circular buttons
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Left block above seekbar: Title (Year), Metadata line, TorrServer buffer line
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
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            val metaSummary = buildStreamMetadataLine(state)
                            if (metaSummary.isNotBlank()) {
                                Text(
                                    text = metaSummary,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xD9FFFFFF),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            state.torrBufferText?.takeIf { it.isNotBlank() }?.let { torrLine ->
                                Text(
                                    text = torrLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF8B9FFF),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Seekbar + timestamps
                        val durationFloat = state.durationMs.coerceAtLeast(1L).toFloat()
                        val displayPos = scrubbingPosition?.toLong() ?: state.positionMs

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatDuration(displayPos),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                            Slider(
                                value = (scrubbingPosition ?: state.positionMs.toFloat()).coerceIn(0f, durationFloat),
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
                                    thumbColor = Color(0xFF8B9FFF),
                                    activeTrackColor = Color(0xFF8B9FFF),
                                    inactiveTrackColor = Color(0x44FFFFFF)
                                )
                            )
                            Text(
                                text = formatDuration(state.durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xCCFFFFFF)
                            )
                        }

                        // Circular controls row below seekbar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularHudIconButton(
                                    icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Пауза" else "Пуск",
                                    accent = true,
                                    onClick = {
                                        onUserInteraction()
                                        onPlayPause()
                                    }
                                )
                                if (state.episodes.size > 1) {
                                    CircularHudIconButton(
                                        icon = Icons.Rounded.SkipPrevious,
                                        contentDescription = "Предыдущая серия",
                                        enabled = state.currentEpisodeIndex > 0,
                                        onClick = {
                                            onUserInteraction()
                                            if (state.currentEpisodeIndex > 0) {
                                                onSelectEpisode(state.currentEpisodeIndex - 1)
                                            }
                                        }
                                    )
                                    CircularHudIconButton(
                                        icon = Icons.Rounded.SkipNext,
                                        contentDescription = "Следующая серия",
                                        enabled = state.currentEpisodeIndex < state.episodes.lastIndex,
                                        onClick = {
                                            onUserInteraction()
                                            if (state.currentEpisodeIndex < state.episodes.lastIndex) {
                                                onSelectEpisode(state.currentEpisodeIndex + 1)
                                            }
                                        }
                                    )
                                    CircularHudIconButton(
                                        icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                        contentDescription = "Список серий",
                                        onClick = {
                                            onUserInteraction()
                                            activeModal = PlayerOverlayModal.EPISODES
                                        }
                                    )
                                }
                                CircularHudIconButton(
                                    icon = Icons.Rounded.Settings,
                                    contentDescription = "Настройки плеера",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.SETTINGS
                                    }
                                )
                                CircularHudIconButton(
                                    icon = Icons.Rounded.Info,
                                    contentDescription = "Информация о потоке",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.STREAM_INFO
                                    }
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularHudIconButton(
                                    icon = Icons.Rounded.Audiotrack,
                                    contentDescription = "Аудиодорожки",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.AUDIO
                                    }
                                )
                                CircularHudIconButton(
                                    icon = Icons.Rounded.Subtitles,
                                    contentDescription = "Субтитры",
                                    onClick = {
                                        onUserInteraction()
                                        activeModal = PlayerOverlayModal.SUBTITLES
                                    }
                                )
                                CircularHudIconButton(
                                    icon = Icons.Rounded.HighQuality,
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

        // Dialog: "Вид субтитров" with live "Пример субтитров" below the dialog card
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
                containerColor = Color(0xFF0D0D11)
            ) {
                when (activeModal) {
                    PlayerOverlayModal.QUALITY -> {
                        SheetHeader("Качество видео")
                        if (state.qualities.isEmpty()) {
                            Text(
                                "Автоматический поток (HLS/DASH)",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                        } else {
                            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                                itemsIndexed(state.qualities) { _, q ->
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
                                "Встроенная дорожка по умолчанию",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                        } else {
                            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                                itemsIndexed(state.audioTracks) { _, track ->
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
                            item {
                                SheetSelectRow(
                                    title = "Выключены",
                                    selected = state.subtitleTracks.none { it.isSelected },
                                    onClick = {
                                        onSelectSubtitle(null)
                                        activeModal = PlayerOverlayModal.NONE
                                    }
                                )
                            }
                            itemsIndexed(state.subtitleTracks) { _, sub ->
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
                            itemsIndexed(state.episodes) { idx, ep ->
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
private fun CircularHudIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    accent: Boolean = false,
    onClick: () -> Unit
) {
    val bgColor = when {
        accent -> Color(0xFF8B9FFF).copy(alpha = 0.9f)
        else -> Color(0xCC16161E)
    }
    val tint = when {
        !enabled -> Color(0x44FFFFFF)
        accent -> Color.Black
        else -> Color.White
    }
    Surface(
        shape = CircleShape,
        color = bgColor,
        border = if (!accent) BorderStroke(1.dp, Color(0x33FFFFFF)) else null
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp)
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
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 540.dp)
                .heightIn(max = 560.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF0D0D11),
            border = BorderStroke(1.dp, Color(0xFF1E1E2A))
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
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
                        color = Color.White
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Готово", color = Color(0xFF8B9FFF))
                    }
                }

                // Quick track selectors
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

                HorizontalDivider(color = Color(0xFF1F1F29))

                // 1. Скорость (0.5×..2×)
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

                // 2. Масштаб картинки (По умолчанию / Обрезать / Растянуть / зум)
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
                        color = Color(0xCCFFFFFF),
                        modifier = Modifier.width(84.dp)
                    )
                    Slider(
                        value = state.zoomScale.coerceIn(1.0f, 1.8f),
                        onValueChange = { onZoomChange(it) },
                        valueRange = 1.0f..1.8f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFF8B9FFF),
                            activeTrackColor = Color(0xFF8B9FFF)
                        )
                    )
                    TextButton(onClick = { onZoomChange(1.0f) }) {
                        Text("100%", color = Color(0xFF8B9FFF))
                    }
                }

                // 3. Декодер (Аппаратный / FFmpeg)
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

                // 4. Громкость (100%–200% via LoudnessEnhancer)
                SettingSectionTitle("Громкость (усиление ${state.volumeBoostPercent}%)")
                Slider(
                    value = state.volumeBoostPercent.toFloat().coerceIn(100f, 200f),
                    onValueChange = { onBoostChange(it.roundToInt()) },
                    valueRange = 100f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF8B9FFF),
                        activeTrackColor = Color(0xFF8B9FFF)
                    )
                )

                // 5. Вид субтитров
                Surface(
                    onClick = onOpenSubtitleAppearance,
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF16161E)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Вид субтитров", style = MaterialTheme.typography.bodyLarge, color = Color.White)
                            Text(
                                "${state.subtitleScalePercent}% · ${state.subtitleColor} · ${state.subtitleBgMode}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0x99FFFFFF)
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color(0xFF8B9FFF))
                    }
                }

                // 6. Декодер Dolby-звука (FFmpeg / Системный)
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

                // 7. Выравнивание громкости (Вкл / Выкл)
                ToggleSettingRow(
                    title = "Выравнивание громкости",
                    subtitle = if (state.volumeNormalizationEnabled) "Вкл" else "Выкл",
                    checked = state.volumeNormalizationEnabled,
                    onCheckedChange = onVolumeNormalizationChange
                )

                // 8. Жесты (Вкл / Выкл)
                ToggleSettingRow(
                    title = "Жесты",
                    subtitle = if (state.gesturesEnabled) "Вкл" else "Выкл",
                    checked = state.gesturesEnabled,
                    onCheckedChange = onGesturesEnabledChange
                )

                // 9. Автоскрытие панели (3 сек / 5 сек / 10 сек)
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

                // 10. Всегда показывать часы (Вкл / Отключено)
                ToggleSettingRow(
                    title = "Всегда показывать часы",
                    subtitle = if (state.alwaysShowClock) "Вкл" else "Отключено",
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
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF0D0D11),
                border = BorderStroke(1.dp, Color(0xFF1E1E2A))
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
                            color = Color.White
                        )
                        TextButton(onClick = onDismiss) {
                            Text("Закрыть", color = Color(0xFF8B9FFF))
                        }
                    }

                    // Stepper: Размер (75%..200%)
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

                    // Stepper: Цвет (Белый / Жёлтый / Голубой)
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

                    // Stepper: Фон (Без фона / Полупрозрачный / Чёрный)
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

            // Live subtitle preview directly beneath dialog card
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
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF16161E)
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
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrev, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Назад", tint = Color(0xFF8B9FFF))
                }
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    modifier = Modifier.widthIn(min = 96.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Вперёд", tint = Color(0xFF8B9FFF))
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
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 500.dp)
                .heightIn(max = 520.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF0D0D11),
            border = BorderStroke(1.dp, Color(0xFF1E1E2A))
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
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
                        color = Color.White
                    )
                    TextButton(onClick = onDismiss) {
                        Text("Закрыть", color = Color(0xFF8B9FFF))
                    }
                }

                InfoSectionHeader("Общие")
                InfoKeyValueRow("Плеер", "ExoPlayer")
                InfoKeyValueRow("Формат", state.streamContainerFormat)

                HorizontalDivider(color = Color(0xFF1F1F29))

                InfoSectionHeader("Видео")
                InfoKeyValueRow("Кодек", state.videoCodec)
                InfoKeyValueRow("Разрешение", state.videoResolution)
                InfoKeyValueRow("Диапазон", state.videoDynamicRange)
                InfoKeyValueRow("Декодер", state.videoDecoderName.ifBlank { state.decoderLabel })

                HorizontalDivider(color = Color(0xFF1F1F29))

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
        color = Color(0xFF8B9FFF)
    )
}

@Composable
private fun InfoKeyValueRow(key: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = key, style = MaterialTheme.typography.bodyMedium, color = Color(0xAAFFFFFF))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = Color.White
        )
    }
}

@Composable
private fun SettingSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFF8B9FFF)
    )
}

@Composable
private fun ModalChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = Color(0xFF16161E),
            selectedContainerColor = Color(0xFF8B9FFF).copy(alpha = 0.22f),
            labelColor = Color.White,
            selectedLabelColor = Color(0xFF8B9FFF),
            selectedLeadingIconColor = Color(0xFF8B9FFF)
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color(0xFF262635),
            selectedBorderColor = Color(0xFF8B9FFF)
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
    Surface(
        onClick = { onCheckedChange(!checked) },
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF16161E)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color(0x99FFFFFF))
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SheetHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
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
        color = if (selected) Color(0xFF8B9FFF).copy(alpha = 0.14f) else Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (selected) Color(0xFF8B9FFF) else Color.White,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Активно",
                    tint = Color(0xFF8B9FFF),
                    modifier = Modifier.size(18.dp)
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
