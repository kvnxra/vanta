package org.openstream.player.ui.screens.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalReducedMotion
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicSectionHeader
import org.openstream.player.ui.components.CinematicStatePanel
import org.openstream.player.ui.components.MediaImage
import org.openstream.player.ui.components.PosterCard
import org.openstream.player.ui.components.rememberGridPosterWidth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonScreen(
    viewModel: PersonViewModel,
    onBack: () -> Unit,
    onOpenMovie: (movieId: String, mediaType: String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val shapeTokens = LocalOpenStreamShapeTokens.current
    val spacing = LocalOpenStreamSpacing.current
    val reducedMotion = LocalReducedMotion.current
    var isBioExpanded by remember { mutableStateOf(false) }
    var canExpandBio by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is PersonEffect.OpenMovie -> onOpenMovie(effect.movieId, effect.mediaType)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.person?.name ?: "Персона",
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
                )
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

            state.person == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CinematicStatePanel(
                        icon = Icons.Outlined.WarningAmber,
                        title = "Данные персоны недоступны",
                        description = state.errorMessage,
                        actionLabel = "Повторить",
                        onAction = viewModel::load,
                        isError = true
                    )
                }
            }

            else -> {
                val person = state.person!!
                val uniqueCredits = remember(person.credits) {
                    person.credits.distinctBy { "${it.mediaType.apiValue}_${it.id}" }.toList()
                }
                val gridPosterWidth = rememberGridPosterWidth()
                val photoWidth = if (layoutMetrics.isCompact) 110.dp else 136.dp
                val photoHeight = photoWidth / spacing.posterAspectRatio
                AdaptiveContentContainer(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(layoutMetrics.gridColumns),
                        contentPadding = PaddingValues(
                            horizontal = layoutMetrics.horizontalPadding,
                            vertical = spacing.md
                        ),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(spacing.md),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        item(
                            key = "person_header",
                            contentType = "person_header",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    MediaImage(
                                        url = person.photoUrl,
                                        contentDescription = person.name,
                                        targetWidth = photoWidth,
                                        targetHeight = photoHeight,
                                        contentScale = ContentScale.Crop,
                                        placeholderIcon = Icons.Outlined.Person,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        crossfadeEnabled = false,
                                        modifier = Modifier
                                            .width(photoWidth)
                                            .aspectRatio(spacing.posterAspectRatio)
                                            .clip(shapeTokens.poster)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = person.name,
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onBackground
                                        )
                                        person.originalName?.takeIf { it != person.name }?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        person.knownFor?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        val dates = listOfNotNull(person.birthday, person.deathday).joinToString(" — ")
                                        if (dates.isNotBlank()) {
                                            Text(
                                                text = dates,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        person.placeOfBirth?.let {
                                            Text(
                                                text = it,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                person.biography?.trim()?.takeIf { it.isNotEmpty() }?.let { bio ->
                                    Column(
                                        modifier = Modifier.then(
                                            if (reducedMotion) Modifier
                                            else Modifier.animateContentSize(
                                                animationSpec = CinematicMotion.spec(CinematicMotion.STANDARD_MS, false)
                                            )
                                        )
                                    ) {
                                        Text(
                                            text = bio,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = if (isBioExpanded) Int.MAX_VALUE else 4,
                                            overflow = TextOverflow.Ellipsis,
                                            onTextLayout = { res ->
                                                if (!isBioExpanded) {
                                                    canExpandBio = res.hasVisualOverflow
                                                }
                                            }
                                        )
                                        if (canExpandBio || isBioExpanded) {
                                            TextButton(
                                                onClick = { isBioExpanded = !isBioExpanded },
                                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                                modifier = Modifier.heightIn(min = 44.dp)
                                            ) {
                                                Text(if (isBioExpanded) "Свернуть" else "Подробнее")
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Icon(
                                                    imageVector = if (isBioExpanded) {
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

                                CinematicSectionHeader(
                                    title = "Фильмография (${person.credits.size})"
                                )
                            }
                        }

                        items(
                            items = uniqueCredits,
                            key = { "${it.mediaType.apiValue}_${it.id}" },
                            contentType = { "poster_card" }
                        ) { credit ->
                            PosterCard(
                                item = credit,
                                posterWidth = gridPosterWidth,
                                onClick = { viewModel.onCreditClick(credit) }
                            )
                        }
                    }
                }
            }
        }
    }
}
