package org.openstream.player.ui.screens.inspector

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicFilterChip
import org.openstream.player.ui.components.safeStartActivity

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SourceInspectorScreen(
    viewModel: SourceInspectorViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val spacing = LocalOpenStreamSpacing.current
    val layoutMetrics = LocalWindowLayoutMetrics.current

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SourceInspectorEffect.LaunchPlayer -> {
                    context.safeStartActivity(
                        PlayerActivity.createIntent(context, effect.request),
                        "Не удалось открыть плеер"
                    )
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Инспектор источников",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        if (state.movieTitle.isNotBlank()) {
                            Text(
                                text = state.movieTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        AdaptiveContentContainer(
            maxWidth = 900.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = layoutMetrics.horizontalPadding, vertical = spacing.xs),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (state.isLoadingContext || state.isTesting) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                }

                // 1. Сессионный идентификатор X-Device-Id
                InspectorSectionCard(title = "Сессия X-Device-Id") {
                    Text(
                        text = state.currentDeviceId,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    state.lastLimit?.let { limit ->
                        Text(
                            text = "Последний лимит HTTP 429: $limit",
                            style = MaterialTheme.typography.bodySmall,
                            color = semanticColors.warning
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = viewModel::rotateDeviceIdNow,
                            shape = shapeTokens.control,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Новый X-Device-Id")
                        }
                        OutlinedButton(
                            onClick = { viewModel.copyUrl(state.currentDeviceId) },
                            shape = shapeTokens.control,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Копировать ID", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // 2. Торренты и резервный индексатор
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
                        shape = shapeTokens.control,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = state.indexerApiKeyInput,
                        onValueChange = viewModel::onIndexerApiKeyChange,
                        label = { Text("API Key индексатора (опционально)") },
                        singleLine = true,
                        shape = shapeTokens.control,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = viewModel::saveIndexerSettings,
                        shape = shapeTokens.control,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Сохранить индексатор")
                    }
                }

                // 3. Ручной тест парсера
                InspectorSectionCard(title = "Ручной тест парсера") {
                    Text(
                        text = "Источник / парсер",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InspectorParserType.entries.forEach { parser ->
                            CinematicFilterChip(
                                selected = state.selectedParser == parser,
                                onClick = { viewModel.onSelectParser(parser) },
                                label = parser.title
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
                            shape = shapeTokens.control,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = state.mediaTypeInput,
                            onValueChange = viewModel::onMediaTypeChange,
                            label = { Text("Тип (movie/tv)") },
                            singleLine = true,
                            shape = shapeTokens.control,
                            modifier = Modifier.weight(0.7f)
                        )
                    }

                    OutlinedTextField(
                        value = state.playbackKeyInput,
                        onValueChange = viewModel::onPlaybackKeyChange,
                        label = { Text("Ключ потока (alloha|..., veo:, collaps|, hdvb|, vkId)") },
                        singleLine = true,
                        shape = shapeTokens.control,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = state.torrentQueryInput,
                        onValueChange = viewModel::onTorrentQueryChange,
                        label = { Text("Запрос для поиска торрентов") },
                        singleLine = true,
                        shape = shapeTokens.control,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (state.loadedVoices.isNotEmpty()) {
                        Text(
                            text = "Найденные озвучки фильма (${state.loadedVoices.size})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.loadedVoices.forEach { voice ->
                                CinematicFilterChip(
                                    selected = state.playbackKeyInput == voice.playbackKey,
                                    onClick = { viewModel.selectVoiceAndInspect(voice) },
                                    label = "${voice.provider}: ${voice.label}"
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
                            shape = shapeTokens.control,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Запустить тест")
                        }
                        OutlinedButton(
                            onClick = { viewModel.loadMovieContext(recheckAlloha = true) },
                            shape = shapeTokens.control,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("X-Premium-Recheck")
                        }
                    }
                }

                // 4. Диагностика ответа
                if (state.httpStatusSummary != null || state.catalogStatusSummary != null || state.errorMessage != null) {
                    InspectorSectionCard(title = "Результат парсинга") {
                        state.catalogStatusSummary?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        state.httpStatusSummary?.let {
                            Text(
                                text = "Статус: $it",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (state.errorMessage == null) semanticColors.success else semanticColors.warning
                            )
                        }

                        state.resolvedStream?.let { stream ->
                            val ipHintLabel = stream.ipHint ?: "Не задан (Dual-stack)"
                            val ipHintColor = if (stream.ipHint.equals("IPv4", ignoreCase = true)) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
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
                                    color = MaterialTheme.colorScheme.primary
                                )
                                stream.subtitles.forEach { sub ->
                                    Surface(
                                        shape = shapeTokens.control,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Subtitles,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Column {
                                                    Text(
                                                        text = "${sub.label} (${sub.language.ifBlank { "und" }})",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = sub.url,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { viewModel.copyUrl(sub.url) }) {
                                                Icon(
                                                    Icons.Outlined.ContentCopy,
                                                    contentDescription = "Копировать",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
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
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (state.alternativeProviders.isNotEmpty()) {
                                Text(
                                    text = "Доступные альтернативы: ${state.alternativeProviders.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 5. Список раздач
                if (state.torrents.isNotEmpty() || state.torrentStatusSummary != null) {
                    InspectorSectionCard(title = "Торрент-раздачи (${state.torrents.size})") {
                        state.torrentStatusSummary?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        state.torrents.forEach { torrent ->
                            Surface(
                                shape = shapeTokens.control,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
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
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val meta = buildList {
                                            add("Сиды: ${torrent.seeders}")
                                            torrent.quality?.takeIf { it.isNotBlank() }?.let { add(it) }
                                            if (torrent.sizeText.isNotBlank()) add(torrent.sizeText)
                                            torrent.tracker?.takeIf { it.isNotBlank() }?.let { add(it) }
                                            if (torrent.isScreen) add("CAM/TS")
                                        }.joinToString(" · ")
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { viewModel.copyUrl(torrent.magnetOrUrl) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.ContentCopy,
                                                contentDescription = "Копировать magnet",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { viewModel.playTorrent(torrent) }) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = "Запустить в плеере",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }
}

@Composable
private fun InspectorSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        shape = shapeTokens.card,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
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
    Surface(
        onClick = { onCheckedChange(!checked) },
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun StreamUrlRow(
    label: String,
    url: String,
    onPlay: () -> Unit,
    onCopy: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        shape = shapeTokens.control,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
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
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCopy) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "Копировать ссылку",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onPlay) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = "Запустить в плеере",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
