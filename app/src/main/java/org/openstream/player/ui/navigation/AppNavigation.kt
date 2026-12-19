package org.openstream.player.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import org.openstream.player.AppContainer
import org.openstream.player.R
import org.openstream.player.core.designsystem.CinematicMotion
import org.openstream.player.core.designsystem.LocalReducedMotion
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.core.designsystem.WindowLayoutMetrics
import org.openstream.player.ui.AppViewModelFactory
import org.openstream.player.ui.screens.catalog.CatalogScreen
import org.openstream.player.ui.screens.catalog.CatalogViewModel
import org.openstream.player.ui.screens.detail.MovieDetailScreen
import org.openstream.player.ui.screens.detail.MovieDetailViewModel
import org.openstream.player.ui.screens.detail.PersonScreen
import org.openstream.player.ui.screens.detail.PersonViewModel
import org.openstream.player.ui.screens.detail.TorrentFilesScreen
import org.openstream.player.ui.screens.detail.TorrentsScreen
import org.openstream.player.ui.screens.inspector.SourceInspectorScreen
import org.openstream.player.ui.screens.inspector.SourceInspectorViewModel
import org.openstream.player.ui.screens.library.LibraryScreen
import org.openstream.player.ui.screens.library.LibraryViewModel
import org.openstream.player.ui.screens.search.SearchScreen
import org.openstream.player.ui.screens.search.SearchViewModel
import org.openstream.player.ui.screens.settings.HomeSettingsScreen
import org.openstream.player.ui.screens.settings.SettingsScreen
import org.openstream.player.ui.screens.settings.SettingsViewModel

@Serializable
data object CatalogRoute

@Serializable
data object SearchRoute

@Serializable
data object LibraryRoute

@Serializable
data object SettingsRoute

@Serializable
data object HomeSettingsRoute

@Serializable
data class MovieDetailRoute(
    val movieId: String,
    val mediaType: String = "movie"
)

@Serializable
data class TorrentsRoute(
    val movieId: String,
    val mediaType: String = "movie"
)

@Serializable
data class TorrentFilesRoute(
    val movieId: String,
    val mediaType: String = "movie"
)

@Serializable
data class PersonRoute(
    val personId: String
)

@Serializable
data class SourceInspectorRoute(
    val movieId: String? = null,
    val mediaType: String = "movie",
    val title: String? = null
)

private data class TopLevelDestination<T : Any>(
    val route: T,
    val label: String,
    val icon: ImageVector
)

private val TOP_LEVEL_DESTINATIONS = listOf(
    TopLevelDestination(CatalogRoute, "Главная", Icons.Outlined.Explore),
    TopLevelDestination(SearchRoute, "Поиск", Icons.Outlined.Search),
    TopLevelDestination(LibraryRoute, "Библиотека", Icons.Outlined.BookmarkBorder),
    TopLevelDestination(SettingsRoute, "Настройки", Icons.Outlined.Settings)
)

@Composable
fun AppNavigationHost(
    container: AppContainer,
    initialMovieRoute: MovieDetailRoute? = null
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val reducedMotion = LocalReducedMotion.current

    val showTopLevelNav = TOP_LEVEL_DESTINATIONS.any { dest ->
        currentDest?.hierarchy?.any { it.hasRoute(dest.route::class) } == true
    }

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val layoutMetrics = WindowLayoutMetrics.fromWidth(maxWidth)
        CompositionLocalProvider(LocalWindowLayoutMetrics provides layoutMetrics) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (showTopLevelNav && layoutMetrics.isCompact) {
                        val navItemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onBackground,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                            TOP_LEVEL_DESTINATIONS.forEach { dest ->
                                val selected = currentDest?.hierarchy?.any {
                                    it.hasRoute(dest.route::class)
                                } == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = navItemColors
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    if (showTopLevelNav && layoutMetrics.isMediumOrWider) {
                        val railItemColors = NavigationRailItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.onBackground,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                            header = {
                                Spacer(modifier = Modifier.height(12.dp))
                                Image(
                                    painter = painterResource(id = R.drawable.ic_vanta_mark),
                                    contentDescription = "Vanta",
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                            }
                        ) {
                            TOP_LEVEL_DESTINATIONS.forEach { dest ->
                                val selected = currentDest?.hierarchy?.any {
                                    it.hasRoute(dest.route::class)
                                } == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(dest.route) },
                                    icon = { Icon(dest.icon, contentDescription = dest.label) },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = railItemColors
                                )
                            }
                        }
                        VerticalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        NavHost(
                            navController = navController,
                            startDestination = initialMovieRoute ?: CatalogRoute,
                            enterTransition = {
                                fadeIn(CinematicMotion.spec(CinematicMotion.STANDARD_MS, reducedMotion))
                            },
                            exitTransition = {
                                fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion))
                            },
                            popEnterTransition = {
                                fadeIn(CinematicMotion.spec(CinematicMotion.STANDARD_MS, reducedMotion))
                            },
                            popExitTransition = {
                                fadeOut(CinematicMotion.spec(CinematicMotion.FAST_MS, reducedMotion))
                            }
                        ) {
                            composable<CatalogRoute> {
                                val vm: CatalogViewModel = viewModel(factory = AppViewModelFactory(container))
                                CatalogScreen(
                                    viewModel = vm,
                                    onOpenMovie = { movieId, mediaType ->
                                        navController.navigate(MovieDetailRoute(movieId, mediaType))
                                    },
                                    onOpenSearch = { navigateTopLevel(SearchRoute) },
                                    onOpenLibrary = { navigateTopLevel(LibraryRoute) },
                                    onOpenHomeSettings = { navController.navigate(HomeSettingsRoute) }
                                )
                            }

                            composable<SearchRoute> {
                                val vm: SearchViewModel = viewModel(factory = AppViewModelFactory(container))
                                SearchScreen(
                                    viewModel = vm,
                                    onOpenMovie = { movieId, mediaType ->
                                        navController.navigate(MovieDetailRoute(movieId, mediaType))
                                    },
                                    onOpenPerson = { personId ->
                                        navController.navigate(PersonRoute(personId))
                                    }
                                )
                            }

                            composable<LibraryRoute> {
                                val vm: LibraryViewModel = viewModel(factory = AppViewModelFactory(container))
                                LibraryScreen(
                                    viewModel = vm,
                                    onOpenMovie = { movieId, mediaType ->
                                        navController.navigate(MovieDetailRoute(movieId, mediaType))
                                    },
                                    onOpenCatalog = { navigateTopLevel(CatalogRoute) }
                                )
                            }

                            composable<SettingsRoute> {
                                val vm: SettingsViewModel = viewModel(factory = AppViewModelFactory(container))
                                SettingsScreen(
                                    viewModel = vm,
                                    onOpenSourceInspector = {
                                        navController.navigate(SourceInspectorRoute())
                                    }
                                )
                            }

                            composable<HomeSettingsRoute> {
                                val vm: SettingsViewModel = viewModel(factory = AppViewModelFactory(container))
                                HomeSettingsScreen(
                                    viewModel = vm,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<SourceInspectorRoute> { entry ->
                                val route: SourceInspectorRoute = entry.toRoute()
                                val vm: SourceInspectorViewModel = viewModel(
                                    key = "inspector_${route.movieId.orEmpty()}_${route.mediaType}",
                                    factory = AppViewModelFactory(
                                        container = container,
                                        movieId = route.movieId.orEmpty(),
                                        mediaType = route.mediaType,
                                        movieTitle = route.title.orEmpty()
                                    )
                                )
                                SourceInspectorScreen(
                                    viewModel = vm,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<MovieDetailRoute> { entry ->
                                val route: MovieDetailRoute = entry.toRoute()
                                val vm: MovieDetailViewModel = viewModel(
                                    key = "movie_${route.movieId}_${route.mediaType}",
                                    factory = AppViewModelFactory(
                                        container = container,
                                        movieId = route.movieId,
                                        mediaType = route.mediaType
                                    )
                                )
                                MovieDetailScreen(
                                    viewModel = vm,
                                    onBack = { navController.popBackStack() },
                                    onOpenPerson = { personId ->
                                        navController.navigate(PersonRoute(personId))
                                    },
                                    onOpenMovie = { movieId, mediaType ->
                                        navController.navigate(MovieDetailRoute(movieId, mediaType))
                                    },
                                    onOpenTorrents = {
                                        navController.navigate(TorrentsRoute(route.movieId, route.mediaType))
                                    },
                                    onOpenSourceInspector = { movieId, mediaType, title ->
                                        navController.navigate(
                                            SourceInspectorRoute(
                                                movieId = movieId.takeIf { it.isNotBlank() },
                                                mediaType = mediaType,
                                                title = title
                                            )
                                        )
                                    }
                                )
                            }

                            composable<TorrentsRoute> { entry ->
                                val route: TorrentsRoute = entry.toRoute()
                                val parentEntry = remember(entry, route.movieId, route.mediaType) {
                                    runCatching {
                                        navController.getBackStackEntry(
                                            MovieDetailRoute(route.movieId, route.mediaType)
                                        )
                                    }.getOrElse { entry }
                                }
                                val vm: MovieDetailViewModel = viewModel(
                                    viewModelStoreOwner = parentEntry,
                                    key = "movie_${route.movieId}_${route.mediaType}",
                                    factory = AppViewModelFactory(
                                        container = container,
                                        movieId = route.movieId,
                                        mediaType = route.mediaType
                                    )
                                )
                                TorrentsScreen(
                                    viewModel = vm,
                                    onBack = { navController.popBackStack() },
                                    onOpenTorrentFiles = {
                                        navController.navigate(TorrentFilesRoute(route.movieId, route.mediaType))
                                    }
                                )
                            }

                            composable<TorrentFilesRoute> { entry ->
                                val route: TorrentFilesRoute = entry.toRoute()
                                val parentEntry = remember(entry, route.movieId, route.mediaType) {
                                    runCatching {
                                        navController.getBackStackEntry(
                                            MovieDetailRoute(route.movieId, route.mediaType)
                                        )
                                    }.getOrElse { entry }
                                }
                                val vm: MovieDetailViewModel = viewModel(
                                    viewModelStoreOwner = parentEntry,
                                    key = "movie_${route.movieId}_${route.mediaType}",
                                    factory = AppViewModelFactory(
                                        container = container,
                                        movieId = route.movieId,
                                        mediaType = route.mediaType
                                    )
                                )
                                TorrentFilesScreen(
                                    viewModel = vm,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<PersonRoute> { entry ->
                                val route: PersonRoute = entry.toRoute()
                                val vm: PersonViewModel = viewModel(
                                    key = "person_${route.personId}",
                                    factory = AppViewModelFactory(
                                        container = container,
                                        personId = route.personId
                                    )
                                )
                                PersonScreen(
                                    viewModel = vm,
                                    onBack = { navController.popBackStack() },
                                    onOpenMovie = { movieId, mediaType ->
                                        navController.navigate(MovieDetailRoute(movieId, mediaType))
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
