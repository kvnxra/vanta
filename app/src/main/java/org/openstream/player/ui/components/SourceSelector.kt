package org.openstream.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.openstream.player.core.designsystem.LocalOpenStreamColors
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
    onPlayVoice: (StreamVoiceOption) -> Unit,
    onDownloadVoice: (StreamVoiceOption) -> Unit,
    onRetryWithNewSessionId: (String) -> Unit,
    onSwitchToTorrents: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semanticColors = LocalOpenStreamColors.current
    val providers = remember(voices) {
        listOf("Все") + voices.map { it.provider }.distinct()
    }
    var selectedProvider by remember(providers) { mutableStateOf("Все") }

    val filteredVoices = remember(voices, selectedProvider) {
        if (selectedProvider == "Все") voices else voices.filter { it.provider == selectedProvider }
    }

    val fallbackProviders = remember(voices, errorNotice) {
        if (errorNotice == null) emptyList()
        else {
            val fromVoices = voices.map { it.provider }.distinct().filter {
                !it.equals(errorNotice.failedProvider, ignoreCase = true)
            }
            (fromVoices + errorNotice.alternativeProviders.filter { alt ->
                !alt.equals(errorNotice.failedProvider, ignoreCase = true)
            }).distinct()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (errorNotice != null) {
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
                                    if (hasInVoices) selectedProvider = provider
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
                text = "Онлайн-озвучки пока не найдены.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredVoices.forEach { voice ->
                    Surface(
                        onClick = { onPlayVoice(voice) },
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
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = voice.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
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
                                val meta = buildList {
                                    add(voice.provider)
                                    if (voice.resolutions.isNotEmpty()) {
                                        add(voice.resolutions.maxOrNull()?.let { "${it}p" } ?: "")
                                    }
                                    voice.quality?.let { add(it) }
                                }.filter { it.isNotBlank() }.joinToString(" • ")
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onDownloadVoice(voice) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Скачать офлайн",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onPlayVoice(voice) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Воспроизвести",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
