package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.model.StreamVoiceGrouping
import org.openstream.player.core.model.StreamVoiceOption

@Immutable
data class StreamErrorNotice(
    val message: String,
    val failedProvider: String,
    val canRetryWithFreshSession: Boolean,
    val failedPlaybackKey: String,
    val alternativeProviders: List<String> = emptyList()
)

@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.sourceSelectorItems(
    groupedVoices: List<StreamVoiceOption>,
    providers: List<String>,
    filteredVoices: List<StreamVoiceOption>,
    selectedProvider: String,
    localQuality: String,
    hasTorrents: Boolean,
    errorNotice: StreamErrorNotice?,
    lastPlayedVoiceKey: String?,
    onSelectQuality: (String) -> Unit,
    onSelectProvider: (String) -> Unit,
    onPlayVoice: (StreamVoiceOption) -> Unit,
    onDownloadVoice: (StreamVoiceOption) -> Unit,
    onRetryWithNewSessionId: (String) -> Unit,
    onSwitchToTorrents: () -> Unit,
    itemModifier: Modifier = Modifier
) {
    item(key = "source_controls", contentType = "source_controls") {
        Column(
            modifier = itemModifier.padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (errorNotice != null) {
                StreamErrorBanner(
                    voices = groupedVoices,
                    hasTorrents = hasTorrents,
                    errorNotice = errorNotice,
                    onRetryWithNewSessionId = onRetryWithNewSessionId,
                    onSelectProvider = onSelectProvider,
                    onSwitchToTorrents = onSwitchToTorrents
                )
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(
                    items = STANDARD_QUALITY_CHIPS,
                    key = { "sq_$it" },
                    contentType = { "quality_chip" }
                ) { q ->
                    CinematicFilterChip(
                        selected = localQuality.equals(q, ignoreCase = true),
                        onClick = { onSelectQuality(q) },
                        label = q
                    )
                }
            }

            if (providers.size > 2) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    providers.forEach { p ->
                        CinematicFilterChip(
                            selected = selectedProvider == p,
                            onClick = { onSelectProvider(p) },
                            label = p
                        )
                    }
                }
            }
        }
    }

    if (filteredVoices.isEmpty()) {
        item(key = "source_empty", contentType = "source_empty") {
            Box(modifier = itemModifier.padding(bottom = 12.dp)) {
                CinematicStatePanel(
                    icon = Icons.Outlined.Subtitles,
                    title = "Озвучки не найдены",
                    description = "Для выбранного сочетания качества и балансера нет доступных потоков."
                )
            }
        }
    } else {
        itemsIndexed(
            items = filteredVoices,
            key = { idx, v -> "v_${v.label}|${v.provider}|${v.playbackKey}_$idx" },
            contentType = { _, _ -> "voice_card" }
        ) { _, voice ->
            val isLastPlayed = isMatchingVoice(voice, lastPlayedVoiceKey)
            Box(modifier = itemModifier.padding(bottom = 10.dp)) {
                VoiceGroupCard(
                    voice = voice,
                    isLastPlayed = isLastPlayed,
                    selectedQuality = localQuality.takeIf { it != "Все" },
                    onPlay = { onPlayVoice(voice) },
                    onDownload = { onDownloadVoice(voice) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePickerSheet(
    headerTitle: String,
    subtitle: String? = null,
    voices: List<StreamVoiceOption>,
    selectedQuality: String,
    lastPlayedVoiceKey: String?,
    hasTorrents: Boolean,
    errorNotice: StreamErrorNotice?,
    onSelectQuality: (String) -> Unit,
    onPlayVoice: (StreamVoiceOption, String?) -> Unit,
    onDownloadVoice: (StreamVoiceOption, String?) -> Unit,
    onRetryWithNewSessionId: (String) -> Unit,
    onSwitchToTorrents: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val groupedVoices = remember(voices) { StreamVoiceGrouping.groupVoices(voices).toList() }
    val qualityOptions = remember(groupedVoices) {
        val base = listOf("1080p", "720p", "480p", "360p")
        val extras = groupedVoices
            .flatMap { StreamVoiceGrouping.extractResolutions(it) }
            .filter { it > 1080 }
            .distinct()
            .sortedDescending()
            .map { "${it}p" }
        (extras + base).toList()
    }
    val activeQuality = selectedQuality.trim()
    val filteredVoices = remember(groupedVoices, activeQuality) {
        if (activeQuality.isBlank()) groupedVoices
        else groupedVoices.filter { StreamVoiceGrouping.supportsQuality(it, activeQuality) }.toList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = shapeTokens.sheetTop,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = headerTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Закрыть")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item(key = "all", contentType = "quality_chip") {
                        CinematicFilterChip(
                            selected = activeQuality.isBlank(),
                            onClick = { onSelectQuality("") },
                            label = "Все"
                        )
                    }
                    items(
                        items = qualityOptions,
                        key = { "pq_$it" },
                        contentType = { "quality_chip" }
                    ) { q ->
                        val isSelected = activeQuality.equals(q, ignoreCase = true)
                        CinematicFilterChip(
                            selected = isSelected,
                            onClick = { onSelectQuality(if (isSelected) "" else q) },
                            label = q
                        )
                    }
                }

                if (errorNotice != null) {
                    StreamErrorBanner(
                        voices = groupedVoices,
                        hasTorrents = hasTorrents,
                        errorNotice = errorNotice,
                        onRetryWithNewSessionId = onRetryWithNewSessionId,
                        onSelectProvider = {},
                        onSwitchToTorrents = {
                            onDismiss()
                            onSwitchToTorrents()
                        }
                    )
                }

                if (filteredVoices.isEmpty()) {
                    CinematicStatePanel(
                        icon = Icons.Outlined.Subtitles,
                        title = "Нет озвучек для качества $activeQuality",
                        description = "Выберите другое разрешение или сбросьте фильтр качества.",
                        actionLabel = "Показать все качества",
                        onAction = { onSelectQuality("") }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(
                            items = filteredVoices,
                            key = { idx, v -> "pv_${v.label}|${v.provider}|${v.playbackKey}_$idx" },
                            contentType = { _, _ -> "voice_card" }
                        ) { _, voice ->
                            val isLastPlayed = isMatchingVoice(voice, lastPlayedVoiceKey)
                            VoiceGroupCard(
                                voice = voice,
                                isLastPlayed = isLastPlayed,
                                selectedQuality = activeQuality.takeIf { it.isNotBlank() },
                                onPlay = { onPlayVoice(voice, activeQuality.takeIf { it.isNotBlank() }) },
                                onDownload = { onDownloadVoice(voice, activeQuality.takeIf { it.isNotBlank() }) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceGroupCard(
    voice: StreamVoiceOption,
    isLastPlayed: Boolean,
    selectedQuality: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val resolutionsText = remember(voice, selectedQuality) {
        val list = StreamVoiceGrouping.extractResolutions(voice)
        if (list.isEmpty()) ""
        else list.joinToString(" · ") { "${it}p" }
    }

    Surface(
        onClick = onPlay,
        shape = shapeTokens.card,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = voice.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (voice.isLocked) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "Ограничен",
                            tint = semanticColors.warning,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = voice.provider,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (resolutionsText.isNotBlank()) {
                        Text(
                            text = "· $resolutionsText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = onDownload) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = "Скачать офлайн",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (isLastPlayed) {
                    Button(
                        onClick = onPlay,
                        shape = shapeTokens.control,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Продолжить", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onPlay,
                        shape = shapeTokens.control,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = "Смотреть",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamErrorBanner(
    voices: List<StreamVoiceOption>,
    hasTorrents: Boolean,
    errorNotice: StreamErrorNotice,
    onRetryWithNewSessionId: (String) -> Unit,
    onSelectProvider: (String) -> Unit,
    onSwitchToTorrents: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val fallbackProviders = remember(voices, errorNotice) {
        val fromVoices = voices.map { it.provider }.distinct().filter {
            !it.equals(errorNotice.failedProvider, ignoreCase = true)
        }
        (fromVoices + errorNotice.alternativeProviders.filter { alt ->
            !alt.equals(errorNotice.failedProvider, ignoreCase = true)
        }).distinct().toList()
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shapeTokens.card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = semanticColors.warning
                )
                Text(
                    text = errorNotice.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (errorNotice.canRetryWithFreshSession) {
                    OutlinedButton(
                        onClick = { onRetryWithNewSessionId(errorNotice.failedPlaybackKey) },
                        shape = shapeTokens.control,
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Обновить X-Device-Id")
                    }
                }
                fallbackProviders.forEach { provider ->
                    val hasInVoices = voices.any { it.provider.equals(provider, ignoreCase = true) }
                    Button(
                        onClick = { if (hasInVoices) onSelectProvider(provider) },
                        shape = shapeTokens.control,
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text(if (hasInVoices) "Перейти к $provider" else "Альтернатива: $provider")
                    }
                }
                if (hasTorrents) {
                    OutlinedButton(
                        onClick = onSwitchToTorrents,
                        shape = shapeTokens.control,
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text("Открыть торренты")
                    }
                }
            }
        }
    }
}

private val STANDARD_QUALITY_CHIPS = listOf("Все", "1080p", "720p", "480p", "360p")

private fun isMatchingVoice(voice: StreamVoiceOption, storedKey: String?): Boolean {
    if (storedKey.isNullOrBlank()) return false
    val voiceIdentity = "${voice.label.trim().lowercase()}|${voice.provider.trim().lowercase()}"
    return storedKey == voiceIdentity ||
        storedKey == voice.playbackKey ||
        voice.qualityPlaybackKeys.values.any { it == storedKey }
}
