package org.openstream.player.ui.screens.search

import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.core.model.CatalogFilter
import org.openstream.player.core.model.MediaType
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicFilterChip
import org.openstream.player.ui.components.CinematicStatePanel
import org.openstream.player.ui.components.FilterSheet
import org.openstream.player.ui.components.LazyTorrentList
import org.openstream.player.ui.components.PosterCard
import org.openstream.player.ui.components.rememberGridPosterWidth
import org.openstream.player.ui.components.safeStartActivity

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit,
    onOpenPerson: (personId: String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val spacing = LocalOpenStreamSpacing.current
    val shapeTokens = LocalOpenStreamShapeTokens.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var showFilterSheet by remember { mutableStateOf(false) }
    val gridPosterWidth = rememberGridPosterWidth()

    val hasActiveFilter = remember(state.filter, state.selectedMediaType) {
        state.selectedMediaType != null ||
            state.filter.sort != CatalogFilter.DEFAULT_SORT ||
            state.filter.yearFrom != null ||
            state.filter.yearTo != null ||
            state.filter.ratingFrom != null ||
            state.filter.countries.isNotEmpty() ||
            state.filter.genreIds.isNotEmpty()
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SearchEffect.OpenMovie -> onOpenMovie(effect.movieId, effect.mediaType)
                is SearchEffect.OpenPerson -> onOpenPerson(effect.personId)
                is SearchEffect.LaunchPlayer -> {
                    context.safeStartActivity(
                        PlayerActivity.createIntent(context, effect.request),
                        "Не удалось открыть плеер"
                    )
                }
                is SearchEffect.Toast -> {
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
                        text = "Поиск",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        AdaptiveContentContainer(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = layoutMetrics.horizontalPadding),
                verticalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::onQueryChange,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("Фильмы, сериалы, персоны или раздачи") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChange("") }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "Очистить")
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { viewModel.submitSearch() }),
                        shape = shapeTokens.control,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        )
                    )

                    if (state.hasSearched && selectedTab == 0) {
                        FilledTonalIconButton(
                            onClick = { showFilterSheet = true },
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FilterList,
                                contentDescription = "Фильтры результатов",
                                tint = if (hasActiveFilter) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }

                if (!state.hasSearched) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(spacing.lg)
                    ) {
                        if (state.history.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "История запросов",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    TextButton(onClick = viewModel::clearHistory) {
                                        Text("Очистить")
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    state.history.forEach { entry ->
                                        InputChip(
                                            selected = false,
                                            onClick = { viewModel.submitSearch(entry.query) },
                                            shape = shapeTokens.chip,
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.History,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            trailingIcon = {
                                                Box(
                                                    modifier = Modifier
                                                        .clickable { viewModel.deleteHistoryItem(entry.query) }
                                                        .padding(4.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Close,
                                                        contentDescription = "Удалить запрос",
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            },
                                            label = { Text(entry.query) },
                                            colors = InputChipDefaults.inputChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                                labelColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        if (state.catalogSuggestions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                                Text(
                                    text = "Из каталога",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    state.catalogSuggestions.forEach { title ->
                                        AssistChip(
                                            onClick = { viewModel.submitSearch(title) },
                                            shape = shapeTokens.chip,
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.Search,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = title,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            colors = AssistChipDefaults.assistChipColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                leadingIconContentColor = MaterialTheme.colorScheme.primary
                                            )
                                        )
                                    }
                                }
                            }
                        } else if (state.history.isEmpty() && !state.isLoadingSuggestions) {
                            CinematicStatePanel(
                                icon = Icons.Outlined.Search,
                                title = "Начните поиск",
                                description = "Введите название фильма, сериала, имя актёра или запрос для торрент-индексатора."
                            )
                        }
                    }
                } else {
                    PrimaryTabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.background
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Каталог (${state.movies.size})") }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Торренты (${state.torrents.size})") }
                        )
                    }

                    when {
                        state.isSearching -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        selectedTab == 0 -> {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 2.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                item(key = "type_all", contentType = "filter_chip") {
                                    CinematicFilterChip(
                                        selected = state.selectedMediaType == null,
                                        onClick = { viewModel.selectMediaType(null) },
                                        label = "Все"
                                    )
                                }
                                item(key = "type_movie", contentType = "filter_chip") {
                                    CinematicFilterChip(
                                        selected = state.selectedMediaType == MediaType.MOVIE,
                                        onClick = { viewModel.selectMediaType(MediaType.MOVIE) },
                                        label = "Фильмы"
                                    )
                                }
                                item(key = "type_series", contentType = "filter_chip") {
                                    CinematicFilterChip(
                                        selected = state.selectedMediaType == MediaType.SERIES,
                                        onClick = { viewModel.selectMediaType(MediaType.SERIES) },
                                        label = "Сериалы"
                                    )
                                }
                                item(key = "sort_rating", contentType = "filter_chip") {
                                    val isRatingSort = state.filter.sort == "rating"
                                    CinematicFilterChip(
                                        selected = isRatingSort,
                                        onClick = {
                                            val nextSort = if (isRatingSort) CatalogFilter.DEFAULT_SORT else "rating"
                                            viewModel.applyFilter(state.filter.copy(sort = nextSort))
                                        },
                                        label = "По рейтингу"
                                    )
                                }
                                item(key = "sort_year", contentType = "filter_chip") {
                                    val isYearSort = state.filter.sort == "year"
                                    CinematicFilterChip(
                                        selected = isYearSort,
                                        onClick = {
                                            val nextSort = if (isYearSort) CatalogFilter.DEFAULT_SORT else "year"
                                            viewModel.applyFilter(state.filter.copy(sort = nextSort))
                                        },
                                        label = "По году"
                                    )
                                }
                            }

                            when {
                                state.errorMessage != null && state.rawMovies.isEmpty() -> {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        CinematicStatePanel(
                                            icon = Icons.Outlined.WarningAmber,
                                            title = "Ошибка поиска",
                                            description = state.errorMessage,
                                            actionLabel = "Повторить",
                                            onAction = { viewModel.submitSearch() },
                                            isError = true
                                        )
                                    }
                                }

                                state.movies.isEmpty() && state.persons.isEmpty() -> {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        CinematicStatePanel(
                                            icon = Icons.Outlined.Search,
                                            title = "Ничего не найдено",
                                            description = if (hasActiveFilter) {
                                                "Попробуйте сбросить фильтры результатов поиска."
                                            } else {
                                                "Попробуйте изменить формулировку или проверить вкладку «Торренты»."
                                            },
                                            actionLabel = if (hasActiveFilter) "Сбросить фильтры" else null,
                                            onAction = if (hasActiveFilter) viewModel::resetFilter else null
                                        )
                                    }
                                }

                                else -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Fixed(layoutMetrics.gridColumns),
                                        contentPadding = PaddingValues(bottom = spacing.lg),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                        verticalArrangement = Arrangement.spacedBy(spacing.md),
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        if (state.persons.isNotEmpty()) {
                                            item(
                                                span = { GridItemSpan(maxLineSpan) },
                                                key = "persons_row",
                                                contentType = "persons_row"
                                            ) {
                                                LazyRow(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    contentPadding = PaddingValues(vertical = 4.dp)
                                                ) {
                                                    items(
                                                        items = state.persons,
                                                        key = { it.id },
                                                        contentType = { "person_chip" }
                                                    ) { person ->
                                                        Surface(
                                                            onClick = { viewModel.openPerson(person) },
                                                            shape = shapeTokens.control,
                                                            color = MaterialTheme.colorScheme.surfaceContainer
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Outlined.Person,
                                                                    contentDescription = null,
                                                                    tint = MaterialTheme.colorScheme.primary,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                                Text(
                                                                    text = person.name,
                                                                    style = MaterialTheme.typography.labelLarge,
                                                                    color = MaterialTheme.colorScheme.onSurface
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        items(
                                            items = state.movies,
                                            key = { "${it.mediaType.apiValue}_${it.id}" },
                                            contentType = { "poster_card" }
                                        ) { movie ->
                                            PosterCard(
                                                item = movie,
                                                posterWidth = gridPosterWidth,
                                                ratingSource = state.filter.ratingSource,
                                                onClick = { viewModel.openMovie(movie) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            LazyTorrentList(
                                torrents = state.torrents,
                                hideScreenOnly = state.hideScreenOnly,
                                onToggleHideScreenOnly = viewModel::toggleHideScreenOnly,
                                onPlayTorrent = viewModel::playTorrent,
                                onDownloadTorrent = viewModel::downloadTorrent
                            )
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
