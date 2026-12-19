package org.openstream.player.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.openstream.player.BuildConfig
import org.openstream.player.core.designsystem.LocalOpenStreamShapeTokens
import org.openstream.player.core.designsystem.LocalOpenStreamSpacing
import org.openstream.player.core.designsystem.LocalWindowLayoutMetrics
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.data.local.DecoderPreference
import org.openstream.player.data.local.HomeSectionConfig
import org.openstream.player.data.local.HomeSectionId
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.network.MirrorSelector
import org.openstream.player.data.repository.CatalogSourceMode
import org.openstream.player.data.torrserver.TorrServeStatus
import org.openstream.player.data.update.AppUpdateCheckResult
import org.openstream.player.data.update.ChangelogBlock
import org.openstream.player.data.update.UpdateDownloadState
import org.openstream.player.ui.components.AdaptiveContentContainer
import org.openstream.player.ui.components.CinematicFilterChip
import org.openstream.player.ui.components.safeStartActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenSourceInspector: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val settings = state.settings
    val maxBuffer = remember { viewModel.maxBufferMb(context) }
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val spacing = LocalOpenStreamSpacing.current
    val shapeTokens = LocalOpenStreamShapeTokens.current

    var extUrlInput by remember(settings.externalTorrServerUrl) {
        mutableStateOf(settings.externalTorrServerUrl)
    }
    var tmdbKeyInput by remember(settings.tmdbApiKey) { mutableStateOf(settings.tmdbApiKey) }
    var torznabUrlInput by remember(settings.torznabUrl) { mutableStateOf(settings.torznabUrl) }
    var torznabKeyInput by remember(settings.torznabApiKey) { mutableStateOf(settings.torznabApiKey) }
    var mirrorsUrlInput by remember(settings.mirrorsSourceUrl) { mutableStateOf(settings.mirrorsSourceUrl) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        context.contentResolver.openOutputStream(uri)?.let { os ->
            viewModel.exportLibrary(os)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        context.contentResolver.openInputStream(uri)?.let { input ->
            viewModel.importLibrary(input)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.Toast -> {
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
                        text = "Настройки",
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
            maxWidth = 840.dp,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = layoutMetrics.horizontalPadding, vertical = spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.lg)
            ) {
                // Player Section
                SettingsGroup("Видеоплеер") {
                    SettingToggleRow(
                        title = "Открывать во внешнем плеере",
                        subtitle = if (settings.useExternalPlayer) {
                            "Включено · передача через ACTION_VIEW"
                        } else {
                            "Выключено · встроенный ExoPlayer + NextLib"
                        },
                        checked = settings.useExternalPlayer,
                        onCheckedChange = viewModel::setUseExternalPlayer
                    )
                    GroupDivider()
                    SettingToggleRow(
                        title = "Автопропуск рекламы (Collaps)",
                        subtitle = if (settings.autoSkipAds) "Включено" else "Выключено",
                        checked = settings.autoSkipAds,
                        onCheckedChange = viewModel::setAutoSkipAds
                    )
                    GroupDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Режим декодирования NextLib FFmpeg",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DecoderPreference.entries.forEach { pref ->
                                CinematicFilterChip(
                                    selected = settings.decoderPreference == pref,
                                    onClick = { viewModel.setDecoderPreference(pref) },
                                    label = pref.title
                                )
                            }
                        }
                    }
                }

                // TorrServer Section
                SettingsGroup("TorrServer") {
                    SettingToggleRow(
                        title = "Внешний TorrServer",
                        subtitle = if (settings.useExternalTorrServer) {
                            "Удалённый сервер: ${settings.externalTorrServerUrl}"
                        } else {
                            "Встроенный libtorrserver.so на 127.0.0.1:8091"
                        },
                        checked = settings.useExternalTorrServer,
                        onCheckedChange = viewModel::setUseExternalTorrServer
                    )
                    GroupDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (settings.useExternalTorrServer) {
                            OutlinedTextField(
                                value = extUrlInput,
                                onValueChange = { extUrlInput = it },
                                label = { Text("URL внешнего TorrServer") },
                                singleLine = true,
                                shape = shapeTokens.control,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = { viewModel.testExternalTorrServer(extUrlInput) },
                                    shape = shapeTokens.control,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Проверить /echo")
                                }
                                state.externalPingResult?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            val statusLabel = when (val st = state.torrStatus) {
                                TorrServeStatus.Stopped -> "Остановлен"
                                TorrServeStatus.Starting -> "Запуск…"
                                is TorrServeStatus.Running -> "Работает (${st.baseUrl})"
                                TorrServeStatus.BinaryMissing -> "Бинарник libtorrserver.so не встроен"
                                is TorrServeStatus.Error -> "Ошибка: ${st.message}"
                            }
                            Text(
                                text = "Состояние: $statusLabel",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = viewModel::startLocalTorrServer,
                                    shape = shapeTokens.control,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Запустить")
                                }
                                OutlinedButton(
                                    onClick = viewModel::stopLocalTorrServer,
                                    shape = shapeTokens.control,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Остановить")
                                }
                            }
                        }
                    }
                    GroupDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Буфер TorrServer: ${settings.torrBufferSizeMb} МБ (макс. $maxBuffer МБ для ОЗУ устройства)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Slider(
                            value = settings.torrBufferSizeMb.toFloat().coerceIn(32f, maxBuffer.toFloat()),
                            onValueChange = { viewModel.setTorrBufferSizeMb(it.roundToInt()) },
                            valueRange = 32f..maxBuffer.toFloat()
                        )
                    }
                }

                // Content Filters
                SettingsGroup("Фильтры контента") {
                    SettingToggleRow(
                        title = "Скрывать экранки (TS / CAMRip)",
                        subtitle = if (settings.hideScreenOnly) "Включено · скрыты из выдачи" else "Выключено",
                        checked = settings.hideScreenOnly,
                        onCheckedChange = viewModel::setHideScreenOnly
                    )
                    GroupDivider()
                    SettingToggleRow(
                        title = "Расширенная выборка торрентов",
                        subtitle = if (settings.extendedTorrentsEnabled) {
                            "Включено · передача premium=true и X-Device-Id"
                        } else {
                            "Выключено"
                        },
                        checked = settings.extendedTorrentsEnabled,
                        onCheckedChange = viewModel::setExtendedTorrentsEnabled
                    )
                    GroupDivider()
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Возрастной ценз каталога",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(null to "Без ограничений", 6 to "6+", 12 to "12+", 16 to "16+", 18 to "18+")
                                .forEach { (age, label) ->
                                    CinematicFilterChip(
                                        selected = settings.ageMinFilter == age,
                                        onClick = { viewModel.setAgeMinFilter(age) },
                                        label = label
                                    )
                                }
                        }
                    }
                }

                // Network, DoH, Mirrors & Session ID
                SettingsGroup("Сеть, зеркала и источники") {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("DNS-over-HTTPS (DoH)", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DohMode.entries.forEach { mode ->
                                CinematicFilterChip(
                                    selected = settings.dohMode == mode,
                                    onClick = { viewModel.setDohMode(mode) },
                                    label = mode.title
                                )
                            }
                        }

                        Text("Зеркало каталога", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CinematicFilterChip(
                                selected = settings.preferredMirror == null,
                                onClick = { viewModel.setPreferredMirror(null) },
                                label = "Авто (Hedged)"
                            )
                            state.availableMirrors.forEach { host ->
                                CinematicFilterChip(
                                    selected = settings.preferredMirror == host,
                                    onClick = { viewModel.setPreferredMirror(host) },
                                    label = host
                                )
                            }
                        }

                        OutlinedTextField(
                            value = mirrorsUrlInput,
                            onValueChange = { mirrorsUrlInput = it },
                            label = { Text("mirrors_source_url (опционально)") },
                            placeholder = { Text(MirrorSelector.DEFAULT_MIRRORS_RAW_URL) },
                            singleLine = true,
                            shape = shapeTokens.control,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { viewModel.refreshMirrorsNow(mirrorsUrlInput) },
                                enabled = !state.isRefreshingMirrors,
                                shape = shapeTokens.control,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                if (state.isRefreshingMirrors) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Text("Обновить зеркала")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    mirrorsUrlInput = ""
                                    viewModel.resetMirrorsSourceUrl()
                                },
                                enabled = !state.isRefreshingMirrors,
                                shape = shapeTokens.control,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Сбросить URL")
                            }
                        }
                        val lastUpdatedText = remember(settings.cachedMirrorsUpdatedAt) {
                            if (settings.cachedMirrorsUpdatedAt > 0L) {
                                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                                "Кэш mirrors.json: ${fmt.format(Date(settings.cachedMirrorsUpdatedAt))}"
                            } else {
                                "Кэш mirrors.json: встроенные значения по умолчанию"
                            }
                        }
                        Text(
                            text = listOfNotNull(lastUpdatedText, state.mirrorsStatusMessage).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text("Стратегия X-Device-Id", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                DeviceIdStrategy.PER_SESSION_UUID to "UUID на сессию",
                                DeviceIdStrategy.ROTATE_ON_RETRY to "Менять при повторе",
                                DeviceIdStrategy.PERSISTENT_RANDOM to "Постоянный"
                            ).forEach { (st, label) ->
                                CinematicFilterChip(
                                    selected = settings.deviceIdStrategy == st,
                                    onClick = { viewModel.setDeviceIdStrategy(st) },
                                    label = label
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "ID: ${state.currentDeviceId.take(12)}…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = viewModel::rotateDeviceIdNow,
                                shape = shapeTokens.control,
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Text("Новый UUID")
                            }
                        }

                        Text("Источник каталога", style = MaterialTheme.typography.titleSmall)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CatalogSourceMode.entries.forEach { mode ->
                                CinematicFilterChip(
                                    selected = settings.catalogSourceMode == mode,
                                    onClick = { viewModel.setCatalogSourceMode(mode) },
                                    label = mode.title
                                )
                            }
                        }

                        if (settings.catalogSourceMode == CatalogSourceMode.TMDB_TORZNAB) {
                            OutlinedTextField(
                                value = tmdbKeyInput,
                                onValueChange = { tmdbKeyInput = it },
                                label = { Text("TMDB API Key (v3)") },
                                singleLine = true,
                                shape = shapeTokens.control,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = torznabUrlInput,
                                onValueChange = { torznabUrlInput = it },
                                label = { Text("Torznab / JacRed Endpoint URL") },
                                singleLine = true,
                                shape = shapeTokens.control,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = torznabKeyInput,
                                onValueChange = { torznabKeyInput = it },
                                label = { Text("Индексатор API Key") },
                                singleLine = true,
                                shape = shapeTokens.control,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    viewModel.saveTmdbConfig(tmdbKeyInput, torznabUrlInput, torznabKeyInput)
                                },
                                shape = shapeTokens.control,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Применить параметры TMDB/Torznab")
                            }
                        } else {
                            OutlinedTextField(
                                value = torznabUrlInput,
                                onValueChange = { torznabUrlInput = it },
                                label = { Text("Резервный индексатор (JacRed / Torznab URL)") },
                                singleLine = true,
                                shape = shapeTokens.control,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = torznabKeyInput,
                                onValueChange = { torznabKeyInput = it },
                                label = { Text("API Key индексатора (опционально)") },
                                singleLine = true,
                                shape = shapeTokens.control,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    viewModel.saveBackupIndexer(torznabUrlInput, torznabKeyInput)
                                },
                                shape = shapeTokens.control,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text("Сохранить индексатор")
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenSourceInspector,
                            shape = shapeTokens.control,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Инспектор источников и диагностика парсера")
                        }
                    }
                }

                // Appearance
                SettingsGroup("Оформление") {
                    SettingToggleRow(
                        title = "Динамические цвета системы",
                        subtitle = when {
                            Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> "Доступно на Android 12 и выше"
                            settings.dynamicColorEnabled -> "Включено · акценты системы поверх фона #111219"
                            else -> "Выключено · палитра Cinematic Expressive"
                        },
                        checked = settings.dynamicColorEnabled,
                        onCheckedChange = viewModel::setDynamicColor
                    )
                }

                // Local JSON Backup
                SettingsGroup("Локальный бэкап библиотеки и прогресса") {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Сохранение избранного, папок, истории и просмотренных серий в JSON-файл без облачных аккаунтов.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { exportLauncher.launch("openstream_library_backup.json") },
                                shape = shapeTokens.control,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Экспорт JSON")
                            }
                            OutlinedButton(
                                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                shape = shapeTokens.control,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                            ) {
                                Text("Импорт JSON")
                            }
                        }
                    }
                }

                // Updates (OTA via GitHub Releases)
                SettingsGroup("Обновления") {
                    Surface(
                        onClick = viewModel::checkForUpdates,
                        enabled = !state.isCheckingUpdates,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 60.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Проверить обновления",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Текущая версия: ${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (state.isCheckingUpdates) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.SystemUpdate,
                                    contentDescription = "Проверить обновления",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    GroupDivider()
                    SettingToggleRow(
                        title = "Проверять обновления при запуске",
                        subtitle = if (settings.autoCheckUpdatesEnabled) {
                            "Включено · тихая проверка раз в сутки"
                        } else {
                            "Выключено"
                        },
                        checked = settings.autoCheckUpdatesEnabled,
                        onCheckedChange = viewModel::setAutoCheckUpdatesEnabled
                    )
                }

                // 6. Home sections constructor
                HomeSectionsSettingsGroup(
                    sections = state.homeSections,
                    onToggle = viewModel::toggleHomeSection,
                    onMoveUp = viewModel::moveHomeSectionUp,
                    onMoveDown = viewModel::moveHomeSectionDown,
                    onReset = viewModel::resetHomeSections
                )

                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }

    state.updateCheckResult?.let { result ->
        AppUpdateDialog(
            result = result,
            downloadState = state.updateDownloadState,
            onDismiss = viewModel::dismissUpdateDialog,
            onRetry = viewModel::checkForUpdates,
            onDownloadAndInstall = { update ->
                viewModel.downloadAndInstallUpdate(context, update)
            },
            onCancelDownload = viewModel::cancelUpdateDownload,
            onInstallReady = { filePath ->
                viewModel.installDownloadedUpdate(context, filePath)
            },
            onSnooze24h = viewModel::snoozeUpdateFor24Hours,
            onOpenGitHub = { url ->
                context.safeStartActivity(
                    intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                    errorMessage = "Не удалось открыть браузер"
                )
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val layoutMetrics = LocalWindowLayoutMetrics.current
    val spacing = LocalOpenStreamSpacing.current

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.Toast -> {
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
                        text = "Настройка Главной",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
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
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = layoutMetrics.horizontalPadding, vertical = spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                HomeSectionsSettingsGroup(
                    sections = state.homeSections,
                    onToggle = viewModel::toggleHomeSection,
                    onMoveUp = viewModel::moveHomeSectionUp,
                    onMoveDown = viewModel::moveHomeSectionDown,
                    onReset = viewModel::resetHomeSections
                )
                Spacer(modifier = Modifier.height(spacing.lg))
            }
        }
    }
}

@Composable
private fun HomeSectionsSettingsGroup(
    sections: List<HomeSectionConfig>,
    onToggle: (HomeSectionId, Boolean) -> Unit,
    onMoveUp: (HomeSectionId) -> Unit,
    onMoveDown: (HomeSectionId) -> Unit,
    onReset: () -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Настройка Главной",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            TextButton(onClick = onReset) {
                Text("Сбросить порядок")
            }
        }
        Surface(
            shape = shapeTokens.card,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                sections.forEachIndexed { idx, cfg ->
                    if (idx > 0) GroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = cfg.id.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (cfg.enabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        IconButton(
                            onClick = { onMoveUp(cfg.id) },
                            enabled = idx > 0
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowUp,
                                contentDescription = "Выше"
                            )
                        }
                        IconButton(
                            onClick = { onMoveDown(cfg.id) },
                            enabled = idx < sections.lastIndex
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Ниже"
                            )
                        }
                        Switch(
                            checked = cfg.enabled,
                            onCheckedChange = { onToggle(cfg.id, it) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Surface(
            shape = shapeTokens.card,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        onClick = { onCheckedChange(!checked) },
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppUpdateDialog(
    result: AppUpdateCheckResult,
    downloadState: UpdateDownloadState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onDownloadAndInstall: (AppUpdateCheckResult.UpdateAvailable) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: (String) -> Unit,
    onSnooze24h: () -> Unit,
    onOpenGitHub: (String) -> Unit
) {
    val shapeTokens = LocalOpenStreamShapeTokens.current
    var currentChangelogExpanded by remember(result) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (downloadState !is UpdateDownloadState.Downloading) onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Обновление",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            when (result) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = shapeTokens.chip,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} → v${result.latestVersion}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        val metaParts = buildList {
                            formatReleaseDate(result.publishedAt)?.let { add("Дата: $it") }
                            if (result.apkSizeBytes > 0L) {
                                add("APK: ${formatApkSize(result.apkSizeBytes)}")
                            }
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (result.changelogBlocks.isNotEmpty()) {
                            Text(
                                text = "Что нового",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Surface(
                                shape = shapeTokens.control,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    ChangelogBlocksView(blocks = result.changelogBlocks)
                                }
                            }
                        }

                        when (downloadState) {
                            is UpdateDownloadState.Downloading -> {
                                val pctText = downloadState.progress?.let {
                                    "${(it * 100f).roundToInt()}%"
                                }
                                val sizeText = if (downloadState.totalBytes > 0L) {
                                    "${formatApkSize(downloadState.downloadedBytes)} / ${formatApkSize(downloadState.totalBytes)}"
                                } else {
                                    formatApkSize(downloadState.downloadedBytes)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val progressValue = downloadState.progress
                                    if (progressValue != null) {
                                        LinearProgressIndicator(
                                            progress = { progressValue },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = listOfNotNull("Загрузка…", sizeText, pctText)
                                                .joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            is UpdateDownloadState.ReadyToInstall -> {
                                Text(
                                    text = "APK загружен и готов к установке.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            is UpdateDownloadState.Error -> {
                                Text(
                                    text = downloadState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            UpdateDownloadState.Idle -> Unit
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(onClick = onSnooze24h) {
                                Text("Отложить на 24 часа")
                            }
                            TextButton(onClick = { onOpenGitHub(result.releasePageUrl) }) {
                                Text("Открыть на GitHub")
                            }
                        }
                    }
                }

                is AppUpdateCheckResult.UpToDate -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Установлена последняя версия (${result.currentVersion})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (result.currentChangelog.isNotEmpty()) {
                            Surface(
                                shape = shapeTokens.control,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                currentChangelogExpanded = !currentChangelogExpanded
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Изменения текущей версии",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Icon(
                                            imageVector = if (currentChangelogExpanded) {
                                                Icons.Outlined.ExpandLess
                                            } else {
                                                Icons.Outlined.ExpandMore
                                            },
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (currentChangelogExpanded) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 200.dp)
                                                .verticalScroll(rememberScrollState())
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            ChangelogBlocksView(blocks = result.currentChangelog)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                is AppUpdateCheckResult.Error -> {
                    Text(
                        text = result.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            when (result) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    when (downloadState) {
                        is UpdateDownloadState.Downloading -> {
                            OutlinedButton(
                                onClick = onCancelDownload,
                                shape = shapeTokens.control
                            ) {
                                Text("Отмена")
                            }
                        }

                        is UpdateDownloadState.ReadyToInstall -> {
                            Button(
                                onClick = { onInstallReady(downloadState.filePath) },
                                shape = shapeTokens.control
                            ) {
                                Text("Установить")
                            }
                        }

                        else -> {
                            if (result.apkUrl.isNotBlank()) {
                                Button(
                                    onClick = { onDownloadAndInstall(result) },
                                    shape = shapeTokens.control
                                ) {
                                    Text("Скачать и установить")
                                }
                            } else {
                                Button(
                                    onClick = { onOpenGitHub(result.releasePageUrl) },
                                    shape = shapeTokens.control
                                ) {
                                    Text("Открыть на GitHub")
                                }
                            }
                        }
                    }
                }

                is AppUpdateCheckResult.UpToDate -> {
                    Button(
                        onClick = onDismiss,
                        shape = shapeTokens.control
                    ) {
                        Text("Закрыть")
                    }
                }

                is AppUpdateCheckResult.Error -> {
                    Button(
                        onClick = onRetry,
                        shape = shapeTokens.control
                    ) {
                        Text("Повторить")
                    }
                }
            }
        },
        dismissButton = {
            when (result) {
                is AppUpdateCheckResult.Error -> {
                    TextButton(onClick = onDismiss) {
                        Text("Закрыть")
                    }
                }

                is AppUpdateCheckResult.UpdateAvailable -> {
                    if (downloadState !is UpdateDownloadState.Downloading) {
                        TextButton(onClick = onDismiss) {
                            Text("Закрыть")
                        }
                    }
                }

                is AppUpdateCheckResult.UpToDate -> Unit
            }
        }
    )
}

@Composable
private fun ChangelogBlocksView(blocks: List<ChangelogBlock>) {
    blocks.forEach { block ->
        when (block) {
            is ChangelogBlock.Heading -> {
                Text(
                    text = block.text,
                    style = if (block.level <= 2) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.labelLarge
                    },
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            is ChangelogBlock.Bullet -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            is ChangelogBlock.Paragraph -> {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatApkSize(bytes: Long): String {
    if (bytes <= 0L) return "0 КБ"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f МБ", mb)
    } else {
        String.format(Locale.US, "%.0f КБ", bytes / 1024.0)
    }
}

private fun formatReleaseDate(isoTimestamp: String): String? {
    val clean = isoTimestamp.trim()
    if (clean.isEmpty()) return null
    val parsed = runCatching {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        parser.parse(clean)
    }.getOrNull()
    return if (parsed != null) {
        SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(parsed)
    } else {
        clean.substringBefore('T').takeIf { it.isNotBlank() }
    }
}
