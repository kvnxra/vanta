package org.openstream.player.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

data class PlayerTrackOption(
    val id: String,
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val isSelected: Boolean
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

data class PlayerUiState(
    val title: String = "",
    val subtitleLine: String = "",
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val isHudVisible: Boolean = true,
    val isLocked: Boolean = false,
    val isInPip: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val zoomScale: Float = 1.0f,
    val volumePercent: Int = 60,
    val volumeBoostPercent: Int = 100,
    val brightnessPercent: Int = 50,
    val subtitleFontSizeSp: Float = 18f,
    val subtitleBgAlpha: Float = 0.45f,
    val qualities: List<PlayerQualityOption> = emptyList(),
    val audioTracks: List<PlayerTrackOption> = emptyList(),
    val subtitleTracks: List<PlayerTrackOption> = emptyList(),
    val episodes: List<PlayerEpisodeEntry> = emptyList(),
    val currentEpisodeIndex: Int = 0,
    val codecBadge: String = "",
    val dvFallbackActive: Boolean = false,
    val torrBufferText: String? = null,
    val adSkipNotice: String? = null,
    val errorMessage: String? = null
)

private enum class PlayerSheet {
    NONE, QUALITY, AUDIO, SUBTITLES, SPEED, ZOOM, EPISODES
}

private enum class GestureMode {
    NONE, SEEK, BRIGHTNESS, VOLUME
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerHudOverlay(
    state: PlayerUiState,
    onToggleHud: () -> Unit,
    onToggleLock: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSelectQuality: (PlayerQualityOption) -> Unit,
    onSelectAudio: (PlayerTrackOption) -> Unit,
    onSelectSubtitle: (PlayerTrackOption?) -> Unit,
    onSubtitleStyleChange: (fontSizeSp: Float, bgAlpha: Float) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onZoomChange: (Float) -> Unit,
    onVolumeAdjustDelta: (Float) -> Unit,
    onBoostChange: (Int) -> Unit,
    onBrightnessAdjustDelta: (Float) -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onEnterPip: () -> Unit,
    onOpenExternal: () -> Unit,
    onBack: () -> Unit
) {
    if (state.isInPip) return

    var activeSheet by remember { mutableStateOf(PlayerSheet.NONE) }
    var containerSize by remember { mutableStateOf(IntSize(1080, 1920)) }
    var gestureMode by remember { mutableStateOf(GestureMode.NONE) }
    var gestureSeekPreviewMs by remember { mutableStateOf<Long?>(null) }
    var seekDragAccumPx by remember { mutableFloatStateOf(0f) }
    var scrubbingPosition by remember { mutableStateOf<Float?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(state.isLocked, state.durationMs, state.positionMs) {
                detectTapGestures(
                    onTap = { onToggleHud() },
                    onDoubleTap = { offset ->
                        if (state.isLocked) return@detectTapGestures
                        if (offset.x < containerSize.width / 2f) {
                            onSeekBy(-10_000L)
                        } else {
                            onSeekBy(10_000L)
                        }
                    }
                )
            }
            .pointerInput(state.isLocked, state.durationMs) {
                if (state.isLocked) return@pointerInput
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
        if (state.isBuffering && state.errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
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
                        tint = MaterialTheme.colorScheme.primary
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
                    color = MaterialTheme.colorScheme.primary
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
                        modifier = Modifier.align(Alignment.TopEnd),
                        shape = CircleShape,
                        color = Color(0xAA0D0D11)
                    ) {
                        IconButton(onClick = onToggleLock) {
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
                                0f to Color(0xB3000000),
                                0.25f to Color.Transparent,
                                0.72f to Color.Transparent,
                                1f to Color(0xCC000000)
                            )
                        )
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Назад",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val metaLine = buildList {
                                if (state.subtitleLine.isNotBlank()) add(state.subtitleLine)
                                if (state.codecBadge.isNotBlank()) add(state.codecBadge)
                                if (state.dvFallbackActive) add("DV→HEVC")
                                state.torrBufferText?.let { add(it) }
                            }.joinToString(" • ")
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xB3FFFFFF),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = onOpenExternal) {
                            Icon(
                                Icons.Rounded.OpenInNew,
                                contentDescription = "Внешний плеер",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(
                                Icons.Rounded.PictureInPictureAlt,
                                contentDescription = "Картинка в картинке",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onToggleLock) {
                            Icon(
                                Icons.Rounded.LockOpen,
                                contentDescription = "Блокировка",
                                tint = Color.White
                            )
                        }
                    }

                    // Center transport controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.episodes.size > 1) {
                            IconButton(
                                onClick = {
                                    if (state.currentEpisodeIndex > 0) {
                                        onSelectEpisode(state.currentEpisodeIndex - 1)
                                    }
                                },
                                enabled = state.currentEpisodeIndex > 0
                            ) {
                                Icon(
                                    Icons.Rounded.SkipPrevious,
                                    contentDescription = "Предыдущая серия",
                                    tint = if (state.currentEpisodeIndex > 0) Color.White else Color(0x55FFFFFF),
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                        }

                        IconButton(onClick = { onSeekBy(-10_000L) }) {
                            Icon(
                                Icons.Rounded.Replay10,
                                contentDescription = "-10 сек",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(24.dp))
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.92f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onPlayPause
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(24.dp))
                        IconButton(onClick = { onSeekBy(10_000L) }) {
                            Icon(
                                Icons.Rounded.Forward10,
                                contentDescription = "+10 сек",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        if (state.episodes.size > 1) {
                            Spacer(modifier = Modifier.width(12.dp))
                            IconButton(
                                onClick = {
                                    if (state.currentEpisodeIndex < state.episodes.lastIndex) {
                                        onSelectEpisode(state.currentEpisodeIndex + 1)
                                    }
                                },
                                enabled = state.currentEpisodeIndex < state.episodes.lastIndex
                            ) {
                                Icon(
                                    Icons.Rounded.SkipNext,
                                    contentDescription = "Следующая серия",
                                    tint = if (state.currentEpisodeIndex < state.episodes.lastIndex) Color.White else Color(0x55FFFFFF),
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                    }

                    // Bottom bar
                    Column(modifier = Modifier.fillMaxWidth()) {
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
                                onValueChange = { scrubbingPosition = it },
                                onValueChangeFinished = {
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
                                    inactiveTrackColor = Color(0x44FFFFFF)
                                )
                            )
                            Text(
                                text = formatDuration(state.durationMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xCCFFFFFF)
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            HudActionChip(Icons.Rounded.HighQuality, "Качество") {
                                activeSheet = PlayerSheet.QUALITY
                            }
                            HudActionChip(Icons.Rounded.Audiotrack, "Звук") {
                                activeSheet = PlayerSheet.AUDIO
                            }
                            HudActionChip(Icons.Rounded.Subtitles, "Субтитры") {
                                activeSheet = PlayerSheet.SUBTITLES
                            }
                            HudActionChip(Icons.Rounded.Speed, "${state.playbackSpeed}x") {
                                activeSheet = PlayerSheet.SPEED
                            }
                            HudActionChip(
                                Icons.Rounded.AspectRatio,
                                "${(state.zoomScale * 100).roundToInt()}%"
                            ) {
                                activeSheet = PlayerSheet.ZOOM
                            }
                            if (state.episodes.size > 1) {
                                HudActionChip(Icons.Rounded.PlaylistPlay, "Серии (${state.episodes.size})") {
                                    activeSheet = PlayerSheet.EPISODES
                                }
                            }
                        }
                    }
                }
            }
        }

        // Settings Bottom Sheets
        if (activeSheet != PlayerSheet.NONE) {
            ModalBottomSheet(
                onDismissRequest = { activeSheet = PlayerSheet.NONE },
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                when (activeSheet) {
                    PlayerSheet.QUALITY -> {
                        SheetHeader("Качество видео")
                        if (state.qualities.isEmpty()) {
                            Text(
                                "Автоматический поток (HLS/DASH)",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else {
                            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                                itemsIndexed(state.qualities) { _, q ->
                                    SheetSelectRow(
                                        title = q.label,
                                        selected = q.isSelected,
                                        onClick = {
                                            onSelectQuality(q)
                                            activeSheet = PlayerSheet.NONE
                                        }
                                    )
                                }
                            }
                        }
                    }

                    PlayerSheet.AUDIO -> {
                        SheetHeader("Аудиодорожка и усиление громкости")
                        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                            Text(
                                "Усиление звука (LoudnessEnhancer): ${state.volumeBoostPercent}%",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Slider(
                                value = state.volumeBoostPercent.toFloat(),
                                onValueChange = { onBoostChange(it.roundToInt()) },
                                valueRange = 100f..200f,
                                steps = 9
                            )
                        }
                        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                            itemsIndexed(state.audioTracks) { _, track ->
                                SheetSelectRow(
                                    title = track.label,
                                    selected = track.isSelected,
                                    onClick = {
                                        onSelectAudio(track)
                                        activeSheet = PlayerSheet.NONE
                                    }
                                )
                            }
                        }
                    }

                    PlayerSheet.SUBTITLES -> {
                        SheetHeader("Субтитры и внешний вид")
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Размер шрифта: ${state.subtitleFontSizeSp.roundToInt()} sp")
                            Slider(
                                value = state.subtitleFontSizeSp,
                                onValueChange = { onSubtitleStyleChange(it, state.subtitleBgAlpha) },
                                valueRange = 14f..34f
                            )
                            Text("Фон подложки: ${(state.subtitleBgAlpha * 100).roundToInt()}%")
                            Slider(
                                value = state.subtitleBgAlpha,
                                onValueChange = { onSubtitleStyleChange(state.subtitleFontSizeSp, it) },
                                valueRange = 0f..0.85f
                            )
                        }
                        SheetSelectRow(
                            title = "Выключить субтитры",
                            selected = state.subtitleTracks.none { it.isSelected },
                            onClick = {
                                onSelectSubtitle(null)
                                activeSheet = PlayerSheet.NONE
                            }
                        )
                        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                            itemsIndexed(state.subtitleTracks) { _, track ->
                                SheetSelectRow(
                                    title = track.label,
                                    selected = track.isSelected,
                                    onClick = {
                                        onSelectSubtitle(track)
                                        activeSheet = PlayerSheet.NONE
                                    }
                                )
                            }
                        }
                    }

                    PlayerSheet.SPEED -> {
                        SheetHeader("Скорость воспроизведения")
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { sp ->
                                FilterChip(
                                    selected = state.playbackSpeed == sp,
                                    onClick = {
                                        onSpeedChange(sp)
                                        activeSheet = PlayerSheet.NONE
                                    },
                                    label = { Text("${sp}x") }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    PlayerSheet.ZOOM -> {
                        SheetHeader("Масштаб видео: ${(state.zoomScale * 100).roundToInt()}%")
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Slider(
                                value = state.zoomScale,
                                onValueChange = onZoomChange,
                                valueRange = 1.0f..2.0f
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(onClick = { onZoomChange(1.0f) }) { Text("100%") }
                                TextButton(onClick = { onZoomChange(1.15f) }) { Text("115%") }
                                TextButton(onClick = { onZoomChange(1.33f) }) { Text("133%") }
                                TextButton(onClick = { onZoomChange(1.5f) }) { Text("150%") }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    PlayerSheet.EPISODES -> {
                        SheetHeader("Выбор серии")
                        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                            itemsIndexed(state.episodes) { idx, ep ->
                                SheetSelectRow(
                                    title = "S${ep.season} E${ep.episode} — ${ep.title.ifBlank { "Серия ${ep.episode}" }}",
                                    selected = idx == state.currentEpisodeIndex,
                                    onClick = {
                                        onSelectEpisode(idx)
                                        activeSheet = PlayerSheet.NONE
                                    }
                                )
                            }
                        }
                    }

                    PlayerSheet.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun HudActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color(0x6616161E)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

@Composable
private fun SheetHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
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
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent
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
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            if (selected) {
                Text("Активно", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
