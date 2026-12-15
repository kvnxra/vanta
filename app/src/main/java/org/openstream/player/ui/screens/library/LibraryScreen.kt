package org.openstream.player.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.MediaType
import org.openstream.player.data.local.DownloadStatus
import org.openstream.player.data.local.FavoriteItemEntity
import org.openstream.player.data.local.OfflineDownloadEntity
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicFilterChip
import org.openstream.player.ui.components.CinematicStatePanel
import org.openstream.player.ui.components.MediaImage
import org.openstream.player.ui.components.PosterCard
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit,
    onOpenCatalog: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val spacing = LocalOpenStreamSpacing.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val semanticColors = LocalOpenStreamColors.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var isEditMode by remember { mutableStateOf(false) }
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
                        IconButton(onClick = { isEditMode = !isEditMode }) {
                            Icon(
                                imageVector = if (isEditMode) Icons.Outlined.Check else Icons.Outlined.Edit,
                                contentDescription = if (isEditMode) "Готово" else "Управление списком"
                            )
                        }
                        TextButton(onClick = viewModel::clearHistory) {
                            Text("Очистить")
                        }
                    } else if (selectedTab == 1) {
                        if (state.favorites.isNotEmpty()) {
                            IconButton(onClick = { isEditMode = !isEditMode }) {
                                Icon(
                                    imageVector = if (isEditMode) Icons.Outlined.Check else Icons.Outlined.Edit,
                                    contentDescription = if (isEditMode) "Готово" else "Управление коллекцией"
                                )
                            }
                        }
                        IconButton(onClick = { showNewFolderDialog = true }) {
                            Icon(Icons.Outlined.Add, contentDescription = "Новая папка")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        AdaptiveContentContainer(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = {
                            selectedTab = 0
                            isEditMode = false
                        },
                        text = { Text("История") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = {
                            selectedTab = 1
                            isEditMode = false
                        },
                        text = { Text("Коллекция") }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = {
                            selectedTab = 2
                            isEditMode = false
                        },
                        text = { Text("Загрузки (${state.downloads.size})") }
                    )
                }

                when (selectedTab) {
                    0 -> {
                        val shownHistory = remember(state.history, state.mediaFilter, state.sortMode) {
                            val filtered = state.history.filter {
                                LibraryViewModel.matchesMediaFilter(it.mediaType, state.mediaFilter)
                            }
                            when (state.sortMode) {
                                LibrarySortMode.RECENT -> filtered.sortedByDescending { it.watchedAt }
                                LibrarySortMode.TITLE -> filtered.sortedBy { it.title.lowercase() }
                                LibrarySortMode.RATING -> filtered.sortedByDescending { it.imdbRating ?: 0f }
                                LibrarySortMode.YEAR -> filtered.sortedByDescending { it.year ?: 0 }
                            }
                        }

                        if (state.history.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CinematicStatePanel(
                                    icon = Icons.Outlined.History,
                                    title = "История просмотров пуста",
                                    description = "Фильмы и сериалы, которые вы откроете в плеере, появятся здесь.",
                                    actionLabel = "Открыть каталог",
                                    onAction = onOpenCatalog
                                )
                            }
                        } else {
                            LibraryFilterAndSortBar(
                                mediaFilter = state.mediaFilter,
                                sortMode = state.sortMode,
                                onSelectMediaFilter = viewModel::selectMediaFilter,
                                onSelectSortMode = viewModel::selectSortMode,
                                modifier = Modifier.padding(
                                    horizontal = layoutMetrics.horizontalPadding,
                                    vertical = spacing.xs
                                )
                            )

                            if (shownHistory.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CinematicStatePanel(
                                        icon = Icons.Outlined.History,
                                        title = "Нет записей по фильтру",
                                        description = "Сбросьте фильтр типа, чтобы увидеть всю историю.",
                                        actionLabel = "Показать все",
                                        onAction = { viewModel.selectMediaFilter(LibraryMediaFilter.ALL) }
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(layoutMetrics.gridColumns),
                                    contentPadding = PaddingValues(
                                        horizontal = layoutMetrics.horizontalPadding,
                                        vertical = spacing.sm
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(shownHistory, key = { it.movieId }) { entry ->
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
                                            if (isEditMode) {
                                                OutlinedButton(
                                                    onClick = { viewModel.deleteHistoryItem(entry.movieId) },
                                                    shape = shapeTokens.control,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 44.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Delete,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Убрать")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            FlowRow(
                                modifier = Modifier.padding(
                                    horizontal = layoutMetrics.horizontalPadding,
                                    vertical = spacing.xs
                                ),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CinematicFilterChip(
                                    selected = state.selectedFolderId == null,
                                    onClick = { viewModel.selectFolder(null) },
                                    label = "Все (${state.favorites.size})"
                                )
                                state.folders.forEach { folder ->
                                    val count = state.favorites.count { it.folderId == folder.id }
                                    CinematicFilterChip(
                                        selected = state.selectedFolderId == folder.id,
                                        onClick = { viewModel.selectFolder(folder.id) },
                                        trailingIcon = if (folder.id != FavoriteItemEntity.DEFAULT_FOLDER_ID && isEditMode) {
                                            {
                                                IconButton(
                                                    onClick = { viewModel.deleteFolder(folder.id) },
                                                    modifier = Modifier.size(20.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.Delete,
                                                        contentDescription = "Удалить папку",
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                            }
                                        } else null,
                                        label = "${folder.name} ($count)"
                                    )
                                }
                            }

                            if (state.favorites.isNotEmpty()) {
                                LibraryFilterAndSortBar(
                                    mediaFilter = state.mediaFilter,
                                    sortMode = state.sortMode,
                                    onSelectMediaFilter = viewModel::selectMediaFilter,
                                    onSelectSortMode = viewModel::selectSortMode,
                                    modifier = Modifier.padding(
                                        horizontal = layoutMetrics.horizontalPadding,
                                        vertical = 2.dp
                                    )
                                )
                            }

                            val shown = remember(state.favorites, state.selectedFolderId, state.mediaFilter, state.sortMode) {
                                val fid = state.selectedFolderId
                                val byFolder = if (fid == null) state.favorites else state.favorites.filter { it.folderId == fid }
                                val byType = byFolder.filter {
                                    LibraryViewModel.matchesMediaFilter(it.mediaType, state.mediaFilter)
                                }
                                when (state.sortMode) {
                                    LibrarySortMode.RECENT -> byType.sortedByDescending { it.addedAt }
                                    LibrarySortMode.TITLE -> byType.sortedBy { it.title.lowercase() }
                                    LibrarySortMode.RATING -> byType.sortedByDescending { it.imdbRating ?: 0f }
                                    LibrarySortMode.YEAR -> byType.sortedByDescending { it.year ?: 0 }
                                }
                            }

                            if (state.favorites.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CinematicStatePanel(
                                        icon = Icons.Outlined.BookmarkBorder,
                                        title = "Коллекция пуста",
                                        description = "Добавляйте фильмы и сериалы в папки избранного с главного экрана или со страницы фильма.",
                                        actionLabel = "Открыть каталог",
                                        onAction = onOpenCatalog
                                    )
                                }
                            } else if (shown.isEmpty()) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CinematicStatePanel(
                                        icon = Icons.Outlined.BookmarkBorder,
                                        title = "В выбранном фильтре пока пусто",
                                        description = "Измените выбранную папку или фильтр типа."
                                    )
                                }
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(layoutMetrics.gridColumns),
                                    contentPadding = PaddingValues(
                                        horizontal = layoutMetrics.horizontalPadding,
                                        vertical = spacing.sm
                                    ),
                                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                    verticalArrangement = Arrangement.spacedBy(spacing.md),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(shown, key = { it.movieId }) { fav ->
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                            if (isEditMode) {
                                                OutlinedButton(
                                                    onClick = { viewModel.removeFavorite(fav.movieId) },
                                                    shape = shapeTokens.control,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 44.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Delete,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text("Удалить")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        val shownDownloads = remember(state.downloads, state.downloadFilter) {
                            state.downloads.filter {
                                LibraryViewModel.matchesDownloadFilter(it.status, state.downloadFilter)
                            }
                        }

                        if (state.downloads.isEmpty()) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (state.volumes.isNotEmpty()) {
                                    StorageVolumesLine(
                                        volumes = state.volumes,
                                        modifier = Modifier.padding(
                                            horizontal = layoutMetrics.horizontalPadding,
                                            vertical = spacing.sm
                                        )
                                    )
                                }
                                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    CinematicStatePanel(
                                        icon = Icons.Outlined.Download,
                                        title = "Загрузки отсутствуют",
                                        description = "Офлайн-копии фильмов, серий и торрентов появятся здесь после добавления в очередь.",
                                        actionLabel = "Открыть каталог",
                                        onAction = onOpenCatalog
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(
                                    horizontal = layoutMetrics.horizontalPadding,
                                    vertical = spacing.sm
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (state.volumes.isNotEmpty()) {
                                    item(key = "volumes") {
                                        StorageVolumesLine(volumes = state.volumes)
                                    }
                                }

                                item(key = "download_filters") {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(DownloadStatusFilter.entries, key = { it.name }) { df ->
                                            CinematicFilterChip(
                                                selected = state.downloadFilter == df,
                                                onClick = { viewModel.selectDownloadFilter(df) },
                                                label = df.label
                                            )
                                        }
                                    }
                                }

                                if (shownDownloads.isEmpty()) {
                                    item(key = "empty_filtered_downloads") {
                                        CinematicStatePanel(
                                            icon = Icons.Outlined.Download,
                                            title = "Нет загрузок с выбранным статусом",
                                            actionLabel = "Показать все",
                                            onAction = { viewModel.selectDownloadFilter(DownloadStatusFilter.ALL) }
                                        )
                                    }
                                } else {
                                    items(shownDownloads, key = { it.id }) { dl ->
                                        DownloadItemCard(
                                            dl = dl,
                                            onPlay = { viewModel.playOffline(dl) },
                                            onRetry = { viewModel.retryDownload(dl) },
                                            onDelete = { viewModel.deleteDownload(dl) }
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

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Создать папку") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Название папки") },
                    singleLine = true,
                    shape = shapeTokens.control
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
private fun LibraryFilterAndSortBar(
    mediaFilter: LibraryMediaFilter,
    sortMode: LibrarySortMode,
    onSelectMediaFilter: (LibraryMediaFilter) -> Unit,
    onSelectSortMode: (LibrarySortMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    var showSortMenu by remember { mutableStateOf(false) }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(LibraryMediaFilter.entries, key = { it.name }) { filter ->
            CinematicFilterChip(
                selected = mediaFilter == filter,
                onClick = { onSelectMediaFilter(filter) },
                label = filter.label
            )
        }
        item(key = "sort_dropdown") {
            Box {
                OutlinedButton(
                    onClick = { showSortMenu = true },
                    shape = shapeTokens.chip,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Text(
                        text = sortMode.label,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Icon(
                        imageVector = Icons.Outlined.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false }
                ) {
                    LibrarySortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = {
                                onSelectSortMode(mode)
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageVolumesLine(
    volumes: List<org.openstream.player.data.offline.StorageVolumeInfo>,
    modifier: Modifier = Modifier
) {
    val volSummary = volumes.joinToString(" · ") { v ->
        val gb = v.freeBytes / (1024.0 * 1024.0 * 1024.0)
        String.format(Locale.forLanguageTag("ru-RU"), "%s: %.1f ГБ свободно", v.label, gb)
    }
    Text(
        text = volSummary,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

@Composable
private fun DownloadItemCard(
    dl: OfflineDownloadEntity,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val semanticColors = LocalOpenStreamColors.current

    val statusText = when (dl.status) {
        DownloadStatus.QUEUED.name -> "В очереди"
        DownloadStatus.DOWNLOADING.name -> "Загрузка"
        DownloadStatus.PAUSED.name -> "Пауза"
        DownloadStatus.COMPLETED.name -> "Скачано"
        DownloadStatus.FAILED.name -> "Ошибка"
        else -> dl.status
    }
    val statusColor = when (dl.status) {
        DownloadStatus.COMPLETED.name -> semanticColors.success
        DownloadStatus.FAILED.name -> MaterialTheme.colorScheme.error
        DownloadStatus.DOWNLOADING.name -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val bytesLine = buildDownloadBytesText(dl)
    val metaLine = buildList {
        if (dl.season > 0 && dl.episode > 0) add("С${dl.season}:Э${dl.episode}")
        if (dl.voiceLabel.isNotBlank()) add(dl.voiceLabel)
        if (bytesLine.isNotBlank()) add(bytesLine)
    }.joinToString(" · ")

    Surface(
        shape = shapeTokens.card,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MediaImage(
                    url = dl.localPosterPath ?: dl.posterUrl,
                    contentDescription = dl.title,
                    contentScale = ContentScale.Crop,
                    placeholderIcon = Icons.Outlined.Movie,
                    placeholderIconSize = 24.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .width(52.dp)
                        .aspectRatio(2f / 3f)
                        .clip(shapeTokens.badge)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = dl.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor
                    )
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (dl.status == DownloadStatus.COMPLETED.name && !dl.localMediaPath.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = onPlay,
                            shape = shapeTokens.control,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) {
                            Icon(
                                Icons.Outlined.PlayArrow,
                                contentDescription = "Смотреть офлайн",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else if (dl.status == DownloadStatus.FAILED.name) {
                        IconButton(onClick = onRetry) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Повторить")
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = "Удалить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (dl.status == DownloadStatus.DOWNLOADING.name || dl.status == DownloadStatus.QUEUED.name) {
                val ratio = if (dl.totalBytes > 0L) {
                    (dl.progressBytes.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else 0f
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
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

private fun buildDownloadBytesText(dl: OfflineDownloadEntity): String {
    if (dl.totalBytes <= 0L && dl.progressBytes <= 0L) return ""
    fun fmt(bytes: Long): String {
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) String.format(Locale.forLanguageTag("ru-RU"), "%.2f ГБ", gb)
        else String.format(Locale.forLanguageTag("ru-RU"), "%.0f МБ", bytes / (1024.0 * 1024.0))
    }
    return when {
        dl.status == DownloadStatus.COMPLETED.name && dl.totalBytes > 0L -> fmt(dl.totalBytes)
        dl.totalBytes > 0L -> {
            val pct = ((dl.progressBytes * 100L) / dl.totalBytes).coerceIn(0L, 100L)
            "${fmt(dl.progressBytes)} / ${fmt(dl.totalBytes)} ($pct%)"
        }
        dl.progressBytes > 0L -> fmt(dl.progressBytes)
        else -> ""
    }
}
