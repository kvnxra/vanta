package org.openstream.player.ui.screens.inspector

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.core.designsystem.AmoledBlack
import org.openstream.player.core.designsystem.ErrorCoral
import org.openstream.player.core.designsystem.ExpressiveIndigo
import org.openstream.player.core.designsystem.OnExpressiveIndigo
import org.openstream.player.core.designsystem.OutlineSubtle
import org.openstream.player.core.designsystem.SuccessGreen
import org.openstream.player.core.designsystem.SurfaceElevated
import org.openstream.player.core.designsystem.SurfaceLow
import org.openstream.player.core.designsystem.TextPrimary
import org.openstream.player.core.designsystem.TextSecondary
import org.openstream.player.core.designsystem.WarningAmber
import org.openstream.player.player.PlayerActivity

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SourceInspectorScreen(
    viewModel: SourceInspectorViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SourceInspectorEffect.LaunchPlayer -> {
                    context.startActivity(PlayerActivity.createIntent(context, effect.request))
                }
                is SourceInspectorEffect.CopyUrl -> {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("openstream_url", effect.url))
                    Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
                }
                is SourceInspectorEffect.Toast -> {
                    Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Scaffold(
        containerColor = AmoledBlack,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Инспектор источников",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (state.movieTitle.isNotBlank()) {
                            Text(
                                text = state.movieTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Назад",
                            tint = TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AmoledBlack)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (state.isLoadingContext || state.isTesting) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ExpressiveIndigo,
                    trackColor = SurfaceElevated
                )
            }

            // 1. Сессионный идентификатор X-Device-Id
            InspectorSectionCard(title = "Сессия X-Device-Id") {
                Text(
                    text = state.currentDeviceId,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = TextPrimary
                )
                state.lastLimit?.let { limit ->
                    Text(
                        text = "Последний лимит HTTP 429: $limit",
                        style = MaterialTheme.typography.bodySmall,
                        color = WarningAmber
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = viewModel::rotateDeviceIdNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ExpressiveIndigo,
                            contentColor = OnExpressiveIndigo
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Новый X-Device-Id")
                    }
                    OutlinedButton(
                        onClick = { viewModel.copyUrl(state.currentDeviceId) },
                        border = BorderStroke(1.dp, OutlineSubtle)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать ID", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // 2. Расширенная выборка торрентов и резервный индексатор
            InspectorSectionCard(title = "Торренты и резервный индексатор") {
                InspectorSwitchRow(
                    title = "Расширенная выборка (premium=true)",
                    subtitle = "Передавать premium=true и X-Device-Id в API торрентов",
                    checked = state.extendedTorrentsEnabled,
                    onCheckedChange = viewModel::setExtendedTorrentsEnabled
                )
                InspectorSwitchRow(
                    title = "Фильтровать CAMRip / TS",
                    subtitle = "Исключать экранки из объединённой выдачи",
                    checked = state.hideScreenOnly,
                    onCheckedChange = viewModel::setHideScreenOnly
                )
                OutlinedTextField(
                    value = state.indexerUrlInput,
                    onValueChange = viewModel::onIndexerUrlChange,
                    label = { Text("URL индексатора (JacRed / Torznab)") },
                    placeholder = { Text("https://jacred.xyz или Torznab URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.indexerApiKeyInput,
                    onValueChange = viewModel::onIndexerApiKeyChange,
                    label = { Text("API Key индексатора (опционально)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = viewModel::saveIndexerSettings,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpressiveIndigo,
                        contentColor = OnExpressiveIndigo
                    )
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Сохранить индексатор")
                }
            }

            // 3. Ручной тест парсера
            InspectorSectionCard(title = "Ручной тест парсера") {
                Text(
                    text = "Источник / парсер",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    InspectorParserType.entries.forEach { parser ->
                        FilterChip(
                            selected = state.selectedParser == parser,
                            onClick = { viewModel.onSelectParser(parser) },
                            label = { Text(parser.title) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ExpressiveIndigo,
                                selectedLabelColor = OnExpressiveIndigo,
                                containerColor = SurfaceElevated,
                                labelColor = TextPrimary
                            )
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = state.movieIdInput,
                        onValueChange = viewModel::onMovieIdChange,
                        label = { Text("Movie ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = state.mediaTypeInput,
                        onValueChange = viewModel::onMediaTypeChange,
                        label = { Text("Тип (movie/tv)") },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f)
                    )
                }

                OutlinedTextField(
                    value = state.playbackKeyInput,
                    onValueChange = viewModel::onPlaybackKeyChange,
                    label = { Text("Ключ потока (alloha|..., veo:, collaps|, hdvb|, vkId)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.torrentQueryInput,
                    onValueChange = viewModel::onTorrentQueryChange,
                    label = { Text("Запрос для поиска торрентов") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (state.loadedVoices.isNotEmpty()) {
                    Text(
                        text = "Найденные озвучки фильма (${state.loadedVoices.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.loadedVoices.forEach { voice ->
                            FilterChip(
                                selected = state.playbackKeyInput == voice.playbackKey,
                                onClick = { viewModel.selectVoiceAndInspect(voice) },
                                label = {
                                    Text(
                                        text = "${voice.provider}: ${voice.label}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ExpressiveIndigo,
                                    selectedLabelColor = OnExpressiveIndigo,
                                    containerColor = SurfaceElevated,
                                    labelColor = TextPrimary
                                )
                            )
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.runManualTest(forceRefresh = true) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ExpressiveIndigo,
                            contentColor = OnExpressiveIndigo
                        )
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Запустить тест")
                    }
                    OutlinedButton(
                        onClick = { viewModel.loadMovieContext(recheckAlloha = true) },
                        border = BorderStroke(1.dp, OutlineSubtle)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("X-Premium-Recheck")
                    }
                }
            }

            // 4. Диагностика ответа: HTTP-статус, потоки, субтитры, ip_hint
            if (state.httpStatusSummary != null || state.catalogStatusSummary != null || state.errorMessage != null) {
                InspectorSectionCard(title = "Результат парсинга") {
                    state.catalogStatusSummary?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    state.httpStatusSummary?.let {
                        Text(
                            text = "Статус: $it",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (state.errorMessage == null) SuccessGreen else WarningAmber
                        )
                    }

                    state.resolvedStream?.let { stream ->
                        val ipHintLabel = stream.ipHint ?: "Не задан (Dual-stack)"
                        val ipHintColor = if (stream.ipHint.equals("IPv4", ignoreCase = true)) ExpressiveIndigo else TextSecondary
                        Text(
                            text = "Сетевой стек (ip_hint): $ipHintLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ipHintColor
                        )

                        stream.primaryUrl()?.let { primary ->
                            StreamUrlRow(
                                label = "Основной поток (${stream.providerName.ifBlank { "Primary" }})",
                                url = primary,
                                onPlay = { viewModel.playStreamUrl(primary, "Primary") },
                                onCopy = { viewModel.copyUrl(primary) }
                            )
                        }

                        stream.reserveUrl?.takeIf { it.isNotBlank() }?.let { reserve ->
                            StreamUrlRow(
                                label = "Резервный поток (reserve)",
                                url = reserve,
                                onPlay = { viewModel.playStreamUrl(reserve, "Reserve") },
                                onCopy = { viewModel.copyUrl(reserve) }
                            )
                        }

                        stream.dashUrl?.takeIf { it.isNotBlank() && it != stream.primaryUrl() }?.let { dash ->
                            StreamUrlRow(
                                label = "DASH поток",
                                url = dash,
                                onPlay = { viewModel.playStreamUrl(dash, "DASH") },
                                onCopy = { viewModel.copyUrl(dash) }
                            )
                        }

                        stream.directUrls.forEach { q ->
                            StreamUrlRow(
                                label = "Качество: ${q.label}",
                                url = q.url,
                                onPlay = { viewModel.playStreamUrl(q.url, q.label) },
                                onCopy = { viewModel.copyUrl(q.url) }
                            )
                        }

                        if (stream.subtitles.isNotEmpty()) {
                            Text(
                                text = "Субтитры (${stream.subtitles.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = ExpressiveIndigo
                            )
                            stream.subtitles.forEach { sub ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = SurfaceElevated
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Subtitles,
                                                contentDescription = null,
                                                tint = ExpressiveIndigo,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = "${sub.label} (${sub.language.ifBlank { "und" }})",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = TextPrimary
                                                )
                                                Text(
                                                    text = sub.url,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        IconButton(onClick = { viewModel.copyUrl(sub.url) }) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать", tint = TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    state.errorMessage?.let { err ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = ErrorCoral)
                            Text(text = err, style = MaterialTheme.typography.bodyMedium, color = ErrorCoral)
                        }
                        if (state.alternativeProviders.isNotEmpty()) {
                            Text(
                                text = "Доступные альтернативы: ${state.alternativeProviders.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // 5. Список раздач
            if (state.torrents.isNotEmpty() || state.torrentStatusSummary != null) {
                InspectorSectionCard(title = "Торрент-раздачи (${state.torrents.size})") {
                    state.torrentStatusSummary?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    state.torrents.forEach { torrent ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = SurfaceElevated
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = torrent.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = buildList {
                                        add("▲ ${torrent.seeders}")
                                        torrent.quality?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        if (torrent.sizeText.isNotBlank()) add(torrent.sizeText)
                                        torrent.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
                                        if (torrent.isScreen) add("CAM/TS")
                                    }.joinToString(" • ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { viewModel.copyUrl(torrent.magnetOrUrl) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "Копировать magnet",
                                            tint = TextSecondary
                                        )
                                    }
                                    IconButton(onClick = { viewModel.playTorrent(torrent) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = "Запустить в плеере",
                                            tint = ExpressiveIndigo
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InspectorSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SurfaceLow),
        border = BorderStroke(1.dp, OutlineSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ExpressiveIndigo
            )
            content()
        }
    }
}

@Composable
private fun InspectorSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StreamUrlRow(
    label: String,
    url: String,
    onPlay: () -> Unit,
    onCopy: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = SurfaceElevated
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = ExpressiveIndigo
                )
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCopy) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Копировать ссылку",
                        tint = TextSecondary
                    )
                }
                IconButton(onClick = onPlay) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Запустить в плеере",
                        tint = ExpressiveIndigo
                    )
                }
            }
        }
    }
}
