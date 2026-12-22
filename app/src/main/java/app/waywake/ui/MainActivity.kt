// SPDX-License-Identifier: AGPL-3.0-or-later
package app.waywake.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.waywake.BuildConfig
import app.waywake.WayWakeApp
import app.waywake.data.update.AppUpdater
import app.waywake.data.update.FlavorUpdateInstaller
import app.waywake.data.geo.GeoLinkParser
import app.waywake.data.geo.LocationFetcher
import app.waywake.data.geo.NominatimGeocoder
import app.waywake.data.geo.OfflineTileMath
import app.waywake.data.ski.OverpassSkiFetcher
import app.waywake.data.update.UpdateCheckResult
import app.waywake.data.update.UpdateRelease
import app.waywake.engine.AlarmScheduleController
import app.waywake.model.AppThemeMode
import app.waywake.model.GeoAlarmPreset
import app.waywake.model.LocationSample
import app.waywake.model.PresetTemplates
import app.waywake.model.SkiResort
import app.waywake.service.LocationAlarmService
import app.waywake.ui.components.MapLiftOverlay
import app.waywake.ui.components.OneUiSetupDialog
import app.waywake.ui.components.PermissionHelper
import app.waywake.ui.components.PermissionStatus
import app.waywake.ui.screens.AlarmEditorScreen
import app.waywake.ui.screens.HomeScreen
import app.waywake.ui.screens.OverviewMapScreen
import app.waywake.ui.screens.SettingsScreen
import app.waywake.ui.screens.SkiModeScreen
import app.waywake.ui.theme.GeoColors
import app.waywake.ui.theme.WayWakeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var permissionStatus by mutableStateOf(
        PermissionStatus(
            fineLocation = false,
            backgroundLocation = false,
            notifications = false,
            fullScreenIntent = false,
            exactAlarms = false,
            batteryUnrestricted = false
        )
    )

    private var editingPreset by mutableStateOf<GeoAlarmPreset?>(null)
    private var editingIsNew by mutableStateOf(false)
    private var pendingRingtoneUri by mutableStateOf<String?>(null)
    private var selectedTab by mutableIntStateOf(0)
    private var isLocating by mutableStateOf(false)
    private var showSetupDialog by mutableStateOf(false)

    // Snapshot of the last known location, only refreshed when the editor is
    // opened or the user explicitly asks for it. Never fed the 3 s GPS stream,
    // so ski-mode location ticks cause zero recompositions in the editor.
    private var editorInitialLocation by mutableStateOf<LocationSample?>(null)

    private var isLoadingLifts by mutableStateOf(false)
    private var liftLoadMessage by mutableStateOf<String?>(null)

    // Global Cloud Ski Catalog Sync (SkiRepository.cloudSyncMeta / syncGlobalCatalogFromCloud)
    private var isSyncingCloud by mutableStateOf(false)
    private var cloudSyncProgressCount by mutableIntStateOf(0)
    private var cloudSyncMessage by mutableStateOf<String?>(null)

    private var updateStatusText by mutableStateOf<String?>(null)
    private var isCheckingUpdate by mutableStateOf(false)
    private var pendingUpdateRelease by mutableStateOf<UpdateRelease?>(null)

    // Offline-Karten (Datenlayer: WayWakeApp.networkMonitor / offlineMapManager)
    private var offlineCacheBytes by mutableStateOf(0L)
    private var isDownloadingOfflineMaps by mutableStateOf(false)
    private var offlineDownloadProgress by mutableStateOf<String?>(null)
    private var isDownloadingResortMap by mutableStateOf(false)

    private val foregroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshPermissionsAndSync()
        if (permissionStatus.fineLocation && !permissionStatus.backgroundLocation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Toast.makeText(
                this,
                "Tipp: Erlaube noch 'Immer zulassen' für zuverlässiges Hintergrund-GPS.",
                Toast.LENGTH_LONG
            ).show()
        }
        refreshCurrentLocation()
    }

    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissionsAndSync()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissionsAndSync()
    }

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                pendingRingtoneUri = uri.toString()
            }
        }
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val repo = WayWakeApp.from(this).repository
            val json = repo.exportPresetsJson()
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                            out.flush()
                        }
                    }.isSuccess
                }
                Toast.makeText(
                    this@MainActivity,
                    if (ok) "Backup exportiert" else "Export fehlgeschlagen",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = contentResolver.openInputStream(uri)?.use { input ->
                            readBoundedUtf8(input, MAX_IMPORT_BYTES)
                        } ?: throw IllegalStateException("Datei konnte nicht gelesen werden")
                        WayWakeApp.from(this@MainActivity).repository.importPresetsJson(text)
                    }
                }
                result.fold(
                    onSuccess = { importResult ->
                        importResult.fold(
                            onSuccess = { count ->
                                AlarmScheduleController.sync(this@MainActivity)
                                Toast.makeText(
                                    this@MainActivity,
                                    "$count Preset(s) importiert",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onFailure = { error ->
                                Toast.makeText(
                                    this@MainActivity,
                                    "Import fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        )
                    },
                    onFailure = { error ->
                        Toast.makeText(
                            this@MainActivity,
                            "Import fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshPermissionsAndSync()
        refreshCurrentLocation()
        NominatimGeocoder.initCache(filesDir)
        refreshOfflineCacheBytes()

        val repo = WayWakeApp.from(this).repository

        handleIncomingIntent(intent)

        setContent {
            val presets by repo.presets.collectAsState()
            val liveState by repo.liveState.collectAsState()
            val settings by repo.settings.collectAsState()
            val history by repo.history.collectAsState()
            val skiRepo = WayWakeApp.from(this).skiRepository
            val skiConfig by skiRepo.config.collectAsState()
            val skiResorts by skiRepo.resorts.collectAsState()
            val cloudSyncMeta by skiRepo.cloudSyncMeta.collectAsState()
            val isOffline = !WayWakeApp.from(this).networkMonitor.isOnline.collectAsState().value
            val skiResortList = remember(skiResorts) { skiResorts.values.sortedBy { it.name } }
            val selectedResort = skiResorts[skiConfig.selectedResortId]
            val skiLiftOverlays = remember(selectedResort, skiConfig.isEnabled) {
                val resort = if (skiConfig.isEnabled) selectedResort else null
                resort?.lifts.orEmpty().map { lift ->
                    MapLiftOverlay(
                        id = lift.id,
                        name = lift.name,
                        bottomLat = lift.bottomLat,
                        bottomLon = lift.bottomLon,
                        topLat = lift.topLat,
                        topLon = lift.topLon,
                        isGondolaOrCable = lift.isEnclosed
                    )
                }
            }
            val snackbarHostState = remember { SnackbarHostState() }
            val snackbarScope = rememberCoroutineScope()

            val isDark = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }
            LaunchedEffect(isDark) {
                val controller = WindowInsetsControllerCompat(
                    this@MainActivity.window,
                    this@MainActivity.window.decorView
                )
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
            LaunchedEffect(settings.onboardingCompleted, permissionStatus.allCoreGranted) {
                if (!settings.onboardingCompleted && !permissionStatus.allCoreGranted) {
                    showSetupDialog = true
                }
            }
            LaunchedEffect(selectedTab) {
                if (selectedTab == 3) refreshOfflineCacheBytes()
            }

            WayWakeTheme(themeMode = settings.themeMode) {
                val activeEditor = editingPreset
                if (activeEditor != null) {
                    AlarmEditorScreen(
                        initialPreset = activeEditor,
                        isNew = editingIsNew,
                        userLocation = editorInitialLocation,
                        selectedRingtoneUri = pendingRingtoneUri,
                        onPickRingtone = { currentUri -> openRingtonePicker(currentUri) },
                        onTestAlarm = { preset -> triggerTestAlarm(preset) },
                        onSave = { saved ->
                            val armedOnExit = repo.upsertPresetSmart(saved)
                            editingPreset = null
                            pendingRingtoneUri = null
                            AlarmScheduleController.sync(this)
                            if (saved.isEnabled && !permissionStatus.fineLocation) {
                                showSetupDialog = true
                            }
                            if (armedOnExit) {
                                snackbarScope.launch {
                                    snackbarHostState.showSnackbar(
                                        "Du bist schon im Bereich – Alarm wird scharf, sobald du ihn verlässt"
                                    )
                                }
                            } else {
                                Toast.makeText(this, "Preset gespeichert", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onCancel = {
                            editingPreset = null
                            pendingRingtoneUri = null
                        },
                        onRequestCurrentLocation = {
                            refreshCurrentLocation { sample -> editorInitialLocation = sample }
                        },
                        isLocating = isLocating,
                        darkTiles = isDark && settings.darkMapTiles,
                        isOffline = isOffline,
                        onSaveAreaOffline = { lat, lon, radius -> saveAreaOffline(lat, lon, radius) }
                    )
                } else {
                    MainTabsScaffold(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        snackbarHostState = snackbarHostState,
                        homeContent = {
                            HomeScreen(
                                presets = presets,
                                liveState = liveState,
                                permissionStatus = permissionStatus,
                                onTogglePreset = { id, enabled ->
                                    val armedOnExit = repo.togglePresetSmart(id, enabled)
                                    AlarmScheduleController.sync(this)
                                    if (enabled && !permissionStatus.fineLocation) {
                                        showSetupDialog = true
                                    }
                                    if (armedOnExit) {
                                        snackbarScope.launch {
                                            snackbarHostState.showSnackbar(
                                                "Du bist schon im Bereich – Alarm wird scharf, sobald du ihn verlässt"
                                            )
                                        }
                                    }
                                },
                                onDisableAll = {
                                    repo.disableAllPresets()
                                    AlarmScheduleController.sync(this)
                                    Toast.makeText(this, "Alle Alarme pausiert", Toast.LENGTH_SHORT).show()
                                },
                                onEditPreset = { preset ->
                                    pendingRingtoneUri = preset.ringtoneUri
                                    editingIsNew = false
                                    editorInitialLocation = liveState.lastLocation
                                    editingPreset = preset
                                },
                                onDuplicatePreset = { id ->
                                    repo.duplicatePreset(id)
                                    Toast.makeText(this, "Kopie erstellt", Toast.LENGTH_SHORT).show()
                                },
                                onTogglePin = { id -> repo.togglePin(id) },
                                onDeletePreset = { id ->
                                    val deleted = repo.getPresetById(id)
                                    repo.deletePreset(id)
                                    AlarmScheduleController.sync(this)
                                    if (deleted != null) {
                                        snackbarScope.launch {
                                            val result = snackbarHostState.showSnackbar(
                                                message = "Preset gelöscht",
                                                actionLabel = "Rückgängig",
                                                duration = SnackbarDuration.Long
                                            )
                                            if (result == SnackbarResult.ActionPerformed) {
                                                repo.restorePreset(deleted)
                                                AlarmScheduleController.sync(this@MainActivity)
                                            }
                                        }
                                    }
                                },
                                onResetPresetState = { id ->
                                    repo.resetPresetRuntimeState(id)
                                    AlarmScheduleController.sync(this)
                                    Toast.makeText(this, "Zone neu scharfgeschaltet", Toast.LENGTH_SHORT).show()
                                },
                                onTestPreset = { preset -> triggerTestAlarm(preset) },
                                onCreateNew = {
                                    val loc = liveState.lastLocation
                                    val base = GeoAlarmPreset(
                                        latitude = loc?.latitude ?: 48.137154,
                                        longitude = loc?.longitude ?: 11.576124
                                    )
                                    pendingRingtoneUri = null
                                    editingIsNew = true
                                    editorInitialLocation = loc
                                    editingPreset = base
                                },
                                onApplyTemplate = { template ->
                                    editorInitialLocation = liveState.lastLocation
                                    applyTemplate(
                                        template,
                                        liveState.lastLocation?.latitude,
                                        liveState.lastLocation?.longitude
                                    )
                                },
                                onFixPermissions = { runSmartPermissionFix() },
                                onToggleProfileGroup = { group, enabled ->
                                    repo.toggleProfileGroup(group, enabled)
                                    AlarmScheduleController.sync(this)
                                    Toast.makeText(
                                        this,
                                        if (enabled) "Gruppe '$group' aktiviert" else "Gruppe '$group' pausiert",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onSimulatePreset = { preset -> startSimulation(preset) },
                                onStopSimulation = { stopSimulation() },
                                skiActiveResortName = if (skiConfig.isEnabled) {
                                    selectedResort?.name ?: "Ski-Modus"
                                } else {
                                    null
                                },
                                onOpenSkiMode = { selectedTab = 1 },
                                isOffline = isOffline
                            )
                        },
                        skiContent = {
                            SkiModeScreen(
                                config = skiConfig,
                                resorts = skiResortList,
                                selectedResort = selectedResort,
                                liveStatus = liveState.skiStatus,
                                isLoadingLifts = isLoadingLifts,
                                liftLoadMessage = liftLoadMessage,
                                userLocation = liveState.lastLocation,
                                cloudSyncMeta = cloudSyncMeta,
                                isSyncingCloud = isSyncingCloud,
                                cloudSyncProgressCount = cloudSyncProgressCount,
                                cloudSyncMessage = cloudSyncMessage,
                                onToggleEnabled = { enabled ->
                                    skiRepo.updateConfig { it.copy(isEnabled = enabled) }
                                    AlarmScheduleController.sync(this)
                                },
                                onSelectResort = { resortId ->
                                    skiRepo.selectResort(resortId)
                                    AlarmScheduleController.sync(this)
                                    // 1-Tap Auto-Load: Gebiet ohne Lifte direkt im
                                    // Hintergrund laden -> sofort offline-bereit
                                    val resort = skiRepo.resorts.value[resortId]
                                    if (resort != null && resort.lifts.isEmpty() && !isLoadingLifts) {
                                        refreshResortLifts(resort, notifyOffline = false)
                                    }
                                },
                                onRefreshResortLifts = { resort -> refreshResortLifts(resort) },
                                onSearchOnlineResort = { query -> searchOnlineResort(query) },
                                onUpdateConfig = { transform ->
                                    skiRepo.updateConfig(transform)
                                    AlarmScheduleController.sync(this)
                                },
                                onSimulateUphill = { startSkiSimulation(uphill = true) },
                                onSimulateDownhill = { startSkiSimulation(uphill = false) },
                                onOpenMapTab = { selectedTab = 2 },
                                onSyncGlobalCloud = { syncGlobalCloudCatalog() },
                                isOffline = isOffline,
                                isDownloadingResortMap = isDownloadingResortMap,
                                onDownloadResortMap = { resort -> downloadResortMap(resort) }
                            )
                        },
                        mapContent = {
                            OverviewMapScreen(
                                presets = presets,
                                liveState = liveState,
                                onTogglePreset = { id, enabled ->
                                    val armedOnExit = repo.togglePresetSmart(id, enabled)
                                    AlarmScheduleController.sync(this)
                                    if (enabled && !permissionStatus.fineLocation) {
                                        showSetupDialog = true
                                    }
                                    if (armedOnExit) {
                                        snackbarScope.launch {
                                            snackbarHostState.showSnackbar(
                                                "Du bist schon im Bereich – Alarm wird scharf, sobald du ihn verlässt"
                                            )
                                        }
                                    }
                                },
                                onEditPreset = { preset ->
                                    pendingRingtoneUri = preset.ringtoneUri
                                    editingIsNew = false
                                    editorInitialLocation = liveState.lastLocation
                                    editingPreset = preset
                                },
                                onRefreshLocation = { refreshCurrentLocation() },
                                isLocating = isLocating,
                                darkTiles = isDark && settings.darkMapTiles,
                                skiLifts = skiLiftOverlays,
                                skiAlertRadiusMeters = skiConfig.alertRadiusMeters
                            )
                        },
                        settingsContent = {
                            SettingsScreen(
                                settings = settings,
                                permissionStatus = permissionStatus,
                                history = history,
                                onUpdateSettings = { updated ->
                                    repo.updateSettings(updated)
                                    AlarmScheduleController.sync(this)
                                },
                                onRequestLocation = { requestForegroundLocation() },
                                onRequestBackgroundLocation = { requestBackgroundLocation() },
                                onRequestNotifications = { requestNotifications() },
                                onOpenFullScreenSettings = { PermissionHelper.openFullScreenIntentSettings(this) },
                                onOpenExactAlarmSettings = { PermissionHelper.openExactAlarmSettings(this) },
                                onOpenBatterySettings = { PermissionHelper.openBatteryOptimizationSettings(this) },
                                onTestAlarm = { triggerTestAlarm(null) },
                                onResetAllStates = {
                                    repo.resetAllRuntimeStates()
                                    AlarmScheduleController.sync(this)
                                    Toast.makeText(this, "Alle Zonen neu scharfgeschaltet", Toast.LENGTH_SHORT).show()
                                },
                                onExportBackup = {
                                    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
                                    runCatching {
                                        exportBackupLauncher.launch("waywake_backup_$timestamp.json")
                                    }.onFailure {
                                        Toast.makeText(this, "Export konnte nicht gestartet werden", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onImportBackup = {
                                    runCatching {
                                        importBackupLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                                    }.onFailure {
                                        Toast.makeText(this, "Import konnte nicht gestartet werden", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onClearHistory = {
                                    repo.clearHistory()
                                    Toast.makeText(this, "Verlauf geleert", Toast.LENGTH_SHORT).show()
                                },
                                onOpenSetupWizard = { showSetupDialog = true },
                                updateStatusText = updateStatusText,
                                isCheckingUpdate = isCheckingUpdate,
                                updateRepoSlug = settings.updateRepoSlug,
                                onUpdateRepoSlugChange = { slug ->
                                    repo.updateSettings(repo.settings.value.copy(updateRepoSlug = slug))
                                },
                                onCheckForUpdates = { checkForUpdates() },
                                availableUpdateVersion = pendingUpdateRelease?.versionName,
                                onInstallUpdate = { installPendingUpdate() },
                                inAppUpdaterSupported = FlavorUpdateInstaller.supportsInAppInstall,
                                offlineCacheBytes = offlineCacheBytes,
                                isDownloadingOfflineMaps = isDownloadingOfflineMaps,
                                offlineDownloadProgress = offlineDownloadProgress,
                                onDownloadAllOfflineMaps = { downloadAllOfflineMaps() },
                                onClearOfflineMaps = { clearOfflineMaps() }
                            )
                        }
                    )
                }

                if (showSetupDialog) {
                    OneUiSetupDialog(
                        status = permissionStatus,
                        onRequestLocation = { requestForegroundLocation() },
                        onRequestBackgroundLocation = { requestBackgroundLocation() },
                        onRequestNotifications = { requestNotifications() },
                        onOpenFullScreenSettings = { PermissionHelper.openFullScreenIntentSettings(this) },
                        onOpenBatterySettings = { PermissionHelper.openBatteryOptimizationSettings(this) },
                        onDismiss = {
                            showSetupDialog = false
                            val currentSettings = repo.settings.value
                            if (!currentSettings.onboardingCompleted) {
                                repo.updateSettings(currentSettings.copy(onboardingCompleted = true))
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionsAndSync()
        refreshCurrentLocation()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    /** Handles geo: VIEW links and text/plain SEND shares via [GeoLinkParser]. */
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val rawText = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        val parsed = GeoLinkParser.parse(rawText) ?: return

        val lat = parsed.latitude
        val lon = parsed.longitude
        if (lat != null && lon != null) {
            openEditorForSharedPlace(lat, lon, parsed.label, null)
        } else if (!parsed.searchQuery.isNullOrBlank()) {
            lifecycleScope.launch {
                val topResult = NominatimGeocoder.search(parsed.searchQuery).firstOrNull()
                if (topResult != null) {
                    openEditorForSharedPlace(
                        latitude = topResult.latitude,
                        longitude = topResult.longitude,
                        name = topResult.shortName,
                        subtitle = topResult.displayName.substringAfter(",").trim().take(60)
                    )
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Ort nicht gefunden – bitte Schreibweise oder Internetverbindung prüfen",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun openEditorForSharedPlace(
        latitude: Double,
        longitude: Double,
        name: String?,
        subtitle: String?
    ) {
        pendingRingtoneUri = null
        editingIsNew = true
        editorInitialLocation = WayWakeApp.from(this).repository.liveState.value.lastLocation
        editingPreset = GeoAlarmPreset(
            latitude = latitude,
            longitude = longitude,
            name = name?.trim()?.take(80) ?: "",
            subtitle = subtitle?.trim()?.take(120) ?: ""
        )
    }

    private fun refreshPermissionsAndSync() {
        permissionStatus = PermissionHelper.checkAll(this)
        AlarmScheduleController.sync(this)
    }

    private fun refreshCurrentLocation(onLocation: ((LocationSample?) -> Unit)? = null) {
        if (!AlarmScheduleController.hasLocationPermission(this)) {
            onLocation?.invoke(null)
            return
        }
        if (isLocating) return
        isLocating = true
        LocationFetcher.fetchCurrentLocation(this) { sample ->
            isLocating = false
            onLocation?.invoke(sample)
        }
    }

    private fun applyTemplate(template: PresetTemplates.Template, lat: Double?, lon: Double?) {
        val created = template.create(lat ?: 48.137154, lon ?: 11.576124)
        pendingRingtoneUri = created.ringtoneUri
        editingIsNew = true
        editingPreset = created
    }

    private fun runSmartPermissionFix() {
        when {
            !permissionStatus.fineLocation -> requestForegroundLocation()
            !permissionStatus.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> requestNotifications()
            !permissionStatus.backgroundLocation -> requestBackgroundLocation()
            !permissionStatus.fullScreenIntent -> PermissionHelper.openFullScreenIntentSettings(this)
            !permissionStatus.batteryUnrestricted -> PermissionHelper.openBatteryOptimizationSettings(this)
            else -> selectedTab = 3
        }
    }

    private fun requestForegroundLocation() {
        foregroundLocationLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    private fun requestBackgroundLocation() {
        if (!permissionStatus.fineLocation) {
            requestForegroundLocation()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openRingtonePicker(currentUri: String?) {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Weckton für WayWake wählen")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            if (!currentUri.isNullOrBlank()) {
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(currentUri))
            }
        }
        runCatching { ringtonePickerLauncher.launch(intent) }.onFailure {
            Toast.makeText(this, "Klingelton-Auswahl konnte nicht geöffnet werden", Toast.LENGTH_SHORT).show()
        }
    }

    private fun triggerTestAlarm(preset: GeoAlarmPreset?) {
        runCatching {
            LocationAlarmService.triggerTestAlarmDirect(this, preset)
        }.onFailure {
            Toast.makeText(this, "Test-Alarm konnte nicht gestartet werden", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startSimulation(preset: GeoAlarmPreset) {
        val intent = Intent(this, LocationAlarmService::class.java).apply {
            action = LocationAlarmService.ACTION_START_SIMULATION
            putExtra(AlarmScheduleController.EXTRA_PRESET_ID, preset.id)
        }
        val started = runCatching {
            if (AlarmScheduleController.hasLocationPermission(this)) {
                ContextCompat.startForegroundService(this, intent)
            } else {
                startService(intent)
            }
        }.isSuccess
        if (!started) {
            val fallbackOk = runCatching { startService(intent) }.isSuccess
            if (!fallbackOk) {
                Toast.makeText(this, "Simulation konnte nicht gestartet werden", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun stopSimulation() {
        val intent = Intent(this, LocationAlarmService::class.java).apply {
            action = LocationAlarmService.ACTION_STOP_SIMULATION
        }
        runCatching { startService(intent) }.onFailure {
            Toast.makeText(this, "Simulation konnte nicht gestoppt werden", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startSkiSimulation(uphill: Boolean) {
        val intent = Intent(this, LocationAlarmService::class.java).apply {
            action = if (uphill) {
                LocationAlarmService.ACTION_START_SKI_SIMULATION_UP
            } else {
                LocationAlarmService.ACTION_START_SKI_SIMULATION_DOWN
            }
        }
        val started = runCatching {
            if (AlarmScheduleController.hasLocationPermission(this)) {
                ContextCompat.startForegroundService(this, intent)
            } else {
                startService(intent)
            }
        }.isSuccess
        if (!started) {
            Toast.makeText(this, "Ski-Simulation konnte nicht gestartet werden", Toast.LENGTH_SHORT).show()
        }
    }

    /** Reloads the lift list of [resort] from the public Overpass API. */
    private fun refreshResortLifts(resort: SkiResort, notifyOffline: Boolean = true) {
        if (isOfflineNow()) {
            if (notifyOffline) showOfflineToast()
            return
        }
        val skiRepo = WayWakeApp.from(this).skiRepository
        isLoadingLifts = true
        liftLoadMessage = "Lifte werden über Overpass geladen..."
        lifecycleScope.launch {
            val result = OverpassSkiFetcher.fetchLiftsForResort(resort)
            isLoadingLifts = false
            result.fold(
                onSuccess = { lifts ->
                    skiRepo.cacheResortLifts(resort.id, lifts)
                    liftLoadMessage = if (lifts.isEmpty()) {
                        "Keine Lifte in der Bounding Box gefunden."
                    } else {
                        "${lifts.size} Lifte geladen (Overpass)."
                    }
                },
                onFailure = { error ->
                    liftLoadMessage = "Overpass fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}"
                }
            )
        }
    }

    /**
     * Synchronizes the global cloud ski resort catalog (2.400+ resorts)
     * via [app.waywake.data.ski.SkiRepository.syncGlobalCatalogFromCloud].
     * The blocking call runs on Dispatchers.IO; progress callbacks hop back
     * to the Main thread before touching Compose state.
     */
    private fun syncGlobalCloudCatalog() {
        if (isSyncingCloud) return
        if (isOfflineNow()) {
            showOfflineToast()
            return
        }
        val skiRepo = WayWakeApp.from(this).skiRepository
        isSyncingCloud = true
        cloudSyncProgressCount = 0
        cloudSyncMessage = "Cloud-Katalog wird synchronisiert..."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                skiRepo.syncGlobalCatalogFromCloud { count ->
                    // onProgress may fire on an IO thread -> Main für Compose-State
                    lifecycleScope.launch(Dispatchers.Main) {
                        cloudSyncProgressCount = count
                    }
                }
            }
            isSyncingCloud = false
            result.fold(
                onSuccess = { count ->
                    cloudSyncProgressCount = count
                    cloudSyncMessage = "Cloud-Sync fertig: $count Skigebiete synchronisiert."
                    Toast.makeText(
                        this@MainActivity,
                        "Cloud-Sync: $count Skigebiete geladen",
                        Toast.LENGTH_LONG
                    ).show()
                },
                onFailure = { error ->
                    cloudSyncMessage = "Cloud-Sync fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}"
                    Toast.makeText(
                        this@MainActivity,
                        "Cloud-Sync fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }

    /**
     * Online search for a ski resort via Nominatim (HTTPS, no Play Services):
     * the first hit becomes a custom resort with a bounding box, is selected
     * and its lifts are fetched from Overpass.
     */
    private fun searchOnlineResort(query: String) {
        val skiRepo = WayWakeApp.from(this).skiRepository
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        if (isOfflineNow()) {
            showOfflineToast()
            return
        }
        isLoadingLifts = true
        liftLoadMessage = "Suche Skigebiet online: $trimmed ..."
        lifecycleScope.launch {
            val place = NominatimGeocoder.search("$trimmed Skigebiet").firstOrNull()
                ?: NominatimGeocoder.search(trimmed).firstOrNull()
            if (place == null) {
                isLoadingLifts = false
                liftLoadMessage = "Kein Ort gefunden: $trimmed"
                return@launch
            }
            val parts = place.displayName.split(",").map { it.trim() }
            val resort = SkiResort(
                id = String.format(
                    Locale.ROOT,
                    "custom-%.4f_%.4f",
                    place.latitude,
                    place.longitude
                ),
                name = place.shortName.ifBlank { trimmed },
                region = parts.getOrElse(parts.size - 2) { "" },
                country = parts.lastOrNull() ?: "",
                centerLat = place.latitude,
                centerLon = place.longitude,
                southLat = place.latitude - 0.08,
                westLon = place.longitude - 0.12,
                northLat = place.latitude + 0.08,
                eastLon = place.longitude + 0.12,
                isCustom = true
            )
            skiRepo.addOrUpdateCustomResort(resort)
            skiRepo.selectResort(resort.id)
            AlarmScheduleController.sync(this@MainActivity)
            liftLoadMessage = "Skigebiet »${resort.name}« übernommen – lade Lifte..."
            val result = OverpassSkiFetcher.fetchLiftsForResort(resort)
            isLoadingLifts = false
            result.fold(
                onSuccess = { lifts ->
                    skiRepo.cacheResortLifts(resort.id, lifts)
                    liftLoadMessage = if (lifts.isEmpty()) {
                        "»${resort.name}« gefunden, aber keine Lifte in der Bounding Box."
                    } else {
                        "»${resort.name}«: ${lifts.size} Lifte geladen (Overpass)."
                    }
                },
                onFailure = { error ->
                    liftLoadMessage = "»${resort.name}« gefunden. Overpass: ${error.message ?: "Fehler"}"
                }
            )
        }
    }

    /** Checks the configured GitHub repo for a newer WayWake release. */
    private fun checkForUpdates() {
        if (isOfflineNow()) {
            showOfflineToast()
            return
        }
        val repo = WayWakeApp.from(this).repository
        val slug = repo.settings.value.updateRepoSlug.trim()
        isCheckingUpdate = true
        updateStatusText = null
        lifecycleScope.launch {
            val result = AppUpdater.checkForUpdates(slug, BuildConfig.VERSION_NAME)
            isCheckingUpdate = false
            updateStatusText = when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    pendingUpdateRelease = result.release
                    "Update v${result.release.versionName} verfügbar!"
                }
                is UpdateCheckResult.UpToDate -> {
                    pendingUpdateRelease = null
                    "WayWake v${result.currentVersion} ist bereits aktuell."
                }
                is UpdateCheckResult.NotConfigured -> {
                    pendingUpdateRelease = null
                    result.message
                }
                is UpdateCheckResult.Error -> {
                    pendingUpdateRelease = null
                    result.message
                }
            }
        }
    }

    /** Downloads the pending release (trusted hosts only) and opens the installer. */
    private fun installPendingUpdate() {
        val release = pendingUpdateRelease ?: return
        updateStatusText = "Lade v${release.versionName} herunter..."
        lifecycleScope.launch {
            val result = FlavorUpdateInstaller.downloadAndInstall(this@MainActivity, release) { progress ->
                updateStatusText = "Lade v${release.versionName} herunter... ${(progress * 100).toInt()} %"
            }
            result.fold(
                onSuccess = {
                    updateStatusText = "v${release.versionName} geladen – Android-Installer geöffnet."
                },
                onFailure = { error ->
                    pendingUpdateRelease = null
                    updateStatusText = "Update fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}"
                }
            )
        }
    }

    /** True when the device currently has no validated internet connection. */
    private fun isOfflineNow(): Boolean =
        !WayWakeApp.from(this).networkMonitor.isOnline.value

    /** Instant friendly hint for taps on online-only actions while offline. */
    private fun showOfflineToast() {
        Toast.makeText(
            this,
            "Keine Internetverbindung – offline verfügbar",
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Refreshes [offlineCacheBytes] from the persistent tile cache (on IO). */
    private fun refreshOfflineCacheBytes() {
        lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                WayWakeApp.from(this@MainActivity).offlineMapManager.getCacheSizeBytes()
            }
            offlineCacheBytes = bytes
        }
    }

    /**
     * Downloads the map tiles around [lat]/[lon] (radius [radiusMeters]) into
     * the persistent offline cache. The blocking work runs on
     * Dispatchers.IO; progress and cache-size updates hop back to Main.
     */
    private fun saveAreaOffline(lat: Double, lon: Double, radiusMeters: Double) {
        if (isOfflineNow()) {
            showOfflineToast()
            return
        }
        if (isDownloadingOfflineMaps || isDownloadingResortMap) return
        val app = WayWakeApp.from(this)
        val bounds = OfflineTileMath.boundsForRadius(lat, lon, radiusMeters)
        isDownloadingOfflineMaps = true
        offlineDownloadProgress = "Kartenbereich wird offline gespeichert..."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.offlineMapManager.downloadArea(
                    south = bounds[0],
                    west = bounds[1],
                    north = bounds[2],
                    east = bounds[3],
                    onProgress = { done, total ->
                        // onProgress fires on an IO thread -> Main für Compose-State
                        lifecycleScope.launch(Dispatchers.Main) {
                            offlineDownloadProgress = "Karten-Download: $done/$total Tiles"
                        }
                    }
                )
            }
            isDownloadingOfflineMaps = false
            offlineDownloadProgress = null
            refreshOfflineCacheBytes()
            result.fold(
                onSuccess = { count ->
                    Toast.makeText(
                        this@MainActivity,
                        "Bereich offline gespeichert ($count Tiles)",
                        Toast.LENGTH_LONG
                    ).show()
                },
                onFailure = { error ->
                    Toast.makeText(
                        this@MainActivity,
                        "Offline-Download fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }

    /** Downloads the tiles of [resort]'s bounding box into the offline cache. */
    private fun downloadResortMap(resort: SkiResort) {
        if (isOfflineNow()) {
            showOfflineToast()
            return
        }
        if (isDownloadingResortMap || isDownloadingOfflineMaps) return
        val app = WayWakeApp.from(this)
        isDownloadingResortMap = true
        liftLoadMessage = "Skigebiets-Karte »${resort.name}« wird offline gespeichert..."
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.offlineMapManager.downloadArea(
                    south = resort.southLat,
                    west = resort.westLon,
                    north = resort.northLat,
                    east = resort.eastLon,
                    onProgress = { done, total ->
                        lifecycleScope.launch(Dispatchers.Main) {
                            liftLoadMessage = "Karten-Download »${resort.name}«: $done/$total Tiles"
                        }
                    }
                )
            }
            isDownloadingResortMap = false
            refreshOfflineCacheBytes()
            result.fold(
                onSuccess = { count ->
                    liftLoadMessage = "»${resort.name}« offline gespeichert ($count Tiles)."
                    Toast.makeText(
                        this@MainActivity,
                        "Skigebiets-Karte offline gespeichert",
                        Toast.LENGTH_LONG
                    ).show()
                },
                onFailure = { error ->
                    liftLoadMessage =
                        "Offline-Download fehlgeschlagen: ${error.message ?: "Unbekannter Fehler"}"
                }
            )
        }
    }

    /**
     * Pre-downloads tiles around all alarm presets (max zone radius each)
     * plus the selected ski resort, so alarms work fully offline.
     */
    private fun downloadAllOfflineMaps() {
        if (isOfflineNow()) {
            showOfflineToast()
            return
        }
        if (isDownloadingOfflineMaps || isDownloadingResortMap) return
        val app = WayWakeApp.from(this)
        val presetAreas = app.repository.presets.value.map { preset ->
            val radius = preset.zones.maxOfOrNull { it.radiusMeters } ?: 500.0
            Triple(preset.latitude, preset.longitude, radius)
        }
        val skiRepo = app.skiRepository
        val resort = skiRepo.resorts.value[skiRepo.config.value.selectedResortId]
        if (presetAreas.isEmpty() && resort == null) {
            Toast.makeText(
                this,
                "Keine Alarme oder Skigebiete zum Offline-Speichern vorhanden",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        isDownloadingOfflineMaps = true
        offlineDownloadProgress = "Offline-Karten werden geladen..."
        lifecycleScope.launch {
            var totalDone = 0
            var failureMessage: String? = null
            for ((index, area) in presetAreas.withIndex()) {
                val bounds = OfflineTileMath.boundsForRadius(area.first, area.second, area.third)
                val result = withContext(Dispatchers.IO) {
                    app.offlineMapManager.downloadArea(
                        south = bounds[0],
                        west = bounds[1],
                        north = bounds[2],
                        east = bounds[3],
                        onProgress = { done, total ->
                            lifecycleScope.launch(Dispatchers.Main) {
                                offlineDownloadProgress =
                                    "Alarm ${index + 1}/${presetAreas.size}: $done/$total Tiles"
                            }
                        }
                    )
                }
                result.fold(
                    onSuccess = { totalDone += it },
                    onFailure = { failureMessage = it.message }
                )
            }
            if (resort != null) {
                val result = withContext(Dispatchers.IO) {
                    app.offlineMapManager.downloadArea(
                        south = resort.southLat,
                        west = resort.westLon,
                        north = resort.northLat,
                        east = resort.eastLon,
                        onProgress = { done, total ->
                            lifecycleScope.launch(Dispatchers.Main) {
                                offlineDownloadProgress =
                                    "Skigebiet »${resort.name}«: $done/$total Tiles"
                            }
                        }
                    )
                }
                result.fold(
                    onSuccess = { totalDone += it },
                    onFailure = { failureMessage = it.message }
                )
            }
            isDownloadingOfflineMaps = false
            offlineDownloadProgress = null
            refreshOfflineCacheBytes()
            val failed = failureMessage
            Toast.makeText(
                this@MainActivity,
                if (failed != null) {
                    "Offline-Download teilweise fehlgeschlagen: $failed"
                } else {
                    "Offline-Karten gespeichert ($totalDone Tiles)"
                },
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Clears the persistent offline tile cache (on IO). */
    private fun clearOfflineMaps() {
        if (isDownloadingOfflineMaps || isDownloadingResortMap) return
        val app = WayWakeApp.from(this)
        lifecycleScope.launch {
            val cleared = withContext(Dispatchers.IO) {
                app.offlineMapManager.clearTileCache()
            }
            refreshOfflineCacheBytes()
            Toast.makeText(
                this@MainActivity,
                if (cleared) "Kartencache geleert" else "Kartencache konnte nicht geleert werden",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Reads at most [maxBytes] from [input]; throws when the stream is larger. */
    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - total))
            if (read < 0) break
            if (read == 0) continue
            out.write(buffer, 0, read)
            total += read
        }
        if (total >= maxBytes && input.read() != -1) {
            throw IllegalStateException("Import abgelehnt: Datei ist zu groß (max. 512 KB).")
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private companion object {
        const val MAX_IMPORT_BYTES = 512 * 1024
    }
}

@Composable
private fun MainTabsScaffold(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    snackbarHostState: SnackbarHostState,
    homeContent: @Composable () -> Unit,
    skiContent: @Composable () -> Unit,
    mapContent: @Composable () -> Unit,
    settingsContent: @Composable () -> Unit
) {
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = GeoColors.Cyan,
        selectedTextColor = GeoColors.Cyan,
        indicatorColor = GeoColors.CyanDim,
        unselectedIconColor = GeoColors.TextMuted,
        unselectedTextColor = GeoColors.TextMuted
    )
    Scaffold(
        containerColor = GeoColors.Background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = GeoColors.Surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { onSelectTab(0) },
                    icon = { Icon(Icons.Default.Alarm, contentDescription = null) },
                    label = { Text("Alarme") },
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { onSelectTab(1) },
                    icon = { Icon(Icons.Default.DownhillSkiing, contentDescription = null) },
                    label = { Text("Ski-Modus") },
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { onSelectTab(2) },
                    icon = { Icon(Icons.Default.Map, contentDescription = null) },
                    label = { Text("Karte") },
                    colors = itemColors
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { onSelectTab(3) },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Einstellungen") },
                    colors = itemColors
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (selectedTab) {
                0 -> homeContent()
                1 -> skiContent()
                2 -> mapContent()
                else -> settingsContent()
            }
        }
    }
}
