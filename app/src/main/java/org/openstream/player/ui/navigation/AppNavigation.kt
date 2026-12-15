package org.openstream.player.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import org.openstream.player.ui.AppViewModelFactory
import org.openstream.player.ui.screens.catalog.CatalogScreen
import org.openstream.player.ui.screens.catalog.CatalogViewModel
import org.openstream.player.ui.screens.detail.MovieDetailScreen
import org.openstream.player.ui.screens.detail.MovieDetailViewModel
import org.openstream.player.ui.screens.detail.PersonScreen
import org.openstream.player.ui.screens.detail.PersonViewModel
import org.openstream.player.ui.screens.inspector.SourceInspectorScreen
import org.openstream.player.ui.screens.inspector.SourceInspectorViewModel
import org.openstream.player.ui.screens.library.LibraryScreen
import org.openstream.player.ui.screens.library.LibraryViewModel
import org.openstream.player.ui.screens.search.SearchScreen
import org.openstream.player.ui.screens.search.SearchViewModel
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
data class MovieDetailRoute(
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
    TopLevelDestination(CatalogRoute, "Каталог", Icons.Rounded.Explore),
    TopLevelDestination(SearchRoute, "Поиск", Icons.Rounded.Search),
    TopLevelDestination(LibraryRoute, "Библиотека", Icons.Rounded.Bookmark),
    TopLevelDestination(SettingsRoute, "Настройки", Icons.Rounded.Settings)
)

@Composable
fun AppNavigationHost(
    container: AppContainer,
    initialMovieRoute: MovieDetailRoute? = null
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val showBottomBar = TOP_LEVEL_DESTINATIONS.any { dest ->
        currentDest?.hierarchy?.any { it.hasRoute(dest.route::class) } == true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    TOP_LEVEL_DESTINATIONS.forEach { dest ->
                        val selected = currentDest?.hierarchy?.any {
                            it.hasRoute(dest.route::class)
                        } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = initialMovieRoute ?: CatalogRoute
            ) {
                composable<CatalogRoute> {
                    val vm: CatalogViewModel = viewModel(factory = AppViewModelFactory(container))
                    CatalogScreen(
                        viewModel = vm,
                        onOpenMovie = { movieId, mediaType ->
                            navController.navigate(MovieDetailRoute(movieId, mediaType))
                        }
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
                        }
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
