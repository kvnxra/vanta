package org.openstream.player.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.MediaType
import org.openstream.player.data.local.DownloadStatus
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.PosterCard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is LibraryEffect.OpenMovie -> onOpenMovie(effect.movieId, effect.mediaType)
                is LibraryEffect.LaunchOfflinePlayer -> {
                    context.startActivity(PlayerActivity.createIntent(context, effect.request))
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Библиотека",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    if (selectedTab == 0 && state.history.isNotEmpty()) {
                        TextButton(onClick = viewModel::clearHistory) {
                            Text("Очистить")
                        }
                    } else if (selectedTab == 1) {
                        IconButton(onClick = { showNewFolderDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = "Новая папка")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("История") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Избранное") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Загрузки") })
            }

            when (selectedTab) {
                0 -> {
                    if (state.history.isEmpty()) {
                        EmptyState("История просмотров пуста")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 132.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(state.history, key = { it.movieId }) { entry ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    PosterCard(
                                        item = CatalogItem(
                                            id = entry.movieId,
                                            title = entry.title,
                                            mediaType = MediaType.fromRaw(entry.mediaType),
                                            year = entry.year,
                                            posterUrl = entry.posterUrl,
                                            imdbRating = entry.imdbRating
                                        ),
                                        onClick = { viewModel.openMovie(entry.movieId, entry.mediaType) }
                                    )
                                    TextButton(
                                        onClick = { viewModel.deleteHistoryItem(entry.movieId) },
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Text("Убрать", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = state.selectedFolderId == null,
                                onClick = { viewModel.selectFolder(null) },
                                label = { Text("Все (${state.favorites.size})") }
                            )
                            state.folders.forEach { folder ->
                                val count = state.favorites.count { it.folderId == folder.id }
                                FilterChip(
                                    selected = state.selectedFolderId == folder.id,
                                    onClick = { viewModel.selectFolder(folder.id) },
                                    trailingIcon = if (folder.id != FavoriteItemEntity.DEFAULT_FOLDER_ID) {
                                        {
                                            IconButton(
                                                onClick = { viewModel.deleteFolder(folder.id) },
                                                modifier = Modifier.size(18.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Delete,
                                                    contentDescription = "Удалить папку",
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    } else null,
                                    label = { Text("${folder.name} ($count)") }
                                )
                            }
                        }

                        val shown = remember(state.favorites, state.selectedFolderId) {
                            val fid = state.selectedFolderId
                            if (fid == null) state.favorites else state.favorites.filter { it.folderId == fid }
                        }

                        if (shown.isEmpty()) {
                            EmptyState("В выбранной папке пока пусто")
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 132.dp),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(shown, key = { it.movieId }) { fav ->
                                    Column {
                                        PosterCard(
                                            item = CatalogItem(
                                                id = fav.movieId,
                                                title = fav.title,
                                                mediaType = MediaType.fromRaw(fav.mediaType),
                                                year = fav.year,
                                                posterUrl = fav.posterUrl,
                                                imdbRating = fav.imdbRating
                                            ),
                                            onClick = { viewModel.openMovie(fav.movieId, fav.mediaType) }
                                        )
                                        TextButton(
                                            onClick = { viewModel.removeFavorite(fav.movieId) },
                                            modifier = Modifier.align(Alignment.End)
                                        ) {
                                            Text("Удалить", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (state.volumes.isNotEmpty()) {
                            item {
                                val volSummary = state.volumes.joinToString(" • ") { v ->
                                    val gb = v.freeBytes / (1024.0 * 1024.0 * 1024.0)
                                    String.format("%s: %.1f ГБ свободно", v.label, gb)
                                }
                                Text(
                                    text = volSummary,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (state.downloads.isEmpty()) {
                            item {
                                EmptyState("Офлайн-загрузки отсутствуют")
                            }
                        } else {
                            items(state.downloads, key = { it.id }) { dl ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = dl.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val sub = buildList {
                                                    if (dl.season > 0 && dl.episode > 0) add("S${dl.season}E${dl.episode}")
                                                    if (dl.voiceLabel.isNotBlank()) add(dl.voiceLabel)
                                                    add(dl.status)
                                                }.joinToString(" • ")
                                                Text(
                                                    text = sub,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row {
                                                if (dl.status == DownloadStatus.COMPLETED.name && !dl.localMediaPath.isNullOrBlank()) {
                                                    IconButton(onClick = { viewModel.playOffline(dl) }) {
                                                        Icon(
                                                            Icons.Rounded.PlayArrow,
                                                            contentDescription = "Смотреть офлайн",
                                                            tint = MaterialTheme.colorScheme.primary
                                                        )
                                                    }
                                                } else if (dl.status == DownloadStatus.FAILED.name) {
                                                    IconButton(onClick = { viewModel.retryDownload(dl) }) {
                                                        Icon(Icons.Rounded.Refresh, contentDescription = "Повторить")
                                                    }
                                                }
                                                IconButton(onClick = { viewModel.deleteDownload(dl) }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Удалить")
                                                }
                                            }
                                        }

                                        if (dl.status == DownloadStatus.DOWNLOADING.name || dl.status == DownloadStatus.QUEUED.name) {
                                            val ratio = if (dl.totalBytes > 0L) {
                                                (dl.progressBytes.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f)
                                            } else 0f
                                            LinearProgressIndicator(
                                                progress = { ratio },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        dl.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                                            Text(
                                                text = err,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error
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
    }

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Создать папку") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Название папки") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.createFolder(newFolderName)
                    newFolderName = ""
                    showNewFolderDialog = false
                }) {
                    Text("Создать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
