package org.openstream.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.openstream.player.core.designsystem.OpenStreamTheme
import org.openstream.player.data.local.AppSettings
import org.openstream.player.data.update.UpdateDownloadState
import org.openstream.player.ui.components.VantaLaunchSplash
import org.openstream.player.ui.components.safeStartActivity
import org.openstream.player.ui.navigation.AppNavigationHost
import org.openstream.player.ui.navigation.MovieDetailRoute
import org.openstream.player.ui.screens.settings.AppUpdateDialog
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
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
            val availableUpdate by container.availableUpdateFlow.collectAsStateWithLifecycle()
            val downloadState by container.appUpdateInstaller.downloadState.collectAsStateWithLifecycle()

            OpenStreamTheme(dynamicColor = settings.dynamicColorEnabled) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AppNavigationHost(
                        container = container,
                        initialMovieRoute = initialMovie
                    )

                    VantaLaunchSplash()

                    availableUpdate?.let { update ->
                        AppUpdateDialog(
                            result = update,
                            downloadState = downloadState,
                            onDismiss = {
                                if (downloadState !is UpdateDownloadState.Downloading) {
                                    container.appUpdateInstaller.resetState()
                                }
                                container.dismissAvailableUpdate()
                            },
                            onRetry = {},
                            onDownloadAndInstall = { target ->
                                lifecycleScope.launch {
                                    container.appUpdateInstaller.downloadApk(
                                        apkUrl = target.apkUrl,
                                        versionName = target.latestVersion,
                                        expectedSizeBytes = target.apkSizeBytes
                                    ).onSuccess { apkFile ->
                                        val started = container.appUpdateInstaller.installApk(
                                            this@MainActivity,
                                            apkFile
                                        )
                                        if (!started && !container.appUpdateInstaller.canInstallPackages()) {
                                            Toast.makeText(
                                                this@MainActivity,
                                                "Разрешите установку из этого источника и нажмите «Установить»",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }.onFailure { err ->
                                        Toast.makeText(
                                            this@MainActivity,
                                            err.message ?: "Не удалось скачать обновление",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            onCancelDownload = container.appUpdateInstaller::cancelDownload,
                            onInstallReady = { filePath ->
                                val started = container.appUpdateInstaller.installApk(
                                    this@MainActivity,
                                    File(filePath)
                                )
                                if (!started && !container.appUpdateInstaller.canInstallPackages()) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Разрешите установку из этого источника и повторите",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onSnooze24h = {
                                container.snoozeAvailableUpdate()
                                Toast.makeText(
                                    this@MainActivity,
                                    "Напоминание об обновлении отложено на 24 часа",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onOpenGitHub = { url ->
                                safeStartActivity(
                                    intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                                    errorMessage = "Не удалось открыть браузер"
                                )
                            }
                        )
                    }
                }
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
