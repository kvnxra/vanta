package org.openstream.player.ui.screens.detail

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.player.PlayerActivity
import org.openstream.player.ui.components.TorrentFilterState
import org.openstream.player.ui.components.rememberFilteredTorrentsState
import org.openstream.player.ui.components.rememberPreparedTorrents
import org.openstream.player.ui.components.safeStartActivity
import org.openstream.player.ui.components.torrentListItems

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentsScreen(
    viewModel: MovieDetailViewModel,
    onBack: () -> Unit,
    onOpenTorrentFiles: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layoutMetrics = LocalWindowLayoutMetrics.current

    var torrentFilterState by remember { mutableStateOf(TorrentFilterState()) }
    val preparedTorrents = rememberPreparedTorrents(state.torrents)
    val filteredTorrentsState = rememberFilteredTorrentsState(
        prepared = preparedTorrents,
        hideScreenOnly = state.hideScreenOnly,
        filterState = torrentFilterState
    )

    LaunchedEffect(Unit) {
        viewModel.onTorrentsTabOpened()
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    is MovieDetailEffect.OpenTorrentFiles -> onOpenTorrentFiles()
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
                    Text(
                        text = state.movie?.title?.takeIf { it.isNotBlank() } ?: "Торренты",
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
        val itemModifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = layoutMetrics.horizontalPadding)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(top = 8.dp, bottom = 20.dp)
        ) {
            torrentListItems(
                prepared = preparedTorrents,
                filteredState = filteredTorrentsState,
                hideScreenOnly = state.hideScreenOnly,
                filterState = torrentFilterState,
                onFilterStateChange = { torrentFilterState = it },
                onToggleHideScreenOnly = viewModel::toggleHideScreenOnly,
                onPlayTorrent = viewModel::playTorrent,
                onDownloadTorrent = viewModel::downloadTorrent,
                searchQuery = state.torrentSearchQuery,
                onSearchQueryChange = viewModel::onTorrentSearchQueryChange,
                onSearchSubmit = { q -> viewModel.searchTorrents(q) },
                isSearching = state.isSearchingTorrents,
                launchedTorrentKeys = state.launchedTorrentKeys,
                watchedTorrentKeys = state.watchedTorrentKeys,
                lastTorrentKey = state.lastTorrentKey,
                launchingTorrentKey = state.torrentLaunchStatus?.torrentKey,
                launchingStatusText = state.torrentLaunchStatus?.stageText,
                torrServerWarning = state.torrServerWarning,
                showDownloadIcon = false,
                itemModifier = itemModifier
            )
        }
    }
}
