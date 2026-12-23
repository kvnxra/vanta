package org.openstream.player.ui.screens.catalog

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.R
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalOpenStreamColors
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalReducedMotion
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.CatalogItem
import org.openstream.player.core.model.MediaType
import org.openstream.player.core.model.MovieDetails
import org.openstream.player.data.local.HomeSectionId
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicFilterChip
import org.openstream.player.ui.components.CinematicSectionHeader
import org.openstream.player.ui.components.CinematicStatePanel
import org.openstream.player.ui.components.FilterSheet
import org.openstream.player.ui.components.MediaImage
import org.openstream.player.ui.components.PosterCard
import org.openstream.player.ui.components.rememberGridPosterWidth
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CatalogScreen(
    viewModel: CatalogViewModel,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    onOpenHomeSettings: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showFilterSheet by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val spacing = LocalOpenStreamSpacing.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val reducedMotion = LocalReducedMotion.current
    val gridPosterWidth = rememberGridPosterWidth()

    val hasActiveFilter = remember(state.filter) {
        state.filter.sort != CatalogFilter.DEFAULT_SORT ||
            state.filter.yearFrom != null ||
            state.filter.yearTo != null ||
            state.filter.ratingFrom != null ||
            state.filter.ratingTo != null ||
            state.filter.countries.isNotEmpty() ||
            state.filter.genreIds.isNotEmpty()
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is CatalogEffect.OpenMovie -> onOpenMovie(effect.movieId, effect.mediaType)
            }
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 8
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) viewModel.loadNextPage()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_vanta_mark),
                            contentDescription = "Vanta",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "Vanta",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Поиск"
                        )
                    }
                    IconButton(onClick = { showFilterSheet = true }) {
                        Icon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = "Фильтры",
                            tint = if (hasActiveFilter) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            }
                        )
                    }
                    IconButton(onClick = onOpenHomeSettings) {
                        Icon(
                            imageVector = Icons.Outlined.DashboardCustomize,
                            contentDescription = "Настройка Главной"
                        )
                    }
                    IconButton(onClick = onOpenLibrary) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkBorder,
                            contentDescription = "Библиотека"
                        )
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
            AdaptiveContentContainer {
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = layoutMetrics.horizontalPadding,
                        vertical = 4.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.isEditorialOverview) {
                        items(
                            items = HomeQuickFilter.entries,
                            key = { "qf_${it.name}" },
                            contentType = { "quick_filter_chip" }
                        ) { qf ->
                            CinematicFilterChip(
                                selected = state.quickFilter == qf,
                                onClick = { viewModel.selectQuickFilter(qf) },
                                label = qf.label
                            )
                        }
                    } else {
                        item(key = "overview_back", contentType = "section_chip") {
                            CinematicFilterChip(
                                selected = false,
                                onClick = { viewModel.selectOverview() },
                                label = "Главная"
                            )
                        }
                        items(
                            items = state.sections,
                            key = { it.id },
                            contentType = { "section_chip" }
                        ) { section ->
                            CinematicFilterChip(
                                selected = section.id == state.selectedSectionId,
                                onClick = { viewModel.selectSection(section.id) },
                                label = section.title
                            )
                        }
                    }
                }
            }

            if (state.isLoading && (state.items.isNotEmpty() || state.sectionRails.isNotEmpty())) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainer
                )
            }

            if (!state.isEditorialOverview && hasActiveFilter) {
                AdaptiveContentContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layoutMetrics.horizontalPadding, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Активны фильтры каталога",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = viewModel::resetFilters) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Сбросить")
                        }
                    }
                }
            }

            if (state.errorMessage != null && (state.items.isNotEmpty() || state.sectionRails.isNotEmpty())) {
                AdaptiveContentContainer {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layoutMetrics.horizontalPadding, vertical = 4.dp),
                        shape = shapeTokens.card,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.errorMessage ?: "Ошибка обновления каталога",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.loadInitial() }) {
                                Text("Повторить")
                            }
                        }
                    }
                }
            }

            val hasVisibleContinue = state.showContinueWatching && state.continueWatching.isNotEmpty()
            val isActiveModeLoading = state.isLoading && (
                (state.isEditorialOverview && state.sectionRails.isEmpty() && !hasVisibleContinue) ||
                    (!state.isEditorialOverview && state.items.isEmpty())
                )
            val isActiveModeError = state.errorMessage != null && (
                (state.isEditorialOverview && state.sectionRails.isEmpty() && !hasVisibleContinue) ||
                    (!state.isEditorialOverview && state.items.isEmpty())
                )
            val contentModeKey = when {
                isActiveModeLoading -> "loading"
                isActiveModeError -> "error"
                state.isEditorialOverview -> "overview"
                else -> "grid_${state.selectedSectionId}"
            }

            AnimatedContent(
                targetState = contentModeKey,
                transitionSpec = {
                    fadeIn(CinematicMotion.spec(CinematicMotion.STANDARD_MS, reducedMotion)) togetherWith
                        fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion))
                },
                label = "catalog_content_state",
                modifier = Modifier.weight(1f)
            ) { mode ->
                when {
                    mode == "loading" -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularWavyProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    amplitude = if (reducedMotion) 0f else 1f
                                )
                                Text(
                                    text = "Загрузка каталога…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    mode == "error" -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CinematicStatePanel(
                                icon = Icons.Outlined.WarningAmber,
                                title = "Не удалось загрузить каталог",
                                description = state.errorMessage,
                                actionLabel = "Повторить",
                                onAction = viewModel::loadInitial,
                                isError = true
                            )
                        }
                    }

                    mode == "overview" -> {
                        EditorialHomeContent(
                            state = state,
                            onOpenMovie = viewModel::onMovieClick,
                            onOpenContinue = viewModel::onContinueClick,
                            onToggleFeaturedFavorite = viewModel::toggleFeaturedFavorite,
                            onOpenSection = viewModel::selectSection,
                            onOpenLibrary = onOpenLibrary,
                            onRetry = viewModel::loadInitial
                        )
                    }

                    state.items.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CinematicStatePanel(
                                icon = Icons.Outlined.Movie,
                                title = "Подходящие фильмы и сериалы не найдены",
                                description = "Измените параметры фильтрации или выберите другой раздел.",
                                actionLabel = if (hasActiveFilter) "Сбросить фильтры" else "Обновить",
                                onAction = {
                                    if (hasActiveFilter) viewModel.resetFilters() else viewModel.loadInitial()
                                }
                            )
                        }
                    }

                    else -> {
                        AdaptiveContentContainer {
                            LazyVerticalGrid(
                                state = gridState,
                                columns = GridCells.Fixed(layoutMetrics.gridColumns),
                                contentPadding = PaddingValues(
                                    horizontal = layoutMetrics.horizontalPadding,
                                    vertical = spacing.sm
                                ),
                                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(spacing.md),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(
                                    items = state.items,
                                    key = { idx, item -> "${item.id}_$idx" },
                                    contentType = { _, _ -> "poster_card" }
                                ) { _, item ->
                                    PosterCard(
                                        item = item,
                                        posterWidth = gridPosterWidth,
                                        ratingSource = state.filter.ratingSource,
                                        onClick = { viewModel.onMovieClick(item) }
                                    )
                                }

                                if (state.isLoadingMore) {
                                    item(
                                        key = "loading_more",
                                        contentType = "loading_footer",
                                        span = { GridItemSpan(maxLineSpan) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            horizontalArrangement = Arrangement.Center
                                        ) {
                                            CircularWavyProgressIndicator(
                                                color = MaterialTheme.colorScheme.primary,
                                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                amplitude = if (reducedMotion) 0f else 1f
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

    if (showFilterSheet) {
        FilterSheet(
            currentFilter = state.filter,
            metadata = state.metadata,
            onApply = { newFilter ->
                showFilterSheet = false
                viewModel.applyFilter(newFilter)
            },
            onDismiss = { showFilterSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditorialHomeContent(
    state: CatalogUiState,
    onOpenMovie: (CatalogItem) -> Unit,
    onOpenContinue: (ContinueWatchingEntry) -> Unit,
    onToggleFeaturedFavorite: () -> Unit,
    onOpenSection: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onRetry: () -> Unit
) {
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val spacing = LocalOpenStreamSpacing.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val reducedMotion = LocalReducedMotion.current
    val smallStrokePx = with(LocalDensity.current) { 2.dp.toPx() }
    val smallStroke = remember(smallStrokePx) { Stroke(width = smallStrokePx, cap = StrokeCap.Round) }
    val railPosterWidth = if (layoutMetrics.isCompact) 114.dp else 136.dp
    val orderedConfigs = remember(state.homeSectionConfigs) {
        state.homeSectionConfigs.sortedBy { it.order }
    }
    val railsByHomeId = remember(state.sectionRails) {
        state.sectionRails.associateBy { it.homeSectionId }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = spacing.lg),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (state.quickFilter == HomeQuickFilter.ALL) {
            state.featuredItem?.let { featured ->
                item(key = "featured_${featured.id}", contentType = "hero") {
                    AdaptiveContentContainer {
                        FeaturedHeroCard(
                            item = featured,
                            details = state.featuredDetails,
                            sectionTitle = state.featuredSectionTitle,
                            isFavorite = state.isFeaturedFavorite,
                            ratingSource = state.filter.ratingSource,
                            isWide = layoutMetrics.isMediumOrWider,
                            onWatch = { onOpenMovie(featured) },
                            onToggleFavorite = onToggleFeaturedFavorite,
                            modifier = Modifier.padding(horizontal = layoutMetrics.horizontalPadding)
                        )
                    }
                }
            }
        }

        orderedConfigs.forEach { cfg ->
            if (!cfg.enabled) return@forEach
            if (cfg.id == HomeSectionId.CONTINUE_WATCHING) {
                if (state.continueWatching.isNotEmpty()) {
                    item(key = "sec_continue_watching", contentType = "continue_rail") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AdaptiveContentContainer {
                                CinematicSectionHeader(
                                    title = "Продолжить просмотр",
                                    actionLabel = "Вся история",
                                    actionIcon = Icons.AutoMirrored.Outlined.ArrowForward,
                                    onAction = onOpenLibrary,
                                    compact = true,
                                    modifier = Modifier.padding(horizontal = layoutMetrics.horizontalPadding)
                                )
                            }
                            AdaptiveContentContainer {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = layoutMetrics.horizontalPadding),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(
                                        items = state.continueWatching,
                                        key = { it.movieId },
                                        contentType = { "continue_card" }
                                    ) { entry ->
                                        PosterCard(
                                            item = entry.catalogItem,
                                            posterWidth = railPosterWidth,
                                            progressFraction = entry.progressRatio,
                                            subtitleOverride = entry.subtitleLabel,
                                            onClick = { onOpenContinue(entry) },
                                            modifier = Modifier.width(railPosterWidth)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val rail = railsByHomeId[cfg.id] ?: return@forEach
                item(key = "sec_${cfg.id.stableKey}", contentType = "section_rail") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdaptiveContentContainer {
                            CinematicSectionHeader(
                                title = rail.section.title,
                                actionLabel = if (cfg.id == HomeSectionId.RECOMMENDATIONS) null else "Смотреть всё",
                                actionIcon = if (cfg.id == HomeSectionId.RECOMMENDATIONS) null else Icons.AutoMirrored.Outlined.ArrowForward,
                                onAction = if (cfg.id == HomeSectionId.RECOMMENDATIONS) null else ({ onOpenSection(rail.section.id) }),
                                compact = true,
                                modifier = Modifier.padding(horizontal = layoutMetrics.horizontalPadding)
                            )
                        }
                        AdaptiveContentContainer {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = layoutMetrics.horizontalPadding),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    items = rail.items,
                                    key = { "${cfg.id.stableKey}_${it.id}" },
                                    contentType = { "poster_card" }
                                ) { item ->
                                    PosterCard(
                                        item = item,
                                        posterWidth = railPosterWidth,
                                        ratingSource = state.filter.ratingSource,
                                        onClick = { onOpenMovie(item) },
                                        modifier = Modifier.width(railPosterWidth)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.isLoadingHomeRails && state.sectionRails.isEmpty()) {
            item(key = "home_rails_loading", contentType = "loading_state") {
                AdaptiveContentContainer {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layoutMetrics.horizontalPadding, vertical = 20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularWavyProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            stroke = smallStroke,
                            trackStroke = smallStroke,
                            amplitude = if (reducedMotion) 0f else 1f
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Загрузка разделов каталога…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (state.errorMessage != null && state.sectionRails.isEmpty()) {
            val railsError = state.errorMessage.orEmpty()
            item(key = "home_rails_error", contentType = "error_state") {
                AdaptiveContentContainer {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = layoutMetrics.horizontalPadding, vertical = 6.dp),
                        shape = shapeTokens.card,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = railsError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRetry) {
                                Text("Повторить")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedHeroCard(
    item: CatalogItem,
    details: MovieDetails?,
    sectionTitle: String?,
    isFavorite: Boolean,
    ratingSource: String,
    isWide: Boolean,
    onWatch: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val semanticColors = LocalOpenStreamColors.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val heroWidth = (
        if (layoutMetrics.contentMaxWidth != Dp.Unspecified) {
            minOf(screenWidth, layoutMetrics.contentMaxWidth) - layoutMetrics.horizontalPadding * 2
        } else {
            screenWidth - layoutMetrics.horizontalPadding * 2
        }
        ).coerceAtLeast(120.dp)
    val heroImage = details?.backdropUrl ?: item.posterUrl ?: details?.posterUrl
    val bgColor = MaterialTheme.colorScheme.surface
    val heroHeight = if (isWide) 290.dp else 256.dp

    val heroMeta = remember(item, details, sectionTitle, ratingSource) {
        val typeLabel = when (item.mediaType) {
            MediaType.SERIES -> "Сериал"
            MediaType.CARTOON -> "Мультфильм"
            MediaType.ANIME -> "Аниме"
            else -> "Фильм"
        }
        val eyebrow = buildList {
            sectionTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
            add(typeLabel)
            item.year?.takeIf { it > 0 }?.let { add(it.toString()) }
        }.joinToString(" · ").uppercase(Locale.getDefault())

        val genres = (details?.genres?.takeIf { it.isNotEmpty() } ?: item.genres).take(3)
        val runtime = details?.runtimeMinutes?.takeIf { it > 0 }?.let { "$it мин" }
        val rating = item.displayRating(ratingSource) ?: details?.imdbRating ?: details?.tmdbRating ?: details?.kpRating
        val ratingText = rating?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.1f", it) }
        val metaLine = buildList {
            if (genres.isNotEmpty()) add(genres.joinToString(" · "))
            if (runtime != null) add(runtime)
        }.joinToString(" · ")
        Triple(eyebrow, ratingText, metaLine)
    }
    val (eyebrow, ratingText, metaLine) = heroMeta

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeight)
            .clip(shapeTokens.hero)
            .background(bgColor)
            .clickable(onClick = onWatch)
    ) {
        MediaImage(
            url = heroImage,
            contentDescription = item.title,
            targetWidth = heroWidth,
            targetHeight = heroHeight,
            contentScale = ContentScale.Crop,
            placeholderIcon = Icons.Outlined.Movie,
            placeholderIconSize = 48.dp,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            crossfadeEnabled = true,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val bottomScrim = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.48f to Color.Transparent,
                        0.78f to bgColor.copy(alpha = 0.62f),
                        1f to bgColor.copy(alpha = 0.94f)
                    )
                    onDrawBehind {
                        drawRect(bottomScrim)
                    }
                }
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxHeight()
                .widthIn(max = 560.dp)
                .padding(24.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.2.sp),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = item.title,
                style = if (isWide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (metaLine.isNotBlank() || ratingText != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (ratingText != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Star,
                                contentDescription = null,
                                tint = semanticColors.ratingAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = ratingText,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    if (metaLine.isNotBlank()) {
                        Text(
                            text = if (ratingText != null) "· $metaLine" else metaLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onWatch,
                    shape = shapeTokens.control,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Смотреть",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                FilledTonalButton(
                    onClick = onToggleFavorite,
                    shape = shapeTokens.control,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Outlined.Bookmark else Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isFavorite) "В коллекции" else "В коллекцию",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
