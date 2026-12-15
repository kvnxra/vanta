package org.openstream.player.ui.screens.settings

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import org.openstream.player.core.model.DeviceIdStrategy
import org.openstream.player.data.local.DecoderPreference
import org.openstream.player.data.network.DohDnsResolver
import org.openstream.player.data.network.DohMode
import org.openstream.player.data.repository.CatalogSourceMode
import org.openstream.player.data.torrserver.TorrServeStatus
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

    var extUrlInput by remember(settings.externalTorrServerUrl) {
        mutableStateOf(settings.externalTorrServerUrl)
    }
    var tmdbKeyInput by remember(settings.tmdbApiKey) { mutableStateOf(settings.tmdbApiKey) }
    var torznabUrlInput by remember(settings.torznabUrl) { mutableStateOf(settings.torznabUrl) }
    var torznabKeyInput by remember(settings.torznabApiKey) { mutableStateOf(settings.torznabApiKey) }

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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Player Section
            SettingsSectionCard("Видеоплеер") {
                SettingToggleRow(
                    title = "Открывать во внешнем плеере",
                    subtitle = "Передача ссылки через ACTION_VIEW с сохранением позиции",
                    checked = settings.useExternalPlayer,
                    onCheckedChange = viewModel::setUseExternalPlayer
                )
                SettingToggleRow(
                    title = "Автопропуск рекламы (Collaps)",
                    subtitle = "Пропуск фрагментов adSkips с интервалом 300 мс",
                    checked = settings.autoSkipAds,
                    onCheckedChange = viewModel::setAutoSkipAds
                )
                Text("Режим декодирования NextLib FFmpeg", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecoderPreference.entries.forEach { pref ->
                        FilterChip(
                            selected = settings.decoderPreference == pref,
                            onClick = { viewModel.setDecoderPreference(pref) },
                            label = { Text(pref.title) }
                        )
                    }
                }
            }

            // TorrServer Section
            SettingsSectionCard("TorrServer") {
                SettingToggleRow(
                    title = "Использовать внешний TorrServer",
                    subtitle = if (settings.useExternalTorrServer) {
                        "Удалённый сервер"
                    } else {
                        "Встроенный libtorrserver.so на 127.0.0.1:8091"
                    },
                    checked = settings.useExternalTorrServer,
                    onCheckedChange = viewModel::setUseExternalTorrServer
                )

                if (settings.useExternalTorrServer) {
                    OutlinedTextField(
                        value = extUrlInput,
                        onValueChange = { extUrlInput = it },
                        label = { Text("URL внешнего TorrServer") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(onClick = { viewModel.testExternalTorrServer(extUrlInput) }) {
                            Text("Проверить /echo")
                        }
                        state.externalPingResult?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    val statusLabel = when (val st = state.torrStatus) {
                        TorrServeStatus.Stopped -> "Остановлен"
                        TorrServeStatus.Starting -> "Запуск..."
                        is TorrServeStatus.Running -> "Работает (${st.baseUrl})"
                        TorrServeStatus.BinaryMissing -> "Бинарник libtorrserver.so не встроен"
                        is TorrServeStatus.Error -> "Ошибка: ${st.message}"
                    }
                    Text(
                        text = "Статус: $statusLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::startLocalTorrServer) {
                            Text("Запустить")
                        }
                        OutlinedButton(onClick = viewModel::stopLocalTorrServer) {
                            Text("Остановить")
                        }
                    }
                }

                Text(
                    text = "Буфер TorrServer: ${settings.torrBufferSizeMb} МБ (макс. $maxBuffer МБ для ОЗУ устройства)",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = settings.torrBufferSizeMb.toFloat().coerceIn(32f, maxBuffer.toFloat()),
                    onValueChange = { viewModel.setTorrBufferSizeMb(it.roundToInt()) },
                    valueRange = 32f..maxBuffer.toFloat()
                )
            }

            // Content Filters
            SettingsSectionCard("Фильтры контента") {
                SettingToggleRow(
                    title = "Скрывать экранки (TS / CAMRip)",
                    subtitle = "Исключать низкокачественные релизы из торрент-выдачи",
                    checked = settings.hideScreenOnly,
                    onCheckedChange = viewModel::setHideScreenOnly
                )
                SettingToggleRow(
                    title = "Расширенная выборка торрентов",
                    subtitle = "Передавать premium=true и X-Device-Id при поиске раздач",
                    checked = settings.extendedTorrentsEnabled,
                    onCheckedChange = viewModel::setExtendedTorrentsEnabled
                )
                Text("Возрастной ценз каталога", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null to "Без ограничений", 6 to "6+", 12 to "12+", 16 to "16+", 18 to "18+")
                        .forEach { (age, label) ->
                            FilterChip(
                                selected = settings.ageMinFilter == age,
                                onClick = { viewModel.setAgeMinFilter(age) },
                                label = { Text(label) }
                            )
                        }
                }
            }

            // Network, DoH, Mirrors & Session ID
            SettingsSectionCard("Сеть, зеркала и источники") {
                Text("DNS-over-HTTPS (DoH)", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DohMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.dohMode == mode,
                            onClick = { viewModel.setDohMode(mode) },
                            label = { Text(mode.title) }
                        )
                    }
                }

                Text("Зеркало каталога", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = settings.preferredMirror == null,
                        onClick = { viewModel.setPreferredMirror(null) },
                        label = { Text("Авто (Hedged)") }
                    )
                    DohDnsResolver.CATALOG_HOSTS.forEach { host ->
                        FilterChip(
                            selected = settings.preferredMirror == host,
                            onClick = { viewModel.setPreferredMirror(host) },
                            label = { Text(host) }
                        )
                    }
                }

                Text("Стратегия X-Device-Id", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        DeviceIdStrategy.PER_SESSION_UUID to "UUID на сессию",
                        DeviceIdStrategy.ROTATE_ON_RETRY to "Менять при повторе",
                        DeviceIdStrategy.PERSISTENT_RANDOM to "Постоянный"
                    ).forEach { (st, label) ->
                        FilterChip(
                            selected = settings.deviceIdStrategy == st,
                            onClick = { viewModel.setDeviceIdStrategy(st) },
                            label = { Text(label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "ID: ${state.currentDeviceId.take(12)}...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = viewModel::rotateDeviceIdNow) {
                        Text("Новый UUID")
                    }
                }

                Text("Источник каталога (MediaRepository)", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CatalogSourceMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.catalogSourceMode == mode,
                            onClick = { viewModel.setCatalogSourceMode(mode) },
                            label = { Text(mode.title) }
                        )
                    }
                }
                if (settings.catalogSourceMode == CatalogSourceMode.TMDB_TORZNAB) {
                    OutlinedTextField(
                        value = tmdbKeyInput,
                        onValueChange = { tmdbKeyInput = it },
                        label = { Text("TMDB API Key (v3)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = torznabUrlInput,
                        onValueChange = { torznabUrlInput = it },
                        label = { Text("Torznab / JacRed Endpoint URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = torznabKeyInput,
                        onValueChange = { torznabKeyInput = it },
                        label = { Text("Индексатор API Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            viewModel.saveTmdbConfig(tmdbKeyInput, torznabUrlInput, torznabKeyInput)
                        }
                    ) {
                        Text("Применить параметры TMDB/Torznab")
                    }
                } else {
                    OutlinedTextField(
                        value = torznabUrlInput,
                        onValueChange = { torznabUrlInput = it },
                        label = { Text("Резервный индексатор (JacRed / Torznab URL)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = torznabKeyInput,
                        onValueChange = { torznabKeyInput = it },
                        label = { Text("API Key индексатора (опционально)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            viewModel.saveBackupIndexer(torznabUrlInput, torznabKeyInput)
                        }
                    ) {
                        Text("Сохранить индексатор")
                    }
                }

                OutlinedButton(
                    onClick = onOpenSourceInspector,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Инспектор источников и диагностика парсера")
                }
            }

            // Appearance
            SettingsSectionCard("Внешний вид (AMOLED)") {
                SettingToggleRow(
                    title = "Material You (динамические цвета)",
                    subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        "Системная палитра поверх AMOLED #000000"
                    } else {
                        "Доступно начиная с Android 12"
                    },
                    checked = settings.dynamicColorEnabled,
                    onCheckedChange = viewModel::setDynamicColor
                )
            }

            // Local JSON Backup
            SettingsSectionCard("Локальный бэкап библиотеки и прогресса") {
                Text(
                    text = "Сохранение избранного, папок, истории и просмотренных серий в JSON-файл без облачных аккаунтов.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { exportLauncher.launch("openstream_library_backup.json") },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Экспорт JSON")
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Импорт JSON")
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
