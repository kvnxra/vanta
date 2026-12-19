package org.openstream.player.ui.screens.detail

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.CinematicStatePanel
import org.openstream.player.ui.components.safeStartActivity
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentFilesScreen(
    viewModel: MovieDetailViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val active = state.activeTorrentFiles

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    is MovieDetailEffect.LaunchInternalPlayer -> {
                        context.safeStartActivity(
                            PlayerActivity.createIntent(context, effect.request),
                            "Не удалось открыть плеер"
                        )
                    }
                    is MovieDetailEffect.LaunchExternalPlayer -> {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(effect.url), "video/*")
                            putExtra("title", effect.title)
                            if (effect.headers.isNotEmpty()) {
                                putExtra("headers", effect.headers.flatMap { listOf(it.key, it.value) }.toTypedArray())
                            }
                        }
                        context.safeStartActivity(
                            Intent.createChooser(intent, "Открыть в плеере"),
                            "Внешний видеоплеер не найден"
                        )
                    }
                    is MovieDetailEffect.Toast -> {
                        Toast.makeText(context, effect.message, Toast.LENGTH_SHORT).show()
                    }
                    else -> Unit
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
                            text = "Выберите серию",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        active?.torrentTitle?.takeIf { it.isNotBlank() }?.let { tTitle ->
                            Text(
                                text = tTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        if (active == null || active.files.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = layoutMetrics.horizontalPadding),
                contentAlignment = Alignment.Center
            ) {
                CinematicStatePanel(
                    icon = Icons.Outlined.Movie,
                    title = "Файлы раздачи не найдены",
                    description = "Вернитесь к списку торрентов и выберите раздачу снова.",
                    actionLabel = "Назад",
                    onAction = onBack
                )
            }
        } else {
            val normalizedHash = active.infoHash.lowercase(Locale.ROOT)
            val lastOpenedFileId = state.lastTorrentFileByHash[normalizedHash]

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(
                    horizontal = layoutMetrics.horizontalPadding,
                    vertical = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = active.files,
                    key = { "${normalizedHash}_${it.fileId}" },
                    contentType = { "torrent_file_row" }
                ) { item ->
                    val fileKey = "$normalizedHash|${item.fileId}"
                    val isWatched = state.watchedTorrentFileKeys.contains(fileKey)
                    val isLastOpened = lastOpenedFileId != null && lastOpenedFileId == item.fileId
                    val progressRatio = state.torrentFileProgressRatios[fileKey] ?: 0f

                    TorrentFileRowCard(
                        item = item,
                        isWatched = isWatched,
                        isLastOpened = isLastOpened,
                        progressRatio = progressRatio,
                        onClick = { viewModel.playTorrentFile(item) },
                        onDownload = { viewModel.downloadTorrentFile(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TorrentFileRowCard(
    item: TorrentFileUiItem,
    isWatched: Boolean,
    isLastOpened: Boolean,
    progressRatio: Float,
    onClick: () -> Unit,
    onDownload: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val subtitle = formatTorrentEpisodeSubtitle(item)
    val showProgress = progressRatio > 0.01f && progressRatio < 0.99f && !isWatched

    Surface(
        onClick = onClick,
        shape = shapeTokens.card,
        color = if (isLastOpened) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = if (isLastOpened) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
        } else {
            null
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (isLastOpened) {
                            Surface(
                                shape = shapeTokens.badge,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "Продолжить",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else if (isWatched) {
                            Icon(
                                imageVector = Icons.Outlined.Visibility,
                                contentDescription = "Просмотрено",
                                tint = semanticColors.success,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (item.sizeLabel.isNotBlank()) {
                        Text(
                            text = item.sizeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    IconButton(
                        onClick = onDownload,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Скачать серию",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (showProgress) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressRatio.coerceIn(0f, 1f))
                            .height(3.dp)
                            .clip(shapeTokens.badge)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
    }
}
