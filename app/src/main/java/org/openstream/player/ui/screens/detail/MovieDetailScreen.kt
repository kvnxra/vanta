package org.openstream.player.ui.screens.detail

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Theaters
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.EpisodeList
import org.openstream.player.ui.components.PosterCard
import org.openstream.player.ui.components.SourcePickerSheet
import org.openstream.player.ui.components.SourceSelector
import org.openstream.player.ui.components.TorrentList

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MovieDetailScreen(
    viewModel: MovieDetailViewModel,
    onBack: () -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit,
    onOpenSourceInspector: (movieId: String, mediaType: String, title: String?) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val semanticColors = LocalOpenStreamColors.current

    var showFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    val isSeries = state.sources.isSeries || state.sources.seasons.isNotEmpty()
    var selectedTab by remember(isSeries) { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is MovieDetailEffect.OpenPerson -> onOpenPerson(effect.personId)
                is MovieDetailEffect.OpenMovie -> onOpenMovie(effect.movieId, effect.mediaType)
                is MovieDetailEffect.OpenTrailer -> {
                    val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:${effect.youtubeKey}"))
                    val webIntent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://www.youtube.com/watch?v=${effect.youtubeKey}")
                    )
                    runCatching { context.startActivity(appIntent) }
                        .onFailure { runCatching { context.startActivity(webIntent) } }
                }
                is MovieDetailEffect.LaunchInternalPlayer -> {
                    context.startActivity(PlayerActivity.createIntent(context, effect.request))
                }
                is MovieDetailEffect.LaunchExternalPlayer -> {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(Uri.parse(effect.url), "video/*")
                        putExtra("title", effect.title)
                        if (effect.headers.isNotEmpty()) {
                            putExtra("headers", effect.headers.flatMap { listOf(it.key, it.value) }.toTypedArray())
                        }
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, "Открыть в плеере")) }
                        .onFailure {
                            Toast.makeText(context, "Внешний видеоплеер не найден", Toast.LENGTH_SHORT).show()
                        }
                }
                is MovieDetailEffect.Toast -> {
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
                    Text(
                        text = state.movie?.title.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    IconButton(
                        onClick = {
                            val movie = state.movie
                            onOpenSourceInspector(
                                movie?.id.orEmpty(),
                                movie?.mediaType?.apiValue ?: "movie",
                                movie?.title
                            )
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Инспектор источников",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showFolderDialog = true }) {
                        Icon(
                            imageVector = if (state.isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = "В избранное",
                            tint = if (state.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            state.movie == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(state.errorMessage ?: "Фильм не найден")
                    Button(onClick = viewModel::loadAll, modifier = Modifier.padding(top = 12.dp)) {
                        Text("Повторить")
                    }
                }
            }

            else -> {
                val movie = state.movie!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (state.isResolvingStream) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    // Hero Banner + Poster
                    Box(modifier = Modifier.fillMaxWidth()) {
                        val backdrop = movie.backdropUrl ?: movie.posterUrl
                        if (backdrop != null) {
                            AsyncImage(
                                model = backdrop,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color(0x44000000),
                                        1f to MaterialTheme.colorScheme.background
                                    )
                                )
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .align(Alignment.BottomStart),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            AsyncImage(
                                model = movie.posterUrl,
                                contentDescription = movie.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(108.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = movie.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                movie.originalTitle?.takeIf { it != movie.title }?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    movie.imdbRating?.let {
                                        RatingPill("IMDb", it, semanticColors.ratingGold)
                                    }
                                    movie.tmdbRating?.let {
                                        RatingPill("TMDB", it, MaterialTheme.colorScheme.primary)
                                    }
                                    movie.kpRating?.let {
                                        RatingPill("КП", it, semanticColors.warning)
                                    }
                                    movie.ageRating?.takeIf { it > 0 }?.let { age ->
                                        Surface(
                                            shape = MaterialTheme.shapes.extraSmall,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Text(
                                                text = "${age}+",
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Metadata & Quick Actions
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val subLine = buildList {
                            movie.year?.let { add(it.toString()) }
                            movie.runtimeMinutes?.takeIf { it > 0 }?.let { add("$it мин") }
                            if (movie.countries.isNotEmpty()) add(movie.countries.joinToString(", "))
                            if (movie.genres.isNotEmpty()) add(movie.genres.joinToString(", "))
                        }.joinToString(" • ")

                        if (subLine.isNotBlank()) {
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val hasAnyPlayableSource = state.sources.voices.isNotEmpty() ||
                                state.sources.seasons.any { s -> s.episodes.any { it.voices.isNotEmpty() } }
                            if (hasAnyPlayableSource) {
                                Button(onClick = viewModel::openMovieSourcePicker) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Смотреть")
                                }
                            }
                            if (!movie.trailerKey.isNullOrBlank()) {
                                OutlinedButton(onClick = viewModel::openTrailer) {
                                    Icon(Icons.Rounded.Theaters, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Трейлер")
                                }
                            }
                            OutlinedButton(onClick = viewModel::downloadPrimaryOffline) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Скачать")
                            }
                            OutlinedButton(onClick = { showFolderDialog = true }) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (state.isFavorite) "В папке" else "Избранное")
                            }
                        }

                        movie.overview?.takeIf { it.isNotBlank() }?.let { desc ->
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Sources / Episodes / Torrents Tabs
                    val hasEpisodeVoices = state.sources.seasons.any { s -> s.episodes.any { it.voices.isNotEmpty() } }
                    val hideRootVoicesTab = isSeries && state.sources.voices.isEmpty() && hasEpisodeVoices
                    val tabs = buildList {
                        if (isSeries) add("Серии (${state.sources.seasons.sumOf { it.episodes.size }})")
                        if (!hideRootVoicesTab) add("Озвучки (${state.sources.voices.size})")
                        add("Торренты (${state.torrents.size})")
                    }
                    val safeTabIdx = selectedTab.coerceIn(0, tabs.lastIndex)
                    val currentLabel = tabs[safeTabIdx]

                    LaunchedEffect(currentLabel) {
                        if (currentLabel.startsWith("Торренты")) {
                            viewModel.onTorrentsTabOpened()
                        }
                    }

                    PrimaryScrollableTabRow(
                        selectedTabIndex = safeTabIdx,
                        containerColor = MaterialTheme.colorScheme.background,
                        edgePadding = 16.dp
                    ) {
                        tabs.forEachIndexed { idx, title ->
                            Tab(
                                selected = safeTabIdx == idx,
                                onClick = { selectedTab = idx },
                                text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }

                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        when {
                            currentLabel.startsWith("Серии") -> {
                                EpisodeList(
                                    seasons = state.sources.seasons,
                                    selectedSeason = state.selectedSeason,
                                    watchedKeys = state.watchedEpisodeKeys,
                                    episodeProgressRatios = state.episodeProgressRatios,
                                    onSelectSeason = viewModel::selectSeason,
                                    onPlayEpisode = viewModel::openEpisodeSourcePicker,
                                    onContinueEpisode = viewModel::continueEpisode,
                                    onDownloadEpisode = viewModel::downloadEpisode
                                )
                            }
                            currentLabel.startsWith("Озвучки") -> {
                                SourceSelector(
                                    voices = state.sources.voices,
                                    hasTorrents = state.torrents.isNotEmpty(),
                                    errorNotice = state.streamErrorNotice,
                                    selectedQuality = state.preferredQuality,
                                    lastPlayedVoiceKey = state.lastRootVoiceKey,
                                    onSelectQuality = viewModel::selectPreferredQuality,
                                    onPlayVoice = { voice -> viewModel.playVoice(voice) },
                                    onDownloadVoice = { voice -> viewModel.downloadVoice(voice) },
                                    onRetryWithNewSessionId = viewModel::retryWithNewDeviceId,
                                    onSwitchToTorrents = {
                                        val torrIdx = tabs.indexOfFirst { it.startsWith("Торренты") }
                                        if (torrIdx >= 0) selectedTab = torrIdx
                                    }
                                )
                            }
                            else -> {
                                TorrentList(
                                    torrents = state.torrents,
                                    hideScreenOnly = state.hideScreenOnly,
                                    onToggleHideScreenOnly = viewModel::toggleHideScreenOnly,
                                    onPlayTorrent = viewModel::playTorrent,
                                    onDownloadTorrent = viewModel::downloadTorrent,
                                    searchQuery = state.torrentSearchQuery,
                                    onSearchQueryChange = viewModel::onTorrentSearchQueryChange,
                                    onSearchSubmit = { q -> viewModel.searchTorrents(q) },
                                    isSearching = state.isSearchingTorrents,
                                    launchedTorrentKeys = state.launchedTorrentKeys,
                                    lastTorrentKey = state.lastTorrentKey,
                                    torrServerWarning = state.torrServerWarning
                                )
                            }
                        }
                    }

                    // Cast & Crew
                    val people = (movie.directors + movie.cast).distinctBy { it.id }
                    if (people.isNotEmpty()) {
                        Text(
                            text = "В ролях и создатели",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(people, key = { it.id }) { person ->
                                Column(
                                    modifier = Modifier
                                        .width(86.dp)
                                        .clickable { viewModel.openPerson(person.id) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(68.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (person.photoUrl != null) {
                                            AsyncImage(
                                                model = person.photoUrl,
                                                contentDescription = person.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(Icons.Rounded.Person, contentDescription = null)
                                        }
                                    }
                                    Text(
                                        text = person.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Similar
                    if (movie.similar.isNotEmpty()) {
                        Text(
                            text = "Похожие",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(movie.similar, key = { it.id }) { sim ->
                                Box(modifier = Modifier.width(128.dp)) {
                                    PosterCard(
                                        item = sim,
                                        onClick = { viewModel.openSimilar(sim.id, sim.mediaType.apiValue) }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }

    if (showFolderDialog) {
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            title = { Text("Сохранить в папку избранного") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.folders.forEach { folder ->
                        val selected = state.isFavorite && state.favoriteFolderId == folder.id
                        AssistChip(
                            onClick = {
                                viewModel.toggleFavorite(folder.id)
                                showFolderDialog = false
                            },
                            label = {
                                Text(if (selected) "${folder.name} (удалить)" else folder.name)
                            }
                        )
                    }
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it },
                        label = { Text("Новая папка") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newFolderName.isNotBlank()) {
                            viewModel.createFavoriteFolderAndSave(newFolderName)
                            newFolderName = ""
                        }
                        showFolderDialog = false
                    }
                ) {
                    Text("Создать и добавить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFolderDialog = false }) {
                    Text("Закрыть")
                }
            }
        )
    }

    state.activeSourcePicker?.let { picker ->
        val pickerTabLabels = buildList {
            if (isSeries) add("Серии")
            if (!(isSeries && state.sources.voices.isEmpty())) add("Озвучки")
            add("Торренты")
        }
        SourcePickerSheet(
            headerTitle = picker.headerTitle,
            subtitle = picker.subtitle,
            voices = picker.voices,
            selectedQuality = state.preferredQuality,
            lastPlayedVoiceKey = picker.lastPlayedVoiceKey,
            hasTorrents = state.torrents.isNotEmpty(),
            errorNotice = state.streamErrorNotice,
            onSelectQuality = viewModel::selectPreferredQuality,
            onPlayVoice = { voice, quality -> viewModel.playVoice(voice, quality) },
            onDownloadVoice = { voice, quality -> viewModel.downloadVoice(voice, quality) },
            onRetryWithNewSessionId = viewModel::retryWithNewDeviceId,
            onSwitchToTorrents = {
                val torrIdx = pickerTabLabels.indexOfLast { it == "Торренты" }
                if (torrIdx >= 0) selectedTab = torrIdx
            },
            onDismiss = viewModel::dismissSourcePicker
        )
    }
}

@Composable
private fun RatingPill(label: String, value: Float, color: Color) {
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(Icons.Rounded.Star, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
            Text(
                text = "$label ${String.format("%.1f", value)}",
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
