package org.openstream.player

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.core.designsystem.OpenStreamTheme
import org.openstream.player.data.local.AppSettings
import org.openstream.player.ui.navigation.AppNavigationHost
import org.openstream.player.ui.navigation.MovieDetailRoute

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        val container = (application as OpenStreamApplication).container
        val initialMovie = parseDeepLink(intent)

        setContent {
            val settings by container.settingsDataStore.settingsFlow
                .collectAsStateWithLifecycle(initialValue = AppSettings())

            OpenStreamTheme(dynamicColor = settings.dynamicColorEnabled) {
                AppNavigationHost(
                    container = container,
                    initialMovieRoute = initialMovie
                )
            }
        }
    }

    private fun parseDeepLink(intent: Intent?): MovieDetailRoute? {
        val data = intent?.data ?: return null
        if (data.scheme == "openstream" && data.host == "movie") {
            val movieId = data.pathSegments.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
            val mediaType = data.getQueryParameter("type") ?: "movie"
            return MovieDetailRoute(movieId = movieId, mediaType = mediaType)
        }
        return null
    }
}
