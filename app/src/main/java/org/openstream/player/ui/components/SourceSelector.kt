package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.AmoledBlack
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.model.StreamVoiceGrouping
import org.openstream.player.core.model.StreamVoiceOption

data class StreamErrorNotice(
    val message: String,
    val failedProvider: String,
    val canRetryWithFreshSession: Boolean,
    val failedPlaybackKey: String,
    val alternativeProviders: List<String> = emptyList()
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceSelector(
    voices: List<StreamVoiceOption>,
    hasTorrents: Boolean,
    errorNotice: StreamErrorNotice?,
    selectedQuality: String = "",
    lastPlayedVoiceKey: String? = null,
    onSelectQuality: (String) -> Unit = {},
    onPlayVoice: (StreamVoiceOption) -> Unit,
    onDownloadVoice: (StreamVoiceOption) -> Unit,
    onRetryWithNewSessionId: (String) -> Unit,
    onSwitchToTorrents: () -> Unit,
    modifier: Modifier = Modifier
) {
    val groupedVoices = remember(voices) { StreamVoiceGrouping.groupVoices(voices) }
    val qualityChips = remember(groupedVoices) {
        listOf("Все") + listOf("1080p", "720p", "480p", "360p")
    }
    var localQuality by remember(selectedQuality) {
        mutableStateOf(selectedQuality.ifBlank { "Все" })
    }

    val providers = remember(groupedVoices) {
        listOf("Все") + groupedVoices.map { it.provider }.distinct()
    }
    var selectedProvider by remember(providers) { mutableStateOf("Все") }

    val filteredVoices = remember(groupedVoices, selectedProvider, localQuality) {
        groupedVoices.filter { voice ->
            val providerMatches = selectedProvider == "Все" || voice.provider == selectedProvider
            val qualityMatches = localQuality == "Все" || StreamVoiceGrouping.supportsQuality(voice, localQuality)
            providerMatches && qualityMatches
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (errorNotice != null) {
            StreamErrorBanner(
                voices = groupedVoices,
                hasTorrents = hasTorrents,
                errorNotice = errorNotice,
                onRetryWithNewSessionId = onRetryWithNewSessionId,
                onSelectProvider = { selectedProvider = it },
                onSwitchToTorrents = onSwitchToTorrents
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(qualityChips, key = { it }) { q ->
                FilterChip(
                    selected = localQuality.equals(q, ignoreCase = true),
                    onClick = {
                        val next = if (q == "Все") "" else q
                        localQuality = q
                        onSelectQuality(next)
                    },
                    label = { Text(q) }
                )
            }
        }

        if (providers.size > 2) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                providers.forEach { p ->
                    FilterChip(
                        selected = selectedProvider == p,
                        onClick = { selectedProvider = p },
                        label = { Text(p) }
                    )
                }
            }
        }

        if (filteredVoices.isEmpty()) {
            Text(
                text = "Онлайн-озвучки для выбранного фильтра не найдены.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredVoices.forEach { voice ->
                    val isLastPlayed = isMatchingVoice(voice, lastPlayedVoiceKey)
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
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val groupedVoices = remember(voices) { StreamVoiceGrouping.groupVoices(voices) }
    val qualityOptions = remember(groupedVoices) {
        val base = listOf("1080p", "720p", "480p", "360p")
        val extras = groupedVoices
            .flatMap { StreamVoiceGrouping.extractResolutions(it) }
            .filter { it > 1080 }
            .distinct()
            .sortedDescending()
            .map { "${it}p" }
        extras + base
    }
    val activeQuality = selectedQuality.trim()
    val filteredVoices = remember(groupedVoices, activeQuality) {
        if (activeQuality.isBlank()) groupedVoices
        else groupedVoices.filter { StreamVoiceGrouping.supportsQuality(it, activeQuality) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AmoledBlack,
        dragHandle = null
    ) {
        Scaffold(
            containerColor = AmoledBlack,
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
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Закрыть")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = AmoledBlack
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item(key = "all") {
                        FilterChip(
                            selected = activeQuality.isBlank(),
                            onClick = { onSelectQuality("") },
                            label = { Text("Все") }
                        )
                    }
                    items(qualityOptions, key = { it }) { q ->
                        val isSelected = activeQuality.equals(q, ignoreCase = true)
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectQuality(if (isSelected) "" else q) },
                            label = { Text(q) }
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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Нет озвучек для выбранного качества ($activeQuality).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = { onSelectQuality("") }) {
                            Text("Показать все качества")
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = filteredVoices,
                            key = { "${it.label}|${it.provider}|${it.playbackKey}" }
                        ) { voice ->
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
    val resolutionsText = remember(voice, selectedQuality) {
        val list = StreamVoiceGrouping.extractResolutions(voice)
        if (list.isEmpty()) ""
        else list.joinToString(" · ") { "${it}p" }
    }

    Surface(
        onClick = onPlay,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = voice.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (voice.isLocked) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Ограничен",
                            tint = semanticColors.warning,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = voice.provider,
                        style = MaterialTheme.typography.bodySmall,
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
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isLastPlayed) {
                    FilledTonalButton(
                        onClick = onPlay,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Продолжить", style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = onDownload) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Скачать офлайн",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
    val fallbackProviders = remember(voices, errorNotice) {
        val fromVoices = voices.map { it.provider }.distinct().filter {
            !it.equals(errorNotice.failedProvider, ignoreCase = true)
        }
        (fromVoices + errorNotice.alternativeProviders.filter { alt ->
            !alt.equals(errorNotice.failedProvider, ignoreCase = true)
        }).distinct()
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (errorNotice.canRetryWithFreshSession) {
                    OutlinedButton(
                        onClick = { onRetryWithNewSessionId(errorNotice.failedPlaybackKey) }
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Обновить X-Device-Id")
                    }
                }
                fallbackProviders.forEach { provider ->
                    val hasInVoices = voices.any { it.provider.equals(provider, ignoreCase = true) }
                    Button(
                        onClick = {
                            if (hasInVoices) onSelectProvider(provider)
                        }
                    ) {
                        Text(if (hasInVoices) "Перейти к $provider" else "Альтернатива: $provider")
                    }
                }
                if (hasTorrents) {
                    OutlinedButton(onClick = onSwitchToTorrents) {
                        Text("Открыть торренты")
                    }
                }
            }
        }
    }
}

private fun isMatchingVoice(voice: StreamVoiceOption, storedKey: String?): Boolean {
    if (storedKey.isNullOrBlank()) return false
    val voiceIdentity = "${voice.label.trim().lowercase()}|${voice.provider.trim().lowercase()}"
    return storedKey == voiceIdentity ||
        storedKey == voice.playbackKey ||
        voice.qualityPlaybackKeys.values.any { it == storedKey }
}
