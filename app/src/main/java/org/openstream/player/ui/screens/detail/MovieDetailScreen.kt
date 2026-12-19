package org.openstream.player.ui.screens.detail

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalReducedMotion
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.core.model.PersonCreditBrief
import org.openstream.player.core.model.StreamVoiceGrouping
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicSectionHeader
import org.openstream.player.ui.components.CinematicStatePanel
import org.openstream.player.ui.components.MediaImage
import org.openstream.player.ui.components.PosterCard
import org.openstream.player.ui.components.SourcePickerSheet
import org.openstream.player.ui.components.episodeListItems
import org.openstream.player.ui.components.safeStartActivity
import org.openstream.player.ui.components.sourceSelectorItems
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MovieDetailScreen(
    viewModel: MovieDetailViewModel,
    onBack: () -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit,
    onOpenTorrents: () -> Unit,
    onOpenSourceInspector: (movieId: String, mediaType: String, title: String?) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val spacing = LocalOpenStreamSpacing.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val reducedMotion = LocalReducedMotion.current

    var showFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var isOverviewExpanded by remember { mutableStateOf(false) }
    var canExpandOverview by remember { mutableStateOf(false) }

    val isSeries = state.sources.isSeries || state.sources.seasons.isNotEmpty()
    var selectedTab by remember(isSeries) { mutableIntStateOf(0) }

    val groupedRootVoices = remember(state.sources.voices) {
        StreamVoiceGrouping.groupVoices(state.sources.voices).toList()
    }
    var localVoiceQuality by remember(state.preferredQuality) {
        mutableStateOf(state.preferredQuality.ifBlank { "Все" })
    }
    val voiceProviders = remember(groupedRootVoices) {
        (listOf("Все") + groupedRootVoices.map { it.provider }.distinct()).toList()
    }
    var selectedVoiceProvider by remember(voiceProviders) { mutableStateOf("Все") }
    val filteredRootVoices = remember(groupedRootVoices, selectedVoiceProvider, localVoiceQuality) {
        groupedRootVoices.filter { voice ->
            val providerMatches = selectedVoiceProvider == "Все" || voice.provider == selectedVoiceProvider
            val qualityMatches = localVoiceQuality == "Все" || StreamVoiceGrouping.supportsQuality(voice, localVoiceQuality)
            providerMatches && qualityMatches
        }.toList()
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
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
                        if (!runCatching { context.startActivity(appIntent); true }.getOrDefault(false)) {
                            context.safeStartActivity(webIntent, "Не найдено приложение для открытия трейлера")
                        }
                    }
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
                    is MovieDetailEffect.OpenTorrentFiles -> Unit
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
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Назад")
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
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "Инспектор источников",
                            tint = MaterialTheme.colorScheme.onSurface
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
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            state.movie == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CinematicStatePanel(
                        icon = Icons.Outlined.WarningAmber,
                        title = "Не удалось открыть карточку",
                        description = state.errorMessage ?: "Фильм или сериал не найден.",
                        actionLabel = "Повторить",
                        onAction = viewModel::loadAll,
                        isError = true
                    )
                }
            }

            else -> {
                val movie = state.movie!!
                val hasEpisodeVoices = remember(state.sources.seasons) {
                    state.sources.seasons.any { s -> s.episodes.any { it.voices.isNotEmpty() } }
                }
                val hasAnyPlayableSource = state.sources.voices.isNotEmpty() || hasEpisodeVoices
                val totalEpisodes = remember(state.sources.seasons) {
                    state.sources.seasons.sumOf { it.episodes.size }
                }
                val hideRootVoicesTab = isSeries && state.sources.voices.isEmpty() && hasEpisodeVoices
                val tabs = remember(isSeries, totalEpisodes, hideRootVoicesTab, state.sources.voices.size) {
                    buildList {
                        if (isSeries && totalEpisodes > 0) add("Серии ($totalEpisodes)")
                        if (!hideRootVoicesTab && state.sources.voices.isNotEmpty()) add("Озвучки (${state.sources.voices.size})")
                    }.toList()
                }
                val safeTabIdx = if (tabs.isEmpty()) 0 else selectedTab.coerceIn(0, tabs.lastIndex)
                val currentLabel = tabs.getOrNull(safeTabIdx)
                val similarCardWidth = if (layoutMetrics.isCompact) 136.dp else 152.dp
                val hasTorrentResume = !state.lastTorrentKey.isNullOrBlank()

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (state.isResolvingStream) {
                        item(key = "resolving_indicator", contentType = "progress") {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainer
                            )
                        }
                    }

                    // Hero artwork + Header
                    item(key = "detail_hero", contentType = "hero") {
                        Box(modifier = Modifier.padding(bottom = spacing.lg)) {
                            DetailHeroSection(
                                movie = movie,
                                isWide = layoutMetrics.isMediumOrWider,
                                hasAnyPlayableSource = hasAnyPlayableSource,
                                torrentsCount = state.torrents.size,
                                hasTorrentResume = hasTorrentResume,
                                lastTorrentResumeLabel = state.lastTorrentResumeLabel,
                                isFavorite = state.isFavorite,
                                onPlay = viewModel::openMovieSourcePicker,
                                onOpenTorrents = onOpenTorrents,
                                onTrailer = viewModel::openTrailer,
                                onOpenFolders = { showFolderDialog = true },
                                onShare = {
                                    val shareText = buildString {
                                        append(movie.title)
                                        movie.year?.takeIf { it > 0 }?.let { append(" ($it)") }
                                        movie.imdbId?.takeIf { it.isNotBlank() }?.let {
                                            append("\nhttps://www.imdb.com/title/$it/")
                                        }
                                    }
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.safeStartActivity(
                                        Intent.createChooser(shareIntent, "Поделиться"),
                                        "Не удалось открыть меню отправки"
                                    )
                                }
                            )
                        }
                    }

                    // Overview (expandable)
                    movie.overview?.trim()?.takeIf { it.isNotEmpty() }?.let { desc ->
                        item(key = "detail_overview", contentType = "overview") {
                            AdaptiveContentContainer(
                                modifier = Modifier.padding(bottom = spacing.lg)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = layoutMetrics.horizontalPadding)
                                        .then(
                                            if (reducedMotion) Modifier
                                            else Modifier.animateContentSize(
                                                animationSpec = CinematicMotion.spec(CinematicMotion.STANDARD_MS, false)
                                            )
                                        ),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = if (isOverviewExpanded) Int.MAX_VALUE else 4,
                                        overflow = TextOverflow.Ellipsis,
                                        onTextLayout = { res ->
                                            if (!isOverviewExpanded) {
                                                canExpandOverview = res.hasVisualOverflow
                                            }
                                        }
                                    )
                                    if (canExpandOverview || isOverviewExpanded) {
                                        TextButton(
                                            onClick = { isOverviewExpanded = !isOverviewExpanded },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                            modifier = Modifier.heightIn(min = 44.dp)
                                        ) {
                                            Text(
                                                text = if (isOverviewExpanded) "Свернуть" else "Подробнее",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(
                                                imageVector = if (isOverviewExpanded) {
                                                    Icons.Outlined.ExpandLess
                                                } else {
                                                    Icons.Outlined.ExpandMore
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Sources / Episodes Tabs (torrents moved to TorrentsScreen)
                    if (tabs.isNotEmpty() && currentLabel != null) {
                        if (tabs.size > 1) {
                            item(key = "detail_tabs", contentType = "tabs") {
                                AdaptiveContentContainer(
                                    modifier = Modifier.padding(bottom = spacing.md)
                                ) {
                                    PrimaryScrollableTabRow(
                                        selectedTabIndex = safeTabIdx,
                                        containerColor = MaterialTheme.colorScheme.background,
                                        edgePadding = layoutMetrics.horizontalPadding
                                    ) {
                                        tabs.forEachIndexed { idx, title ->
                                            Tab(
                                                selected = safeTabIdx == idx,
                                                onClick = { selectedTab = idx },
                                                text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        val tabItemModifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layoutMetrics.horizontalPadding)

                        when {
                            currentLabel.startsWith("Серии") -> {
                                episodeListItems(
                                    seasons = state.sources.seasons,
                                    selectedSeason = state.selectedSeason,
                                    watchedKeys = state.watchedEpisodeKeys,
                                    episodeProgressRatios = state.episodeProgressRatios,
                                    onSelectSeason = viewModel::selectSeason,
                                    onPlayEpisode = viewModel::openEpisodeSourcePicker,
                                    onContinueEpisode = viewModel::continueEpisode,
                                    onDownloadEpisode = viewModel::downloadEpisode,
                                    itemModifier = tabItemModifier
                                )
                            }
                            currentLabel.startsWith("Озвучки") -> {
                                sourceSelectorItems(
                                    groupedVoices = groupedRootVoices,
                                    providers = voiceProviders,
                                    filteredVoices = filteredRootVoices,
                                    selectedProvider = selectedVoiceProvider,
                                    localQuality = localVoiceQuality,
                                    hasTorrents = state.torrents.isNotEmpty(),
                                    errorNotice = state.streamErrorNotice,
                                    lastPlayedVoiceKey = state.lastRootVoiceKey,
                                    onSelectQuality = { q ->
                                        localVoiceQuality = q
                                        viewModel.selectPreferredQuality(if (q == "Все") "" else q)
                                    },
                                    onSelectProvider = { selectedVoiceProvider = it },
                                    onPlayVoice = { voice -> viewModel.playVoice(voice) },
                                    onDownloadVoice = { voice -> viewModel.downloadVoice(voice) },
                                    onRetryWithNewSessionId = viewModel::retryWithNewDeviceId,
                                    onSwitchToTorrents = onOpenTorrents,
                                    itemModifier = tabItemModifier
                                )
                            }
                        }
                    }

                    // Cast & Crew
                    if (state.people.isNotEmpty()) {
                        item(key = "cast_section", contentType = "cast_rail") {
                            AdaptiveContentContainer(
                                modifier = Modifier.padding(top = spacing.sm, bottom = spacing.lg)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                                    CinematicSectionHeader(
                                        title = "В ролях и создатели",
                                        modifier = Modifier.padding(horizontal = layoutMetrics.horizontalPadding)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = layoutMetrics.horizontalPadding),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        items(
                                            items = state.people,
                                            key = { it.id },
                                            contentType = { "person_card" }
                                        ) { person ->
                                            PersonCreditItem(
                                                person = person,
                                                onClick = { viewModel.openPerson(person.id) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Recommendations / Similar
                    if (movie.similar.isNotEmpty()) {
                        item(key = "similar_section", contentType = "similar_rail") {
                            AdaptiveContentContainer(
                                modifier = Modifier.padding(bottom = spacing.lg)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                                    CinematicSectionHeader(
                                        title = "Рекомендации",
                                        modifier = Modifier.padding(horizontal = layoutMetrics.horizontalPadding)
                                    )
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = layoutMetrics.horizontalPadding),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                                    ) {
                                        items(
                                            items = movie.similar,
                                            key = { "${it.mediaType.apiValue}_${it.id}" },
                                            contentType = { "poster_card" }
                                        ) { sim ->
                                            PosterCard(
                                                item = sim,
                                                posterWidth = similarCardWidth,
                                                onClick = { viewModel.openSimilar(sim.id, sim.mediaType.apiValue) },
                                                modifier = Modifier.width(similarCardWidth)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "bottom_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(spacing.lg))
                    }
                }
            }
        }
    }

    if (showFolderDialog) {
        AlertDialog(
            onDismissRequest = { showFolderDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Сохранить в коллекцию") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        state.folders.forEach { folder ->
                            val selected = state.isFavorite && state.favoriteFolderId == folder.id
                            AssistChip(
                                onClick = {
                                    viewModel.toggleFavorite(folder.id)
                                    showFolderDialog = false
                                },
                                shape = shapeTokens.chip,
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = {
                                    Text(if (selected) "${folder.name} (убрать)" else folder.name)
                                }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it },
                        label = { Text("Новая папка") },
                        singleLine = true,
                        shape = shapeTokens.control,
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
            onSwitchToTorrents = onOpenTorrents,
            onDismiss = viewModel::dismissSourcePicker
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailHeroSection(
    movie: MovieDetails,
    isWide: Boolean,
    hasAnyPlayableSource: Boolean,
    torrentsCount: Int,
    hasTorrentResume: Boolean,
    lastTorrentResumeLabel: String?,
    isFavorite: Boolean,
    onPlay: () -> Unit,
    onOpenTorrents: () -> Unit,
    onTrailer: () -> Unit,
    onOpenFolders: () -> Unit,
    onShare: () -> Unit
) {
    val semanticColors = LocalOpenStreamColors.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val spacing = LocalOpenStreamSpacing.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val bgColor = MaterialTheme.colorScheme.background
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val heroHeight = if (isWide) 320.dp else 250.dp
    val posterWidth = if (isWide) 156.dp else 116.dp
    val posterHeight = posterWidth / spacing.posterAspectRatio
    val backdrop = movie.backdropUrl ?: movie.posterUrl

    val subLine = remember(movie.year, movie.runtimeMinutes, movie.countries, movie.genres) {
        buildList {
            movie.year?.takeIf { it > 0 }?.let { add(it.toString()) }
            movie.runtimeMinutes?.takeIf { it > 0 }?.let { add("$it мин") }
            if (movie.countries.isNotEmpty()) add(movie.countries.joinToString(", "))
            if (movie.genres.isNotEmpty()) add(movie.genres.joinToString(" · "))
        }.joinToString(" · ")
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        // Wide background artwork blending smoothly into #111219
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight)
        ) {
            MediaImage(
                url = backdrop,
                contentDescription = null,
                targetWidth = screenWidth,
                targetHeight = heroHeight,
                contentScale = ContentScale.Crop,
                placeholderIcon = Icons.Outlined.Movie,
                placeholderIconSize = 48.dp,
                containerColor = MaterialTheme.colorScheme.surface,
                crossfadeEnabled = true,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to bgColor.copy(alpha = 0.22f),
                            0.55f to bgColor.copy(alpha = 0.72f),
                            1f to bgColor
                        )
                    )
            )
        }

        AdaptiveContentContainer(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (isWide) 110.dp else 108.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = layoutMetrics.horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    MediaImage(
                        url = movie.posterUrl,
                        contentDescription = movie.title,
                        targetWidth = posterWidth,
                        targetHeight = posterHeight,
                        contentScale = ContentScale.Crop,
                        placeholderIcon = Icons.Outlined.Movie,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        crossfadeEnabled = false,
                        modifier = Modifier
                            .width(posterWidth)
                            .aspectRatio(spacing.posterAspectRatio)
                            .clip(shapeTokens.poster)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = movie.title,
                            style = if (isWide) {
                                MaterialTheme.typography.displaySmall
                            } else {
                                MaterialTheme.typography.headlineMedium
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        movie.originalTitle?.takeIf { it.isNotBlank() && it != movie.title }?.let { orig ->
                            Text(
                                text = orig,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            movie.imdbRating?.takeIf { it > 0f }?.let {
                                RatingPill("IMDb", it, semanticColors.ratingAccent)
                            }
                            movie.tmdbRating?.takeIf { it > 0f }?.let {
                                RatingPill("TMDB", it, MaterialTheme.colorScheme.secondary)
                            }
                            movie.kpRating?.takeIf { it > 0f }?.let {
                                RatingPill("КП", it, MaterialTheme.colorScheme.tertiary)
                            }
                            movie.ageRating?.takeIf { it > 0 }?.let { age ->
                                Surface(
                                    shape = shapeTokens.badge,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = "${age}+",
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                if (subLine.isNotBlank()) {
                    Text(
                        text = subLine,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Two primary actions + compact icon row
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasAnyPlayableSource) {
                            Button(
                                onClick = onPlay,
                                shape = shapeTokens.control,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Смотреть",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = onOpenTorrents,
                            shape = shapeTokens.control,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CloudDownload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(horizontalAlignment = Alignment.Start) {
                                val title = when {
                                    hasTorrentResume -> "Продолжить торрент"
                                    torrentsCount > 0 -> "Торренты ($torrentsCount)"
                                    else -> "Торренты"
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hasTorrentResume && !lastTorrentResumeLabel.isNullOrBlank()) {
                                    Text(
                                        text = lastTorrentResumeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!movie.trailerKey.isNullOrBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                IconButton(
                                    onClick = onTrailer,
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Theaters,
                                        contentDescription = "Трейлер",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            IconButton(
                                onClick = onOpenFolders,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = if (isFavorite) "В избранном" else "В избранное",
                                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            IconButton(
                                onClick = onShare,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = "Поделиться",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonCreditItem(
    person: PersonCreditBrief,
    onClick: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val roleLine = person.character?.takeIf { it.isNotBlank() }
        ?: person.role?.takeIf { it.isNotBlank() }

    Column(
        modifier = Modifier
            .width(92.dp)
            .clip(shapeTokens.control)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MediaImage(
            url = person.photoUrl,
            contentDescription = person.name,
            targetWidth = 68.dp,
            targetHeight = 68.dp,
            contentScale = ContentScale.Crop,
            placeholderIcon = Icons.Outlined.Person,
            placeholderIconSize = 28.dp,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            crossfadeEnabled = false,
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
        )
        Text(
            text = person.name,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!roleLine.isNullOrBlank()) {
            Text(
                text = roleLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RatingPill(label: String, value: Float, color: Color) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Surface(
        shape = shapeTokens.badge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Star,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "$label ${String.format(Locale.US, "%.1f", value)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
