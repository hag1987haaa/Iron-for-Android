package hag1987haaa.pebble.iron.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WeatherCondition
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import hag1987haaa.pebble.iron.domain.model.hasValidGpsRoute
import hag1987haaa.pebble.iron.util.VoiceNotePin
import hag1987haaa.pebble.iron.util.VoiceNotePinResolver
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import hag1987haaa.pebble.iron.domain.tracker.RunState
import hag1987haaa.pebble.iron.presentation.components.SimpleLineChart
import hag1987haaa.pebble.iron.presentation.components.SimpleBarChart
import hag1987haaa.pebble.iron.presentation.components.SplitsTable
import hag1987haaa.pebble.iron.presentation.components.SkiRunsTable
import hag1987haaa.pebble.iron.util.SkiRunEditor
import hag1987haaa.pebble.iron.util.SkiRunEdits
import hag1987haaa.pebble.iron.presentation.components.SkiSummaryCard
import hag1987haaa.pebble.iron.presentation.components.formatVertical
import hag1987haaa.pebble.iron.domain.ski.OverpassSkiQuery
import hag1987haaa.pebble.iron.domain.ski.PisteMatcher
import hag1987haaa.pebble.iron.domain.ski.SkiOsmEnrichment
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer
import hag1987haaa.pebble.iron.util.SkiSessionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import hag1987haaa.pebble.iron.presentation.components.WorkoutWeatherNotesCard
import hag1987haaa.pebble.iron.presentation.components.formatTemperatureInput
import hag1987haaa.pebble.iron.presentation.components.formatWindSpeedInput
import hag1987haaa.pebble.iron.presentation.components.parseTemperatureToCelsius
import hag1987haaa.pebble.iron.presentation.components.parseWindSpeedToMs
import hag1987haaa.pebble.iron.util.DetailChartCalculator
import hag1987haaa.pebble.iron.util.RouteDistanceRepairer
import hag1987haaa.pebble.iron.util.RouteRepairResult
import hag1987haaa.pebble.iron.util.SplitCalculator
import hag1987haaa.pebble.iron.util.getDisplayName
import kotlinx.datetime.Clock
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(runId: Long, actions: AppActions, onBack: () -> Unit) {
    val status by RunState.status.collectAsState()

    var isProcessingAction by remember { mutableStateOf(false) }

    BackPressHandler(enabled = runId == -1L) {
        // 保存・破棄を強制
    }

    val viewModel: HistoryViewModel = viewModel { HistoryViewModel(KmpDependencies.runRepository) }
    var runActivity by remember { mutableStateOf<RunActivity?>(null) }
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    var editableName by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ActivityType.RUNNING) }
    var isEditingName by remember { mutableStateOf(false) }
    var typeDropdownExpanded by remember { mutableStateOf(false) }
    var isPrivacyMapLocal by remember { mutableStateOf(KmpDependencies.appSettings.isPrivacyMapModeEnabled) }
    var isMapPinned by rememberSaveable { mutableStateOf(KmpDependencies.appSettings.isDetailMapPinned) }

    val temperatureUnitSetting = KmpDependencies.appSettings.temperatureUnit
    val windSpeedUnitSetting = KmpDependencies.appSettings.windSpeedUnit
    val liveStats by RunState.currentStats.collectAsState()
    var selectedWeather by remember { mutableStateOf<WeatherCondition?>(null) }
    var temperatureInput by remember { mutableStateOf("") }
    var windSpeedInput by remember { mutableStateOf("") }
    var windDirectionDeg by remember { mutableStateOf<Int?>(null) }
    var notesInput by remember { mutableStateOf("") }
    var isEditingWeatherNotes by remember { mutableStateOf(false) }

    // If auto-fetched weather arrives right after finishing a GPS workout, populate empty fields automatically
    LaunchedEffect(runId, liveStats.weatherCondition, liveStats.temperatureC, liveStats.windSpeedMs, liveStats.windDirectionDeg) {
        if (runId == -1L) {
            if (selectedWeather == null && liveStats.weatherCondition != null) {
                selectedWeather = WeatherCondition.fromNameOrNull(liveStats.weatherCondition)
            }
            if (temperatureInput.isEmpty() && liveStats.temperatureC != null) {
                temperatureInput = formatTemperatureInput(liveStats.temperatureC, temperatureUnitSetting)
            }
            if (windSpeedInput.isEmpty() && liveStats.windSpeedMs != null) {
                windSpeedInput = formatWindSpeedInput(liveStats.windSpeedMs, windSpeedUnitSetting)
            }
            if (windDirectionDeg == null && liveStats.windDirectionDeg != null) {
                windDirectionDeg = liveStats.windDirectionDeg
            }
        }
    }
    
    var showExportDialog by remember { mutableStateOf(false) }
    var isDistanceBased by remember { mutableStateOf(false) }
    var previewRepairResult by remember(runId) { mutableStateOf<RouteRepairResult?>(null) }
    var isSavingRepair by remember(runId) { mutableStateOf(false) }
    var repairedRunPendingSync by remember(runId) { mutableStateOf<RunActivity?>(null) }
    var syncRepairToHealthConnect by remember(runId) { mutableStateOf(true) }
    var syncRepairToAutoExport by remember(runId) { mutableStateOf(true) }

    // マップ全画面モードの状態
    var isMapFullScreen by rememberSaveable { mutableStateOf(false) }
    // シークバー（再生位置）のインデックス
    var playbackIndex by remember { mutableStateOf<Int?>(null) }
    // ズームリセット用のキー
    var zoomToTrackKey by remember { mutableStateOf(0) }

    LaunchedEffect(runId) {
        if (runId == -1L) {
            val stats = RunState.currentStats.value
            runActivity = RunActivity(
                name = stats.name,
                startTime = stats.startTime ?: Clock.System.now(),
                type = stats.activityType,
                distanceMeters = stats.totalDistanceMeters,
                durationSeconds = stats.totalSeconds,
                calories = stats.calories,
                steps = stats.steps,
                avgHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.average() else null,
                maxHeartRate = if (stats.heartRates.isNotEmpty()) stats.heartRates.maxOrNull()?.toDouble() else null,
                avgCadence = stats.avgCadence,
                maxCadence = stats.maxCadence?.toDouble(),
                avgPower = stats.avgPower,
                maxPower = stats.maxPower?.toDouble(),
                elevationGain = stats.totalElevationGain,
                weatherCondition = stats.weatherCondition,
                temperatureC = stats.temperatureC,
                windSpeedMs = stats.windSpeedMs,
                windDirectionDeg = stats.windDirectionDeg,
                notes = stats.notes,
                route = stats.route
            )
            editableName = stats.name ?: ""
            selectedType = stats.activityType
            selectedWeather = WeatherCondition.fromNameOrNull(stats.weatherCondition)
            temperatureInput = formatTemperatureInput(stats.temperatureC, temperatureUnitSetting)
            windSpeedInput = formatWindSpeedInput(stats.windSpeedMs, windSpeedUnitSetting)
            windDirectionDeg = stats.windDirectionDeg
            notesInput = stats.notes ?: ""
        } else {
            val details = viewModel.getRunDetails(runId)
            runActivity = details
            editableName = details?.name ?: ""
            selectedType = details?.type ?: ActivityType.RUNNING
            selectedWeather = WeatherCondition.fromNameOrNull(details?.weatherCondition)
            temperatureInput = formatTemperatureInput(details?.temperatureC, temperatureUnitSetting)
            windSpeedInput = formatWindSpeedInput(details?.windSpeedMs, windSpeedUnitSetting)
            windDirectionDeg = details?.windDirectionDeg
            notesInput = details?.notes ?: ""
        }
    }

    val actionButtons = @Composable {
        if (runId == -1L) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Button(
                    onClick = { 
                        if (!isProcessingAction) {
                            isProcessingAction = true
                            actions.discardTracking()
                        }
                    },
                    enabled = !isProcessingAction,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(Res.string.detail_discard)) }

                Button(
                    onClick = { 
                        if (!isProcessingAction) {
                            isProcessingAction = true
                            val currentStats = RunState.currentStats.value
                            RunState.updateStats(currentStats.copy(
                                name = editableName,
                                activityType = selectedType,
                                weatherCondition = selectedWeather?.name,
                                temperatureC = parseTemperatureToCelsius(temperatureInput, temperatureUnitSetting),
                                windSpeedMs = parseWindSpeedToMs(windSpeedInput, windSpeedUnitSetting),
                                windDirectionDeg = windDirectionDeg,
                                notes = notesInput.trim().ifEmpty { null },
                            ))
                            actions.saveTracking()
                        }
                    },
                    enabled = !isProcessingAction,
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(Res.string.detail_save)) }
            }
        }
    }

    Scaffold(
        topBar = {
            if (!isMapFullScreen) {
                TopAppBar(
                    title = { Text(if (runId == -1L) stringResource(Res.string.detail_title_confirm) else stringResource(Res.string.detail_title_view)) },
                    navigationIcon = {
                        if (runId != -1L) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (runId != -1L) {
                            IconButton(onClick = { showExportDialog = true }) {
                                Icon(Icons.Default.Share, contentDescription = "Export")
                            }
                        }
                    }
                )
            }
        }
    ) { padding ->
        if (showExportDialog) {
            val hasGpsForExport = runActivity?.route?.hasValidGpsRoute() == true
            AlertDialog(
                onDismissRequest = { showExportDialog = false },
                title = { Text(stringResource(Res.string.export_dialog_title)) },
                text = {
                    Column {
                        Text(stringResource(Res.string.export_dialog_fit_desc), style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(stringResource(Res.string.export_dialog_tcx_desc), style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(stringResource(Res.string.export_dialog_gpx_desc), style = MaterialTheme.typography.bodySmall)
                        if (!hasGpsForExport) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(Res.string.export_dialog_gpx_indoor_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    runActivity?.let { actions.shareRunData(it, "fit") }
                                    showExportDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(Res.string.export_dialog_fit_button)) }
                            OutlinedButton(
                                onClick = {
                                    runActivity?.let { actions.shareRunData(it, "tcx") }
                                    showExportDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(Res.string.export_dialog_tcx_button)) }
                            OutlinedButton(
                                enabled = hasGpsForExport,
                                onClick = {
                                    runActivity?.let { actions.shareRunData(it, "gpx") }
                                    showExportDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(stringResource(Res.string.export_dialog_gpx_button)) }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showExportDialog = false }) {
                        Text(stringResource(Res.string.detail_cancel))
                    }
                }
            )
        }

        if (repairedRunPendingSync != null) {
            val repairedRun = repairedRunPendingSync!!
            val settings = KmpDependencies.appSettings
            val isHcSynced = repairedRun.healthConnectId != null
            val hasAutoExport = (settings.isAutoExportTcxEnabled && !settings.autoExportTcxUri.isNullOrBlank()) ||
                (settings.isAutoExportGpxEnabled && !settings.autoExportGpxUri.isNullOrBlank()) ||
                (settings.isAutoExportFitEnabled && !settings.autoExportFitUri.isNullOrBlank())

            AlertDialog(
                onDismissRequest = { repairedRunPendingSync = null },
                title = { Text(stringResource(Res.string.detail_route_repair_sync_dialog_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(Res.string.detail_route_repair_sync_dialog_desc),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (isHcSynced) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { syncRepairToHealthConnect = !syncRepairToHealthConnect },
                            ) {
                                Checkbox(
                                    checked = syncRepairToHealthConnect,
                                    onCheckedChange = { syncRepairToHealthConnect = it },
                                )
                                Text(
                                    text = stringResource(Res.string.detail_route_repair_sync_hc_option),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (hasAutoExport) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { syncRepairToAutoExport = !syncRepairToAutoExport },
                            ) {
                                Checkbox(
                                    checked = syncRepairToAutoExport,
                                    onCheckedChange = { syncRepairToAutoExport = it },
                                )
                                Text(
                                    text = stringResource(Res.string.detail_route_repair_sync_auto_export_option),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    val canConfirm = (isHcSynced && syncRepairToHealthConnect) || (hasAutoExport && syncRepairToAutoExport)
                    Button(
                        enabled = canConfirm,
                        onClick = {
                            if (isHcSynced && syncRepairToHealthConnect) {
                                actions.syncWithHealthConnect(repairedRun) { _, _ -> }
                            }
                            if (hasAutoExport && syncRepairToAutoExport) {
                                actions.triggerAutoExport(repairedRun)
                            }
                            repairedRunPendingSync = null
                        },
                    ) {
                        Text(stringResource(Res.string.detail_route_repair_sync_confirm_btn))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { repairedRunPendingSync = null }) {
                        Text(stringResource(Res.string.detail_route_repair_sync_skip_btn))
                    }
                },
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isLandscape = maxWidth > maxHeight
            val mapHeight = if (isLandscape) {
                (maxHeight * 0.45f).coerceIn(160.dp, 210.dp)
            } else {
                280.dp
            }

            runActivity?.let { rawRun ->
                val hasRouteDiscrepancy = remember(runId, rawRun.distanceMeters, rawRun.route) {
                    runId != -1L && RouteDistanceRepairer.hasSignificantDiscrepancy(rawRun.distanceMeters, rawRun.route)
                }
                val originalRouteDistMeters = remember(rawRun.route, hasRouteDiscrepancy) {
                    if (hasRouteDiscrepancy) RouteDistanceRepairer.calculateRouteDistanceMeters(rawRun.route) else 0.0
                }
                val run = previewRepairResult?.let { rawRun.copy(route = it.repairedRoute) } ?: rawRun
                val hasGpsRoute = remember(run.route) { run.route.hasValidGpsRoute() }
                val voiceNotePins = remember(run.notes, run.route) { VoiceNotePinResolver.resolve(run.notes, run.route) }

                // Skiing / snowboarding: split by runs, lift rides discarded, optionally named via OpenStreetMap.
                val isDownhill = SkiRunAnalyzer.isDownhillActivity(selectedType)
                // The user's corrections to run detection, saved with the workout.
                var skiEditsJson by remember(rawRun.id) { mutableStateOf(rawRun.skiRunEdits) }
                val skiEdits = remember(skiEditsJson, run.route.size) {
                    SkiRunEditor.decode(skiEditsJson)?.takeIf { it.appliesTo(run.route.size) }
                }
                val skiTrack by produceState<SkiRunAnalyzer.SkiTrack?>(null, run.route, isDownhill) {
                    value = if (isDownhill) withContext(Dispatchers.Default) { SkiRunAnalyzer.prepare(run.route) } else null
                }
                val rawSkiSummary by produceState<SkiSessionSummary?>(null, skiTrack, skiEdits) {
                    val track = skiTrack
                    value = if (track == null) null else withContext(Dispatchers.Default) {
                        if (skiEdits != null) SkiRunAnalyzer.analyzeWithEdits(run.route, skiEdits) else SkiRunAnalyzer.analyze(track)
                    }
                }
                val osmLookupEnabled = KmpDependencies.appSettings.isOsmPisteLookupEnabled
                val skiEnrichment by produceState<SkiOsmEnrichment?>(null, rawSkiSummary, osmLookupEnabled) {
                    value = null
                    val summary = rawSkiSummary ?: return@produceState
                    val fetcher = KmpDependencies.pisteFetcher ?: return@produceState
                    if (summary.isEmpty || !osmLookupEnabled) return@produceState
                    val box = OverpassSkiQuery.boundingBox(run.route) ?: return@produceState
                    val ways = fetcher.fetchSkiWays(box.south, box.west, box.north, box.east) ?: return@produceState
                    value = withContext(Dispatchers.Default) { PisteMatcher.match(run.route, summary, ways) }
                }
                val skiSummary = remember(rawSkiSummary, skiEnrichment, skiEdits) {
                    // Once the user has edited the runs, their list is final: no OSM ride-down removal.
                    if (skiEdits != null) rawSkiSummary
                    else rawSkiSummary?.excludingRuns(skiEnrichment?.rideDownRunStarts ?: emptySet())
                }
                val showSkiStats = skiSummary != null && (!skiSummary.isEmpty || skiEdits != null)
                val canEditSkiRuns = runId != -1L && previewRepairResult == null
                // Downhill maps number the runs instead of marking every km / mile.
                val runMarkers: List<MapNumberMarker>? = remember(isDownhill, skiSummary, skiEnrichment, run.route) {
                    if (!isDownhill) null
                    else skiSummary?.runs?.mapNotNull { r ->
                        run.route.getOrNull(r.startIndex)?.let { p ->
                            MapNumberMarker(
                                latitude = p.latitude,
                                longitude = p.longitude,
                                number = r.number,
                                title = skiEnrichment?.runPistes?.get(r.startIndex)?.name ?: "#${r.number}",
                            )
                        }
                    } ?: emptyList()
                }
                var skiRunTarget by remember(rawRun.id) { mutableStateOf<SkiRunTarget?>(null) }
                var confirmSkiReset by remember(rawRun.id) { mutableStateOf(false) }
                fun saveSkiEdits(newEdits: SkiRunEdits?) {
                    val json = newEdits?.let { SkiRunEditor.encode(it) }
                    skiEditsJson = json
                    coroutineScope.launch { viewModel.updateSkiRunEdits(runId, json) }
                }
                val track = skiTrack
                val target = skiRunTarget
                if (target != null && track != null && skiSummary != null) {
                    SkiRunDetailDialog(
                        target = target,
                        route = run.route,
                        track = track,
                        summary = skiSummary,
                        edits = skiEdits ?: SkiRunEditor.fromSummary(skiSummary, run.route.size),
                        enrichment = skiEnrichment,
                        isMetric = KmpDependencies.appSettings.isMetric,
                        isPrivacyMode = isPrivacyMapLocal,
                        canEdit = canEditSkiRuns,
                        onTargetChange = { skiRunTarget = it },
                        onEditsChange = { saveSkiEdits(it) },
                    )
                }
                if (confirmSkiReset) {
                    AlertDialog(
                        onDismissRequest = { confirmSkiReset = false },
                        title = { Text(stringResource(Res.string.ski_edit_reset_confirm_title)) },
                        text = { Text(stringResource(Res.string.ski_edit_reset_confirm_body)) },
                        confirmButton = {
                            TextButton(onClick = { confirmSkiReset = false; saveSkiEdits(null) }) {
                                Text(stringResource(Res.string.ski_edit_reset_action))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmSkiReset = false }) { Text(stringResource(Res.string.ski_edit_cancel)) }
                        },
                    )
                }
                var selectedNotePin by remember(run.id, run.notes) { mutableStateOf<VoiceNotePin?>(null) }
                val effectiveMapPinned = hasGpsRoute && isMapPinned
                if (!hasGpsRoute && isMapFullScreen) {
                    isMapFullScreen = false
                }
                if (!isMapFullScreen) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .then(if (!effectiveMapPinned) Modifier.verticalScroll(scrollState) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (hasGpsRoute) {
                            Surface(
                                tonalElevation = 4.dp,
                                shadowElevation = 4.dp,
                                modifier = Modifier.fillMaxWidth().zIndex(1f)
                            ) {
                                // 固定画面の中いっぱいにマップを表示し、情報をその上に配置する
                                Box(modifier = Modifier
                                    .fillMaxWidth()
                                    .height(mapHeight)
                                    .clip(RectangleShape)
                                ) {
                                    RouteMapView(
                                        points = run.route,
                                        modifier = Modifier.fillMaxSize(),
                                        isPrivacyMode = isPrivacyMapLocal,
                                        isAutoCenter = false,
                                        mapRotation = 0f,
                                        bottomOverlayFraction = 0.28f,
                                        notePins = voiceNotePins,
                                        onNotePinClick = { selectedNotePin = it },
                                        numberMarkers = runMarkers,
                                    )

                                    selectedNotePin?.let { pin ->
                                        VoiceNotePinCalloutCard(
                                            pin = pin,
                                            onOpenInMaps = {
                                                actions.openLocationInMaps(pin.latitude, pin.longitude, pin.text)
                                            },
                                            onDismiss = { selectedNotePin = null },
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(start = 8.dp, top = 8.dp, end = 56.dp)
                                                .zIndex(3f)
                                        )
                                    }
                                    
                                    // 右上：拡大ボタン
                                    FilledIconButton(
                                        onClick = { isMapFullScreen = true },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .size(40.dp),
                                        colors = IconButtonDefaults.filledIconButtonColors(
                                            containerColor = Color.Black.copy(alpha = 0.4f),
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AspectRatio,
                                            contentDescription = "Expand"
                                        )
                                    }

                                    // 著作権表示 (OSM)
                                    val uriHandler = LocalUriHandler.current
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .padding(top = 4.dp)
                                            .graphicsLayer(alpha = 0.6f)
                                            .clickable { uriHandler.openUri("https://www.openstreetmap.org/copyright") },
                                        color = Color.Black.copy(alpha = 0.2f),
                                        shape = MaterialTheme.shapes.extraSmall
                                    ) {
                                        Text(
                                            text = "© OpenStreetMap contributors",
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White
                                        )
                                    }

                                    // 情報オーバーレイ（下部に配置、コンパクトなカード形式）
                                    Surface(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                        shape = RoundedCornerShape(10.dp),
                                        tonalElevation = 2.dp,
                                        shadowElevation = 2.dp
                                    ) {
                                        if (isEditingName) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                horizontalAlignment = Alignment.Start
                                            ) {
                                                OutlinedTextField(
                                                    value = editableName,
                                                    onValueChange = { editableName = it },
                                                    label = { Text(stringResource(Res.string.detail_label_name)) },
                                                    modifier = Modifier.fillMaxWidth(),
                                                    singleLine = true,
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                                        unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
                                                    )
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Box(modifier = Modifier.fillMaxWidth()) {
                                                    OutlinedButton(
                                                        onClick = { typeDropdownExpanded = true }, 
                                                        modifier = Modifier.fillMaxWidth(),
                                                        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f))
                                                    ) {
                                                        val typeLabel = stringResource(Res.string.detail_label_type).replace("%s", selectedType.getDisplayName())
                                                        Text(typeLabel)
                                                        Spacer(modifier = Modifier.weight(1f))
                                                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                                    }
                                                    DropdownMenu(expanded = typeDropdownExpanded, onDismissRequest = { typeDropdownExpanded = false }) {
                                                        ActivityType.entries.forEach { type ->
                                                            DropdownMenuItem(text = { Text(type.getDisplayName()) }, onClick = { selectedType = type; typeDropdownExpanded = false })
                                                        }
                                                    }
                                                }
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                                    horizontalArrangement = Arrangement.End
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.clickable {
                                                            val next = !isMapPinned
                                                            isMapPinned = next
                                                            KmpDependencies.appSettings.isDetailMapPinned = next
                                                            coroutineScope.launch { scrollState.scrollTo(0) }
                                                        }
                                                    ) {
                                                        Text(stringResource(Res.string.detail_label_pin_map), style = MaterialTheme.typography.labelSmall)
                                                        Switch(
                                                            checked = isMapPinned,
                                                            onCheckedChange = { checked ->
                                                                isMapPinned = checked
                                                                KmpDependencies.appSettings.isDetailMapPinned = checked
                                                                coroutineScope.launch { scrollState.scrollTo(0) }
                                                            },
                                                            modifier = Modifier.scale(0.55f)
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.clickable { isPrivacyMapLocal = !isPrivacyMapLocal }
                                                    ) {
                                                        Text(stringResource(Res.string.detail_label_privacy), style = MaterialTheme.typography.labelSmall)
                                                        Switch(
                                                            checked = isPrivacyMapLocal,
                                                            onCheckedChange = { isPrivacyMapLocal = it },
                                                            modifier = Modifier.scale(0.55f)
                                                        )
                                                    }
                                                }
                                                Button(
                                                    onClick = {
                                                        if (runId != -1L) {
                                                            viewModel.viewModelScope.launch {
                                                                viewModel.updateRunName(runId, editableName)
                                                                viewModel.updateActivityType(runId, selectedType, KmpDependencies.appSettings.calorieProfile())
                                                                isEditingName = false
                                                                val updatedRun = viewModel.getRunDetails(runId)
                                                                runActivity = updatedRun
                                                                updatedRun?.let { runObj ->
                                                                    actions.syncWithHealthConnect(runObj) { _, _ -> }
                                                                    actions.triggerAutoExport(runObj)
                                                                }
                                                            }
                                                        } else {
                                                            isEditingName = false
                                                        }
                                                    },
                                                    modifier = Modifier.align(Alignment.End).padding(top = 6.dp)
                                                ) {
                                                    Text(stringResource(Res.string.detail_save))
                                                }
                                            }
                                        } else {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                // 左側：ワークアウト名称と種別・日付（コンパクト表示）
                                                Column(
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            text = editableName.ifEmpty { selectedType.getDisplayName() },
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        IconButton(
                                                            onClick = { isEditingName = true },
                                                            modifier = Modifier.size(24.dp).padding(start = 2.dp)
                                                        ) {
                                                            Icon(
                                                                Icons.Default.Edit,
                                                                contentDescription = "Edit",
                                                                modifier = Modifier.size(13.dp),
                                                                tint = MaterialTheme.colorScheme.primary
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = if (editableName.isNotEmpty()) {
                                                            "${selectedType.getDisplayName()} · ${run.startTime.toString().substringBefore("T")}"
                                                        } else {
                                                            run.startTime.toString().substringBefore("T")
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.outline,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }

                                                Spacer(modifier = Modifier.width(6.dp))

                                                // 右側：固定トグル & プライバシートグル
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.clickable {
                                                            val next = !isMapPinned
                                                            isMapPinned = next
                                                            KmpDependencies.appSettings.isDetailMapPinned = next
                                                            coroutineScope.launch { scrollState.scrollTo(0) }
                                                        }
                                                    ) {
                                                        Text(
                                                            text = stringResource(Res.string.detail_label_pin_map),
                                                            style = MaterialTheme.typography.labelSmall
                                                        )
                                                        Switch(
                                                            checked = isMapPinned,
                                                            onCheckedChange = { checked ->
                                                                isMapPinned = checked
                                                                KmpDependencies.appSettings.isDetailMapPinned = checked
                                                                coroutineScope.launch { scrollState.scrollTo(0) }
                                                            },
                                                            modifier = Modifier.scale(0.55f)
                                                        )
                                                    }

                                                    Spacer(modifier = Modifier.width(2.dp))

                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.clickable { isPrivacyMapLocal = !isPrivacyMapLocal }
                                                    ) {
                                                        Text(
                                                            text = stringResource(Res.string.detail_label_privacy),
                                                            style = MaterialTheme.typography.labelSmall
                                                        )
                                                        Switch(
                                                            checked = isPrivacyMapLocal,
                                                            onCheckedChange = { isPrivacyMapLocal = it },
                                                            modifier = Modifier.scale(0.55f)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // 屋内（GPSルートなし）ワークアウト：マップを非表示にし、ヘッダー情報カードのみスッキリ表示
                            Surface(
                                tonalElevation = 2.dp,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)
                            ) {
                                if (isEditingName) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalAlignment = Alignment.Start
                                    ) {
                                        OutlinedTextField(
                                            value = editableName,
                                            onValueChange = { editableName = it },
                                            label = { Text(stringResource(Res.string.detail_label_name)) },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            OutlinedButton(
                                                onClick = { typeDropdownExpanded = true },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                val typeLabel = stringResource(Res.string.detail_label_type).replace("%s", selectedType.getDisplayName())
                                                Text(typeLabel)
                                                Spacer(modifier = Modifier.weight(1f))
                                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                            }
                                            DropdownMenu(expanded = typeDropdownExpanded, onDismissRequest = { typeDropdownExpanded = false }) {
                                                ActivityType.entries.forEach { type ->
                                                    DropdownMenuItem(text = { Text(type.getDisplayName()) }, onClick = { selectedType = type; typeDropdownExpanded = false })
                                                }
                                            }
                                        }
                                        Button(
                                            onClick = {
                                                if (runId != -1L) {
                                                    viewModel.viewModelScope.launch {
                                                        viewModel.updateRunName(runId, editableName)
                                                        viewModel.updateActivityType(runId, selectedType, KmpDependencies.appSettings.calorieProfile())
                                                        isEditingName = false
                                                        val updatedRun = viewModel.getRunDetails(runId)
                                                        runActivity = updatedRun
                                                        updatedRun?.let { runObj ->
                                                            actions.syncWithHealthConnect(runObj) { _, _ -> }
                                                            actions.triggerAutoExport(runObj)
                                                        }
                                                    }
                                                } else {
                                                    isEditingName = false
                                                }
                                            },
                                            modifier = Modifier.align(Alignment.End).padding(top = 8.dp)
                                        ) {
                                            Text(stringResource(Res.string.detail_save))
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = editableName.ifEmpty { selectedType.getDisplayName() },
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                IconButton(
                                                    onClick = { isEditingName = true },
                                                    modifier = Modifier.size(28.dp).padding(start = 4.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.Edit,
                                                        contentDescription = "Edit",
                                                        modifier = Modifier.size(16.dp),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (editableName.isNotEmpty()) {
                                                    "${selectedType.getDisplayName()} · ${run.startTime.toString().substringBefore("T")}"
                                                } else {
                                                    run.startTime.toString().substringBefore("T")
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // マップ下の各情報エリア
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (effectiveMapPinned) Modifier.weight(1f).verticalScroll(scrollState) else Modifier)
                                .padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(modifier = Modifier.height(16.dp))
                            actionButtons()

                            if (hasRouteDiscrepancy || previewRepairResult != null) {
                                val isMetricRepair = KmpDependencies.appSettings.isMetric
                                val unitDistLabel = stringResource(if (isMetricRepair) Res.string.unit_km else Res.string.unit_mi)
                                val activePreview = previewRepairResult
                                Surface(
                                    color = if (activePreview != null) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = if (activePreview != null) Icons.Default.AutoFixHigh else Icons.Default.Warning,
                                                contentDescription = null,
                                                tint = if (activePreview != null) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onErrorContainer
                                                },
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(
                                                    if (activePreview != null) Res.string.detail_route_repair_preview_title
                                                    else Res.string.detail_route_repair_title
                                                ),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (activePreview != null) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onErrorContainer
                                                },
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        if (activePreview == null) {
                                            val recStr = "${formatDistanceLocalized(rawRun.distanceMeters, isMetricRepair)} $unitDistLabel"
                                            val routeStr = "${formatDistanceLocalized(originalRouteDistMeters, isMetricRepair)} $unitDistLabel"
                                            Text(
                                                text = stringResource(Res.string.detail_route_repair_desc, recStr, routeStr),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Button(
                                                onClick = {
                                                    previewRepairResult = RouteDistanceRepairer.repairRoute(
                                                        route = rawRun.route,
                                                        targetDistanceMeters = rawRun.distanceMeters,
                                                    )
                                                },
                                                modifier = Modifier.align(Alignment.End),
                                            ) {
                                                Text(stringResource(Res.string.detail_route_repair_preview_btn))
                                            }
                                        } else {
                                            val beforeStr = "${formatDistanceLocalized(activePreview.originalRouteDistanceMeters, isMetricRepair)} $unitDistLabel"
                                            val afterStr = "${formatDistanceLocalized(activePreview.repairedRouteDistanceMeters, isMetricRepair)} $unitDistLabel"
                                            val targetStr = "${formatDistanceLocalized(activePreview.targetDistanceMeters, isMetricRepair)} $unitDistLabel"
                                            Text(
                                                text = stringResource(Res.string.detail_route_repair_preview_desc, beforeStr, afterStr, targetStr),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                OutlinedButton(
                                                    enabled = !isSavingRepair,
                                                    onClick = { previewRepairResult = null },
                                                ) {
                                                    Text(stringResource(Res.string.detail_route_repair_cancel_btn))
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Button(
                                                    enabled = !isSavingRepair,
                                                    onClick = {
                                                        isSavingRepair = true
                                                        coroutineScope.launch {
                                                            try {
                                                                viewModel.updateRunRoute(runId, activePreview.repairedRoute)
                                                                val updatedRun = rawRun.copy(route = activePreview.repairedRoute)
                                                                runActivity = updatedRun
                                                                previewRepairResult = null

                                                                val settings = KmpDependencies.appSettings
                                                                val isHcSynced = updatedRun.healthConnectId != null
                                                                val hasAutoExport =
                                                                    (settings.isAutoExportTcxEnabled && !settings.autoExportTcxUri.isNullOrBlank()) ||
                                                                    (settings.isAutoExportGpxEnabled && !settings.autoExportGpxUri.isNullOrBlank()) ||
                                                                    (settings.isAutoExportFitEnabled && !settings.autoExportFitUri.isNullOrBlank())
                                                                if (isHcSynced || hasAutoExport) {
                                                                    syncRepairToHealthConnect = isHcSynced
                                                                    syncRepairToAutoExport = hasAutoExport
                                                                    repairedRunPendingSync = updatedRun
                                                                }
                                                            } finally {
                                                                isSavingRepair = false
                                                            }
                                                        }
                                                    },
                                                ) {
                                                    Text(stringResource(Res.string.detail_route_repair_apply_btn))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                                val isMetric = KmpDependencies.appSettings.isMetric
                                Row(modifier = Modifier.padding(16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    if (showSkiStats) {
                                        // Downhill: vertical skied instead of distance travelled.
                                        StatItem(
                                            stringResource(Res.string.ski_stat_vertical),
                                            formatVertical(skiSummary.totalVerticalDropMeters, isMetric),
                                            stringResource(if (isMetric) Res.string.unit_m else Res.string.unit_ft).uppercase()
                                        )
                                        StatItem(stringResource(Res.string.ski_stat_runs), "${skiSummary.runCount}", "")
                                        StatItem(stringResource(Res.string.detail_stat_time), formatDuration(run.durationSeconds), "")
                                    } else {
                                        StatItem(
                                            stringResource(Res.string.detail_stat_distance),
                                            formatDistanceLocalized(run.distanceMeters, isMetric),
                                            stringResource(if (isMetric) Res.string.unit_km else Res.string.unit_mi).uppercase()
                                        )
                                        StatItem(stringResource(Res.string.detail_stat_time), formatDuration(run.durationSeconds), "")
                                        StatItem(
                                            stringResource(Res.string.detail_stat_calories),
                                            "${run.calories?.toInt() ?: 0}",
                                            stringResource(Res.string.unit_kcal)
                                        )
                                    }
                                }
                            }

                            if (showSkiStats) {
                                Spacer(modifier = Modifier.height(12.dp))
                                SkiSummaryCard(
                                    summary = skiSummary,
                                    isMetric = KmpDependencies.appSettings.isMetric,
                                    calories = run.calories,
                                )
                            }

                            if (run.avgCadence != null || run.avgPower != null) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                            if (run.avgCadence != null) {
                                                StatItem(
                                                    "Avg Cadence",
                                                    "${run.avgCadence?.toInt() ?: 0}",
                                                    "RPM"
                                                )
                                                StatItem(
                                                    "Max Cadence",
                                                    "${run.maxCadence?.toInt() ?: 0}",
                                                    "RPM"
                                                )
                                            }
                                            if (run.avgPower != null) {
                                                StatItem(
                                                    "Avg Power",
                                                    "${run.avgPower?.toInt() ?: 0}",
                                                    "W"
                                                )
                                                StatItem(
                                                    "Max Power",
                                                    "${run.maxPower?.toInt() ?: 0}",
                                                    "W"
                                                )
                                            }
                                        }

                                        // サイクリング向けアドバンスド指標（0除外平均ケイデンス、5分最大パワー）
                                        val nonZeroCadence = remember(run.route) {
                                            val nz = run.route.mapNotNull { it.cadence }.filter { it > 0 }
                                            if (nz.isNotEmpty()) nz.average().toInt() else null
                                        }
                                        val peak5mPower = remember(run.route) {
                                            val powers = run.route.mapNotNull { it.power }
                                            if (powers.size >= 10) {
                                                // サンプリング点から連続区間の最大平均を概算
                                                val windowSize = (powers.size / 10).coerceIn(5, 60)
                                                (0..(powers.size - windowSize)).maxOfOrNull { i ->
                                                    powers.subList(i, i + windowSize).average().toInt()
                                                }
                                            } else null
                                        }

                                        if (nonZeroCadence != null || peak5mPower != null) {
                                            Spacer(modifier = Modifier.height(12.dp))
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                            Spacer(modifier = Modifier.height(12.dp))
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                                if (nonZeroCadence != null) {
                                                    StatItem(
                                                        "Pedaling Avg",
                                                        "$nonZeroCadence",
                                                        "RPM (Non-0)"
                                                    )
                                                }
                                                if (peak5mPower != null) {
                                                    StatItem(
                                                        "Peak Power",
                                                        "$peak5mPower",
                                                        "W (Peak)"
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            WorkoutWeatherNotesCard(
                                selectedWeather = selectedWeather,
                                onWeatherChange = { selectedWeather = it },
                                temperatureInput = temperatureInput,
                                onTemperatureInputChange = { temperatureInput = it },
                                windSpeedInput = windSpeedInput,
                                onWindSpeedInputChange = { windSpeedInput = it },
                                windDirectionDeg = windDirectionDeg,
                                onWindDirectionDegChange = { windDirectionDeg = it },
                                notesInput = notesInput,
                                onNotesInputChange = { notesInput = it },
                                temperatureUnit = temperatureUnitSetting,
                                windSpeedUnit = windSpeedUnitSetting,
                                isConfirmMode = runId == -1L,
                                isEditing = isEditingWeatherNotes,
                                onStartEdit = { isEditingWeatherNotes = true },
                                onCancelEdit = {
                                    selectedWeather = WeatherCondition.fromNameOrNull(run.weatherCondition)
                                    temperatureInput = formatTemperatureInput(run.temperatureC, temperatureUnitSetting)
                                    windSpeedInput = formatWindSpeedInput(run.windSpeedMs, windSpeedUnitSetting)
                                    windDirectionDeg = run.windDirectionDeg
                                    notesInput = run.notes ?: ""
                                    isEditingWeatherNotes = false
                                },
                                onSaveEdit = {
                                    if (runId != -1L) {
                                        val parsedTemp = parseTemperatureToCelsius(temperatureInput, temperatureUnitSetting)
                                        val parsedWind = parseWindSpeedToMs(windSpeedInput, windSpeedUnitSetting)
                                        val trimmedNotes = notesInput.trim().ifEmpty { null }
                                        coroutineScope.launch {
                                            viewModel.updateRunWeatherAndNotes(
                                                id = runId,
                                                weatherCondition = selectedWeather?.name,
                                                temperatureC = parsedTemp,
                                                windSpeedMs = parsedWind,
                                                windDirectionDeg = windDirectionDeg,
                                                notes = trimmedNotes,
                                            )
                                            val updatedRun = viewModel.getRunDetails(runId)
                                            runActivity = updatedRun
                                            selectedWeather = WeatherCondition.fromNameOrNull(updatedRun?.weatherCondition)
                                            temperatureInput = formatTemperatureInput(updatedRun?.temperatureC, temperatureUnitSetting)
                                            windSpeedInput = formatWindSpeedInput(updatedRun?.windSpeedMs, windSpeedUnitSetting)
                                            windDirectionDeg = updatedRun?.windDirectionDeg
                                            notesInput = updatedRun?.notes ?: ""
                                            isEditingWeatherNotes = false
                                        }
                                    }
                                }
                            )

                            // 区間スプリット（1kmまたは1マイルごと）
                            val splits = remember(run.route, KmpDependencies.appSettings.isMetric) {
                                SplitCalculator.calculateSplits(
                                    route = run.route,
                                    isMetric = KmpDependencies.appSettings.isMetric
                                )
                            }
                            if (showSkiStats) {
                                // Downhill sessions are split by runs, not by km / mile.
                                Spacer(modifier = Modifier.height(16.dp))
                                SkiRunsTable(
                                    summary = skiSummary,
                                    enrichment = skiEnrichment,
                                    isMetric = KmpDependencies.appSettings.isMetric,
                                    isEdited = skiEdits != null,
                                    onRunClick = { skiRunTarget = SkiRunTarget.Existing(it) },
                                    onAddRun = if (canEditSkiRuns) ({ skiRunTarget = SkiRunTarget.Add }) else null,
                                    onResetEdits = if (canEditSkiRuns) ({ confirmSkiReset = true }) else null,
                                )
                            } else if (splits.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(16.dp))
                                SplitsTable(
                                    splits = splits,
                                    isMetric = KmpDependencies.appSettings.isMetric
                                )
                            }

                            Spacer(modifier = Modifier.height(24.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(Res.string.detail_performance_analysis), style = MaterialTheme.typography.titleMedium)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(imageVector = if (isDistanceBased) Icons.Default.Straighten else Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(text = if (isDistanceBased) stringResource(Res.string.detail_stat_distance) else stringResource(Res.string.detail_stat_time), style = MaterialTheme.typography.labelMedium)
                                    Switch(checked = isDistanceBased, onCheckedChange = { isDistanceBased = it }, modifier = Modifier.scale(0.7f))
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            fun <T> List<T>.downsample(maxPoints: Int): List<T> =
                                DetailChartCalculator.downsample(this, maxPoints)
                            val displayRoute = remember(run.route, isDistanceBased) {
                                if (isDistanceBased && run.route.size > 2) {
                                    DetailChartCalculator.sampleRouteByDistance(run.route, bucketCount = 100)
                                        .map { it.point }
                                } else {
                                    run.route
                                }
                            }

                            val isMetric = KmpDependencies.appSettings.isMetric
                            val trueAvgSpeed = if (run.durationSeconds > 0) {
                                (run.distanceMeters / run.durationSeconds).toFloat() * (if (isMetric) 3.6f else 2.23694f)
                            } else 0f

                            SimpleLineChart(
                                title = if (isDistanceBased) {
                                    if (isMetric) stringResource(Res.string.detail_chart_speed_dist_metric)
                                    else stringResource(Res.string.detail_chart_speed_dist_imperial)
                                } else {
                                    if (isMetric) stringResource(Res.string.detail_chart_speed_time_metric)
                                    else stringResource(Res.string.detail_chart_speed_time_imperial)
                                },
                                data = displayRoute.map { it.speed?.toFloat()?.let { s -> if (isMetric) s * 3.6f else s * 2.23694f } ?: 0f }.downsample(100),
                                color = Color(0xFF2196F3),
                                avgOverride = trueAvgSpeed
                            )
                            
                            // カロリーグラフの計算：一時停止・オートポーズ境界を除外して区間カロリーを算出する。
                            val calorieProfile = remember { KmpDependencies.appSettings.calorieProfile() }
                            val calorieIntervalData = remember(run.route, isDistanceBased, run.type, calorieProfile) {
                                DetailChartCalculator.calculateCalorieIntervals(
                                    route = run.route,
                                    isDistanceBased = isDistanceBased,
                                    type = run.type,
                                    profile = calorieProfile,
                                    maxPoints = 100,
                                )
                            }

                            SimpleBarChart(
                                title = if (isDistanceBased) {
                                    if (isMetric) stringResource(Res.string.detail_chart_calories_dist_metric)
                                    else stringResource(Res.string.detail_chart_calories_dist_imperial)
                                } else {
                                    if (isMetric) stringResource(Res.string.detail_chart_calories_time_metric)
                                    else stringResource(Res.string.detail_chart_calories_time_imperial)
                                },
                                data = calorieIntervalData,
                                color = Color(0xFFFF5722)
                            )

                            // Which charts mean something for this activity: steps only for
                            // on-foot activities (the watch still counts arm swings on a bike),
                            // altitude only outdoors, grade for road and mountain bikes.
                            val workoutDef = remember(run.type) { WorkoutTypeRegistry.getDefinition(run.type) }
                            val showSteps = workoutDef.stepCadenceWindowSec > 0 ||
                                (run.type == ActivityType.OTHER && run.route.any { (it.steps ?: 0) > 0 })
                            val showAltitude = workoutDef.usesGps && run.route.any { it.altitude != null }
                            val gradePoints = remember(run.route, run.type, isDistanceBased) {
                                if (run.type != ActivityType.CYCLING && run.type != ActivityType.MTB) {
                                    null
                                } else {
                                    DetailChartCalculator.gradePercent(run.route)?.let { grade ->
                                        val boundaries = if (isDistanceBased) {
                                            DetailChartCalculator.sampleRouteByDistance(run.route, bucketCount = 100)
                                                .map { it.routeIndex }
                                        } else {
                                            DetailChartCalculator.evenBoundaries(run.route.size, 100)
                                        }
                                        DetailChartCalculator.averageBetween(grade, boundaries)
                                    }
                                }
                            }

                            if (gradePoints != null) {
                                SimpleLineChart(
                                    title = when {
                                        !isDistanceBased -> stringResource(Res.string.detail_chart_grade_time)
                                        isMetric -> stringResource(Res.string.detail_chart_grade_dist_metric)
                                        else -> stringResource(Res.string.detail_chart_grade_dist_imperial)
                                    },
                                    data = gradePoints,
                                    color = Color(0xFF8D6E63)
                                )
                            }

                            if (showAltitude) SimpleLineChart(
                                title = if (isDistanceBased) {
                                    if (isMetric) stringResource(Res.string.detail_chart_altitude_dist_metric)
                                    else stringResource(Res.string.detail_chart_altitude_dist_imperial)
                                } else {
                                    if (isMetric) stringResource(Res.string.detail_chart_altitude_time_metric)
                                    else stringResource(Res.string.detail_chart_altitude_time_imperial)
                                },
                                data = displayRoute.map { it.altitude?.toFloat()?.let { a: Float -> if (isMetric) a else a * 3.28084f } ?: 0f }.downsample(100),
                                color = Color(0xFF4CAF50)
                            )
                            if (showSteps) SimpleLineChart(
                                title = if (isDistanceBased) {
                                    if (isMetric) stringResource(Res.string.detail_chart_steps_dist_metric)
                                    else stringResource(Res.string.detail_chart_steps_dist_imperial)
                                } else {
                                    if (isMetric) stringResource(Res.string.detail_chart_steps_time_metric)
                                    else stringResource(Res.string.detail_chart_steps_time_imperial)
                                },
                                data = displayRoute.map { it.steps?.toFloat() ?: 0f }.downsample(100),
                                color = Color(0xFFFF9800)
                            )
                            SimpleLineChart(
                                title = if (isDistanceBased) {
                                    if (isMetric) stringResource(Res.string.detail_chart_hr_dist_metric)
                                    else stringResource(Res.string.detail_chart_hr_dist_imperial)
                                } else {
                                    if (isMetric) stringResource(Res.string.detail_chart_hr_time_metric)
                                    else stringResource(Res.string.detail_chart_hr_time_imperial)
                                },
                                data = displayRoute.mapNotNull { it.heartRate?.toFloat() }.downsample(100),
                                color = Color(0xFFE91E63),
                                minScale = 0f,
                                maxScale = 200f,
                                avgOverride = run.avgHeartRate?.toFloat()
                            )

                            val cadencePoints = displayRoute.mapNotNull { it.cadence?.toFloat() }
                            if (cadencePoints.isNotEmpty()) {
                                SimpleLineChart(
                                    title = if (isDistanceBased) "Cadence (Distance) [RPM]" else "Cadence (Time) [RPM]",
                                    data = cadencePoints.downsample(100),
                                    color = Color(0xFF00BCD4),
                                    minScale = 0f,
                                    avgOverride = run.avgCadence?.toFloat()
                                )
                            }

                            val powerPoints = displayRoute.mapNotNull { it.power?.toFloat() }
                            if (powerPoints.isNotEmpty()) {
                                SimpleLineChart(
                                    title = if (isDistanceBased) "Power (Distance) [Watts]" else "Power (Time) [Watts]",
                                    data = powerPoints.downsample(100),
                                    color = Color(0xFF9C27B0),
                                    minScale = 0f,
                                    avgOverride = run.avgPower?.toFloat()
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            actionButtons()

                            if (runId != -1L) {
                                Spacer(modifier = Modifier.height(32.dp))
                                var isSyncing by remember { mutableStateOf(false) }
                                var syncMessage by remember { mutableStateOf<String?>(null) }
                                var syncErrorMessage by remember { mutableStateOf<String?>(null) }
                                val isSynced = run.healthConnectId != null

                                Button(
                                    onClick = {
                                        isSyncing = true
                                        syncErrorMessage = null
                                        actions.syncWithHealthConnect(run) { success, errorMsg ->
                                            isSyncing = false
                                            if (success) {
                                                syncMessage = "Synced"
                                                syncErrorMessage = null
                                                viewModel.viewModelScope.launch { viewModel.getRunDetails(runId)?.let { runActivity = it } }
                                            } else {
                                                syncMessage = "Failed"
                                                syncErrorMessage = errorMsg
                                            }
                                        }
                                    },
                                    enabled = !isSyncing,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = if (isSynced) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) else ButtonDefaults.buttonColors()
                                ) {
                                    if (isSyncing) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                                    } else {
                                        Icon(imageVector = Icons.Default.Sync, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(text = if (isSynced) stringResource(Res.string.detail_sync_hc_update) else stringResource(Res.string.detail_sync_hc))
                                    }
                                }
                                syncMessage?.let {
                                    val msg = if (it == "Synced") stringResource(Res.string.detail_synced) else stringResource(Res.string.detail_sync_failed)
                                    Text(text = msg, style = MaterialTheme.typography.labelSmall, color = if (it == "Synced") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                                }
                                syncErrorMessage?.let { err ->
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    if (err.contains("Permission", ignoreCase = true)) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        TextButton(
                                            onClick = { actions.requestHealthPermissions() }
                                        ) {
                                            Text(text = "Grant Permissions in Settings", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }

                                // Intervals.icu BYOK Sync (visible ONLY when explicitly enabled in Phone Settings)
                                val isIntervalsEnabled by KmpDependencies.appSettings.isIntervalsIcuEnabledFlow.collectAsState()
                                if (isIntervalsEnabled) {
                                    Spacer(modifier = Modifier.height(16.dp))
                                    var isIntervalsSyncing by remember { mutableStateOf(false) }
                                    var intervalsFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
                                    val isIntervalsSynced = run.intervalsSyncStatus == "SYNCED" || !run.intervalsActivityId.isNullOrBlank()
                                    val isIntervalsPending = run.intervalsSyncStatus == "PENDING"

                                    Surface(
                                        tonalElevation = 2.dp,
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = stringResource(Res.string.detail_intervals_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            val statusText = when {
                                                isIntervalsSynced && !run.intervalsActivityId.isNullOrBlank() ->
                                                    stringResource(Res.string.detail_intervals_status_synced_id, run.intervalsActivityId!!)
                                                isIntervalsSynced ->
                                                    stringResource(Res.string.detail_intervals_status_synced)
                                                isIntervalsPending ->
                                                    stringResource(Res.string.detail_intervals_status_pending)
                                                run.intervalsSyncStatus == "FAILED" ->
                                                    stringResource(Res.string.detail_intervals_status_failed)
                                                else ->
                                                    stringResource(Res.string.detail_intervals_status_not_synced)
                                            }
                                            Text(
                                                text = statusText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = when {
                                                    isIntervalsSynced -> MaterialTheme.colorScheme.primary
                                                    run.intervalsSyncStatus == "FAILED" -> MaterialTheme.colorScheme.error
                                                    else -> MaterialTheme.colorScheme.outline
                                                }
                                            )
                                            run.intervalsLastError?.takeIf { it.isNotBlank() }?.let { errText ->
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = errText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Button(
                                                onClick = {
                                                    isIntervalsSyncing = true
                                                    intervalsFeedback = null
                                                    actions.syncWithIntervalsIcu(run.id) { ok, msg ->
                                                        isIntervalsSyncing = false
                                                        intervalsFeedback = ok to (msg ?: if (ok) "Synced" else "Failed")
                                                        viewModel.viewModelScope.launch {
                                                            viewModel.getRunDetails(runId)?.let { runActivity = it }
                                                        }
                                                    }
                                                },
                                                enabled = !isIntervalsSyncing,
                                                modifier = Modifier.fillMaxWidth(),
                                                colors = if (isIntervalsSynced) {
                                                    ButtonDefaults.buttonColors(
                                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                                    )
                                                } else {
                                                    ButtonDefaults.buttonColors()
                                                }
                                            ) {
                                                if (isIntervalsSyncing) {
                                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                                } else {
                                                    Icon(
                                                        imageVector = if (isIntervalsSynced) Icons.Default.Sync else Icons.Default.CloudUpload,
                                                        contentDescription = null
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        stringResource(
                                                            if (isIntervalsSynced) Res.string.detail_intervals_update_btn
                                                            else Res.string.detail_intervals_upload_btn
                                                        )
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = stringResource(Res.string.detail_intervals_one_way_note),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                            intervalsFeedback?.let { (ok, msg) ->
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = msg,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(32.dp))
                        }
                    }
                } else {
                        // --- マップ全画面モード (振り返り用) ---
                        Box(modifier = Modifier.fillMaxSize()) {
                            RouteMapView(
                                points = run.route,
                                modifier = Modifier.fillMaxSize(),
                                isPrivacyMode = isPrivacyMapLocal,
                                isAutoCenter = false,
                                selectedIndex = playbackIndex,
                                zoomToTrackKey = zoomToTrackKey,
                                mapRotation = 0f,
                                notePins = voiceNotePins,
                                onNotePinClick = { selectedNotePin = it },
                                numberMarkers = runMarkers,
                            )

                            selectedNotePin?.let { pin ->
                                VoiceNotePinCalloutCard(
                                    pin = pin,
                                    onOpenInMaps = {
                                        actions.openLocationInMaps(pin.latitude, pin.longitude, pin.text)
                                    },
                                    onDismiss = { selectedNotePin = null },
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(horizontal = 64.dp, vertical = 16.dp)
                                        .statusBarsPadding()
                                        .zIndex(3f)
                                )
                            }

                            // 左上：戻るボタン
                            FilledIconButton(
                                onClick = { 
                                    isMapFullScreen = false
                                    playbackIndex = null
                                },
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(16.dp)
                                    .statusBarsPadding(),
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Exit Fullscreen")
                            }

                            // 著作権表示 (OSM)
                            val uriHandler = LocalUriHandler.current
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 8.dp)
                                    .statusBarsPadding()
                                    .graphicsLayer(alpha = 0.6f)
                                    .clickable { uriHandler.openUri("https://www.openstreetmap.org/copyright") },
                                color = Color.Black.copy(alpha = 0.2f),
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    text = "© OpenStreetMap contributors",
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }

                            SmallFloatingActionButton(
                                onClick = { zoomToTrackKey++ },
                                modifier = Modifier.align(Alignment.CenterEnd).padding(16.dp),
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            ) { Icon(Icons.Default.Refresh, contentDescription = "Fit Track") }

                            Surface(
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp).padding(bottom = 16.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                                shape = MaterialTheme.shapes.medium,
                                shadowElevation = 8.dp
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    val currentIndex = playbackIndex ?: (run.route.size - 1)
                                    val currentPoint = if (run.route.isNotEmpty()) run.route[currentIndex] else null
                                    
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val isMetric = KmpDependencies.appSettings.isMetric
                                        val distUnit = stringResource(if (isMetric) Res.string.unit_km else Res.string.unit_mi).uppercase()
                                        Text(
                                            text = formatDistanceLocalized(run.distanceMeters, isMetric) + " " + distUnit,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        currentPoint?.let {
                                            val speedLabel = stringResource(Res.string.settings_mid_item_speed)
                                            val speedValue = if (isMetric) (it.speed?.let { s -> s * 3.6 } ?: 0.0) else (it.speed?.let { s -> s * 2.23694 } ?: 0.0)
                                            val speedUnit = stringResource(if (isMetric) Res.string.unit_kmh else Res.string.unit_mph)
                                            Text(
                                                text = "$speedLabel: ${speedValue.toInt()} $speedUnit",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    
                                    Spacer(modifier = Modifier.height(8.dp))
                                    
                                    Slider(
                                        value = (playbackIndex ?: (run.route.size - 1)).toFloat(),
                                        onValueChange = { playbackIndex = it.toInt() },
                                        valueRange = 0f..(run.route.size - 1).coerceAtLeast(0).toFloat(),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
            } ?: Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
fun StatItem(label: String, value: String, unit: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text = value, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            if (unit.isNotEmpty()) {
                Spacer(modifier = Modifier.width(4.dp))
                Text(text = unit, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun formatDistanceLocalized(meters: Double, isMetric: Boolean): String {
    val dist = if (isMetric) meters / 1000.0 else meters / 1609.344
    val integerPart = dist.toInt()
    val fractionalPart = ((dist - integerPart.toDouble()) * 100).toInt().coerceIn(0, 99)
    val ff = if (fractionalPart < 10) "0$fractionalPart" else fractionalPart.toString()
    return "$integerPart.$ff"
}

private fun formatDistance(meters: Double): String {
    return formatDistanceLocalized(meters, true)
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    val mm = if (m < 10) "0$m" else "$m"
    val ss = if (s < 10) "0$s" else "$s"
    return if (h > 0) "$h:$mm:$ss" else "$mm:$ss"
}

@Composable
private fun VoiceNotePinCalloutCard(
    pin: VoiceNotePin,
    onOpenInMaps: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.widthIn(max = 280.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Text(
                        text = "#${pin.index}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = pin.header,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = pin.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            FilledTonalButton(
                onClick = onOpenInMaps,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Map,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(Res.string.detail_note_open_in_maps),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
