package hag1987haaa.pebble.iron

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.compose.runtime.collectAsState
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import hag1987haaa.pebble.iron.domain.tracker.RunState
import hag1987haaa.pebble.iron.presentation.*
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer
import hag1987haaa.pebble.iron.theme.IronColors
import hag1987haaa.pebble.iron.theme.IronTheme
import hag1987haaa.pebble.iron.util.toActivePlannedCourses
import hag1987haaa.pebble.iron.util.toActivePlannedPoints
import hag1987haaa.pebble.iron.util.getDisplayName
import org.jetbrains.compose.resources.stringResource
import kotlinx.datetime.Instant
import kotlinx.coroutines.flow.MutableStateFlow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(actions: AppActions) {
    val navController = rememberNavController()
    val status by RunState.status.collectAsState()
    val stats by RunState.currentStats.collectAsState()

    var lastRedirectedWorkoutStartStr by rememberSaveable { mutableStateOf<String?>(null) }

    // Open a workout just imported from a FIT file (e.g. a Bryton ride).
    LaunchedEffect(Unit) {
        FitImportUi.openRun.collect { runId -> navController.navigate("detail/$runId") }
    }

    LaunchedEffect(status, stats.startTime) {
        val currentBackStackEntry = navController.currentBackStackEntry
        val currentRoute = currentBackStackEntry?.destination?.route
        
        val isOnMainScreen = currentRoute == null || currentRoute.startsWith("main")
        val startTimeStr = stats.startTime?.toString()
        if (status == RunStatus.FINISHED && 
            startTimeStr != null && 
            startTimeStr != lastRedirectedWorkoutStartStr &&
            isOnMainScreen) {
            
            lastRedirectedWorkoutStartStr = startTimeStr
            navController.navigate("detail/-1") {
                launchSingleTop = true
            }
        }

        val isConfirming = currentRoute?.startsWith("detail") == true && 
                           currentBackStackEntry?.arguments?.getString("runId") == "-1"
        
        if (isConfirming && (status == RunStatus.RESULT || status == RunStatus.IDLE)) {
            val targetTab = if (status == RunStatus.RESULT) 1 else 0
            navController.navigate("main?tab=$targetTab") {
                popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    val themeMode by KmpDependencies.appSettings.themeModeFlow.collectAsState()
    IronTheme(themeMode) {
        NavHost(navController = navController, startDestination = "main") {
            composable(
                route = "main?tab={tab}",
                arguments = listOf(
                    navArgument("tab") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val tabArg = backStackEntry.arguments?.getString("tab")
                val tabIndex = tabArg?.toIntOrNull() ?: KmpDependencies.appSettings.lastMainTab

                MainScreen(
                    navController = navController,
                    actions = actions,
                    initialTab = tabIndex,
                    onRunSelected = { runId ->
                        navController.navigate("detail/$runId")
                    },
                    onShowLicenses = {
                        navController.navigate("licenses")
                    },
                    onShowSimulation = {
                        navController.navigate("map_simulation")
                    }
                )
            }
            composable("detail/{runId}") { backStackEntry ->
                val runId = backStackEntry.arguments?.getString("runId")?.toLong() ?: 0L
                DetailScreen(
                    runId = runId,
                    actions = actions,
                    onBack = {
                        if (runId == -1L) {
                            val targetTab = if (status == RunStatus.RESULT) 1 else 0
                            navController.navigate("main?tab=$targetTab") {
                                popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                                launchSingleTop = true
                            }
                        } else {
                            if (!navController.popBackStack()) {
                                navController.navigate("main?tab=1") {
                                    popUpTo(navController.graph.findStartDestination().id) { inclusive = false }
                                    launchSingleTop = true
                                }
                            }
                        }
                    }
                )
            }
            composable("licenses") {
                LicenseScreen(onBack = { 
                    navController.popBackStack()
                })
            }
            composable("map_simulation") {
                MapSimulationScreen(
                    actions = actions,
                    onBack = {
                        navController.popBackStack()
                    }
                )
            }
        }
        // Asks what to do when an imported ride overlaps a workout already in Iron.
        FitImportDialog()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    navController: NavHostController,
    actions: AppActions, 
    initialTab: Int = KmpDependencies.appSettings.lastMainTab, 
    onRunSelected: (Long) -> Unit, 
    onShowLicenses: () -> Unit,
    onShowSimulation: () -> Unit
) {
    val viewModel: SettingsViewModel = viewModel { SettingsViewModel(KmpDependencies.appSettings) }
    var currentTabIdx by rememberSaveable { mutableIntStateOf(initialTab) }

    val onTabSelected: (Int) -> Unit = { index ->
        if (currentTabIdx != index) {
            currentTabIdx = index
            KmpDependencies.appSettings.lastMainTab = index
            KmpDependencies.appSettings.save()
        }
    }

    LaunchedEffect(initialTab) {
        currentTabIdx = initialTab
    }

    var pendingHistoryAction by remember { mutableStateOf<String?>(null) }

    pendingHistoryAction?.let { actionKey ->
        val (dialogTitle, dialogBody, onConfirmAction) = when (actionKey) {
            "backup" -> Triple(
                stringResource(Res.string.history_backup_dialog_title),
                stringResource(Res.string.history_backup_dialog_body),
                { actions.exportData() }
            )
            "restore" -> Triple(
                stringResource(Res.string.history_restore_dialog_title),
                stringResource(Res.string.history_restore_dialog_body),
                { actions.importData() }
            )
            else -> Triple(
                stringResource(Res.string.history_fit_import_dialog_title),
                stringResource(Res.string.history_fit_import_dialog_body),
                { actions.importFitFiles() }
            )
        }
        AlertDialog(
            onDismissRequest = { pendingHistoryAction = null },
            title = { Text(dialogTitle) },
            text = { Text(dialogBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingHistoryAction = null
                        onConfirmAction()
                    }
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingHistoryAction = null }) {
                    Text(stringResource(Res.string.run_btn_cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            if (currentTabIdx == 1) {
                TopAppBar(
                    title = { Text(stringResource(Res.string.nav_history)) },
                    actions = {
                        IconButton(onClick = { pendingHistoryAction = "backup" }) {
                            Icon(Icons.Default.Share, contentDescription = "Export")
                        }
                        IconButton(onClick = { pendingHistoryAction = "restore" }) {
                            Icon(Icons.Default.Add, contentDescription = "Import")
                        }
                        IconButton(onClick = { pendingHistoryAction = "fit_import" }) {
                            Icon(Icons.Default.FileOpen, contentDescription = stringResource(Res.string.fit_import_btn))
                        }
                    }
                )
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTabIdx == 0,
                    onClick = { onTabSelected(0) },
                    icon = { Icon(Icons.Default.DirectionsRun, null) },
                    label = { Text(stringResource(Res.string.nav_home)) }
                )
                NavigationBarItem(
                    selected = currentTabIdx == 1,
                    onClick = { onTabSelected(1) },
                    icon = { Icon(Icons.Default.History, null) },
                    label = { Text(stringResource(Res.string.nav_history)) }
                )
                NavigationBarItem(
                    selected = currentTabIdx == 2,
                    onClick = { onTabSelected(2) },
                    icon = { Icon(Icons.Default.Settings, null) },
                    label = { Text(stringResource(Res.string.nav_settings)) }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (currentTabIdx) {
                0 -> RunScreen(actions)
                1 -> HistoryScreen(actions, onRunSelected = onRunSelected)
                2 -> SettingsScreen(actions = actions, onShowLicenses = onShowLicenses, onShowSimulation = onShowSimulation)
            }
        }
    }
}

@Composable
fun RunScreen(actions: AppActions) {
    val viewModel: RunViewModel = viewModel { RunViewModel() }
    val stats by viewModel.statistics.collectAsState()
    val status by RunState.status.collectAsState()
    val isMetric = KmpDependencies.appSettings.isMetric
    
    val privacyModeFlow = remember {
        try {
            KmpDependencies.appSettings.isPrivacyMapModeEnabledFlow
        } catch (e: Exception) {
            MutableStateFlow(false)
        }
    }
    val isPrivacyMode by privacyModeFlow.collectAsState()

    var expanded by remember { mutableStateOf(false) }
    
    var isMapFullScreen by rememberSaveable { mutableStateOf(false) }
    var isAutoCenter by rememberSaveable { mutableStateOf(true) }
    var isHeadingUp by rememberSaveable { mutableStateOf(false) }
    var zoomToTrackKey by remember { mutableStateOf(0) }

    val savedCourses by KmpDependencies.appSettings.savedGpxCoursesFlow.collectAsState()
    var showCourseSheet by rememberSaveable { mutableStateOf(false) }

    val mapRouteColor by KmpDependencies.appSettings.mapRouteColorFlow.collectAsState()
    val mapPlannedColor by KmpDependencies.appSettings.mapPlannedColorFlow.collectAsState()
    val mapLocationColor by KmpDependencies.appSettings.mapLocationColorFlow.collectAsState()

    val activePlannedCourses = remember(savedCourses) {
        savedCourses.toActivePlannedCourses()
    }
    val currentLoc = stats.currentLocation
    val trackedPoints = remember(stats.route, currentLoc) {
        if (stats.route.any { it.latitude != 0.0 || it.longitude != 0.0 }) {
            stats.route
        } else {
            currentLoc?.let { listOf(it) } ?: emptyList()
        }
    }

    // Downhill: number the runs on the map instead of marking every km / mile.
    val liveRunMarkers = remember(stats.activityType, stats.skiSummary, stats.route) {
        if (!SkiRunAnalyzer.isDownhillActivity(stats.activityType)) null
        else stats.skiSummary?.runs?.mapNotNull { r ->
            stats.route.getOrNull(r.startIndex)?.let { p -> MapNumberMarker(p.latitude, p.longitude, r.number, "#${r.number}") }
        } ?: emptyList()
    }
    val currentBearing = stats.route.lastOrNull()?.bearing?.toFloat() ?: 0f
    val mapRotation = if (isHeadingUp) currentBearing else 0f

    BackPressHandler(enabled = isMapFullScreen) {
        isMapFullScreen = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. 地図エリア
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isMapFullScreen) 0.dp else 300.dp)
            ) {
                if (!isMapFullScreen) {
                    RouteMapView(
                        points = trackedPoints,
                        modifier = Modifier.fillMaxSize(),
                        plannedCourses = activePlannedCourses,
                        routeColor = Color(mapRouteColor.argbColor),
                        plannedCourseColor = Color(mapPlannedColor.argbColor),
                        locationMarkerColor = Color(mapLocationColor.argbColor),
                        isPrivacyMode = isPrivacyMode,
                        isAutoCenter = isAutoCenter,
                        zoomToTrackKey = zoomToTrackKey,
                        mapRotation = mapRotation,
                        numberMarkers = liveRunMarkers,
                    )
                    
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
                            contentDescription = "Expand Map"
                        )
                    }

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
                }
            }

            // 2. メイン表示エリア
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Top
                ) {
                    if (status != RunStatus.IDLE) {
                        val gpsStatusColor = if (stats.hasGpsFix) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        val usesGps = hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry.getDefinition(stats.activityType).usesGps
                        Text(
                            text = when {
                                !usesGps -> "INDOOR (GPS OFF)"
                                stats.hasGpsFix -> "GPS FIXED"
                                else -> "SEARCHING GPS..."
                            },
                            color = if (!usesGps) MaterialTheme.colorScheme.secondary else gpsStatusColor,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                    } else {
                        Spacer(modifier = Modifier.height(24.dp))
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    val enabledActivityTypeNames by KmpDependencies.appSettings.enabledActivityTypesFlow.collectAsState()
                    val orderedActivityTypes = remember(enabledActivityTypeNames) {
                        enabledActivityTypeNames.mapNotNull { name ->
                            ActivityType.entries.find { it.name == name }
                        }.ifEmpty { ActivityType.entries }
                    }

                    if (status == RunStatus.IDLE) {
                        Box {
                            OutlinedButton(onClick = { expanded = true }) {
                                Text(stats.activityType.getDisplayName())
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                orderedActivityTypes.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type.getDisplayName()) },
                                        onClick = {
                                            actions.setActivityType(type)
                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            text = stats.activityType.getDisplayName(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                    Text(text = stats.formattedTime, fontSize = 64.sp, fontWeight = FontWeight.Bold)
                    Text(text = "DURATION", style = MaterialTheme.typography.labelLarge)

                    Spacer(modifier = Modifier.height(24.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stats.formattedDistance, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            Text(text = if (isMetric) "KM" else "MI", style = MaterialTheme.typography.labelMedium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stats.formattedPace, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry.getDefinition(stats.activityType).preferSpeedOverPace) "SPEED" else "PACE",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stats.currentHeartRate?.toString() ?: "--",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (stats.hrSource == "BLE" && stats.isBleHrActive) Color(IronColors.HEART_RATE_PINK) else MaterialTheme.colorScheme.onSurface
                            )
                            Text(text = "BPM", style = MaterialTheme.typography.labelMedium)
                        }
                        if (stats.currentCadence != null || stats.isBleCscActive) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = stats.currentCadence?.toString() ?: "--",
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(text = "RPM", style = MaterialTheme.typography.labelMedium)
                                stats.nonZeroAvgCadence?.let {
                                    Text(
                                        text = "Avg ${it.toInt()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                        if (stats.currentPower != null || stats.isBlePowerActive) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                // 瞬時値の乱高下を防ぐため 3秒平均を優先表示（サイコン標準）
                                val pwrDisplay = stats.power3s?.toString() ?: stats.currentPower?.toString() ?: "--"
                                Text(
                                    text = pwrDisplay,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFFFB300)
                                )
                                Text(text = "W (3s)", style = MaterialTheme.typography.labelMedium)
                                stats.power5m?.let {
                                    Text(
                                        text = "5m ${it}W",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))
                    
                    val isOutdoorActivity = hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry.getDefinition(stats.activityType).usesGps
                    // Low watch battery: heart rate stops if the watch runs flat mid-workout.
                    val lowWatchBattery by RunState.lowWatchBatteryPercent.collectAsState()
                    val lowBatteryPercent = lowWatchBattery
                    if ((status == RunStatus.PREPARING || status == RunStatus.READY) && lowBatteryPercent != null) {
                        LowWatchBatteryCard(lowBatteryPercent)
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    when (status) {
                        RunStatus.IDLE -> Button(
                            onClick = { actions.prepareTracking() },
                            modifier = Modifier.fillMaxWidth().height(64.dp)
                        ) {
                            Text(if (isOutdoorActivity) "PREPARE" else "PREPARE (INDOOR)")
                        }
                        RunStatus.PREPARING, RunStatus.READY -> {
                           Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth().height(64.dp)) {
                               Button(onClick = { actions.discardTracking() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error), modifier = Modifier.weight(0.4f).fillMaxHeight()) { Text("CANCEL") }
                               Button(onClick = { actions.startTracking() }, enabled = status == RunStatus.READY, modifier = Modifier.weight(0.6f).fillMaxHeight()) { Text("START") }
                           }
                        }
                        RunStatus.ACTIVE -> Button(onClick = { actions.pauseTracking() }, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("PAUSE") }
                        RunStatus.PAUSED -> Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (stats.isAutoPaused) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = stringResource(Res.string.status_auto_paused),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth().height(64.dp)) {
                                Button(onClick = { actions.resumeTracking() }, modifier = Modifier.weight(1f).fillMaxHeight()) { Text("RESUME") }
                                Button(onClick = { actions.finishTracking() }, modifier = Modifier.weight(1f).fillMaxHeight(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("FINISH") }
                            }
                        }
                        RunStatus.FINISHED -> { Text("PROCESSING...") }
                        RunStatus.RESULT -> { Button(onClick = { actions.resetTracking() }, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("RESET") } }
                    }
                }

                // 前面層: ソースインジケーター（通常画面では中央メトリクスと重複する数値を省略）
                SourceIndicatorList(
                    stats = stats,
                    showValues = false,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(top = 64.dp, start = 8.dp)
                )

                // 前面層: コース管理バッジボタン
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 64.dp, end = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CourseBadge(
                        activeCount = savedCourses.count { it.isEnabled },
                        totalCount = savedCourses.size,
                        onClick = { showCourseSheet = true }
                    )

                    PrivacyBadge(
                        isPrivacyMode = isPrivacyMode,
                        onToggle = {
                            val next = !isPrivacyMode
                            KmpDependencies.appSettings.isPrivacyMapModeEnabled = next
                            KmpDependencies.appSettings.save()
                        }
                    )
                }
            }
        }

        // --- 3. マップ全画面オーバーレイ ---
        if (isMapFullScreen) {
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                RouteMapView(
                    points = trackedPoints,
                    modifier = Modifier.fillMaxSize(),
                    plannedCourses = activePlannedCourses,
                    routeColor = Color(mapRouteColor.argbColor),
                    plannedCourseColor = Color(mapPlannedColor.argbColor),
                    locationMarkerColor = Color(mapLocationColor.argbColor),
                    isPrivacyMode = isPrivacyMode,
                    isAutoCenter = isAutoCenter,
                    zoomToTrackKey = zoomToTrackKey,
                    mapRotation = mapRotation,
                    numberMarkers = liveRunMarkers,
                )

                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(16.dp)
                        .statusBarsPadding(),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    shape = MaterialTheme.shapes.medium,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stats.formattedTime, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(text = "DURATION", style = MaterialTheme.typography.labelSmall)
                        }
                        VerticalDivider(modifier = Modifier.height(30.dp).padding(horizontal = 16.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = stats.formattedDistance, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(text = if (isMetric) "KM" else "MI", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                FilledIconButton(
                    onClick = { isMapFullScreen = false },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(16.dp)
                        .statusBarsPadding(),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Exit Fullscreen")
                }

                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = { zoomToTrackKey++ },
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    ) { Icon(Icons.Default.Refresh, contentDescription = "Fit Track") }

                    SmallFloatingActionButton(
                        onClick = { isAutoCenter = !isAutoCenter },
                        containerColor = if (isAutoCenter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        contentColor = if (isAutoCenter) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    ) { Icon(Icons.Default.MyLocation, contentDescription = "Toggle Auto-Center") }

                    SmallFloatingActionButton(
                        onClick = { isHeadingUp = !isHeadingUp },
                        containerColor = if (isHeadingUp) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        contentColor = if (isHeadingUp) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface,
                    ) { 
                        Icon(
                            imageVector = if (isHeadingUp) Icons.Default.Navigation else Icons.Default.Explore, 
                            contentDescription = "Orientation Mode",
                            modifier = Modifier.graphicsLayer(rotationZ = if (isHeadingUp) 0f else -currentBearing)
                        ) 
                    }
                }

                SourceIndicatorList(
                    stats = stats,
                    showValues = true,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp)
                )
            }
        }

        if (showCourseSheet) {
            GpxCoursesSheet(
                actions = actions,
                onDismissRequest = { showCourseSheet = false }
            )
        }
    }
}

@Composable
private fun CourseBadge(
    activeCount: Int,
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasActive = activeCount > 0
    val activeColor = MaterialTheme.colorScheme.primary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .background(if (hasActive) activeColor.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(4.dp)
    ) {
        if (totalCount > 0) {
            Text(
                text = if (hasActive) "$activeCount ON" else "$totalCount",
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (hasActive) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 9.sp
            )
        }
        Icon(
            imageVector = Icons.Default.AltRoute,
            contentDescription = "Courses",
            modifier = Modifier.size(if (totalCount > 0) 18.dp else 22.dp),
            tint = if (hasActive) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "COURSE",
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = if (hasActive) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PrivacyBadge(
    isPrivacyMode: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val backgroundColor = if (isPrivacyMode) {
        activeColor.copy(alpha = 0.15f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val contentColor = if (isPrivacyMode) {
        activeColor
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onToggle() }
            .background(backgroundColor)
            .padding(4.dp)
    ) {
        Text(
            text = if (isPrivacyMode) "ON" else "OFF",
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            color = contentColor,
            lineHeight = 9.sp
        )
        Icon(
            imageVector = if (isPrivacyMode) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            contentDescription = "Privacy Map",
            modifier = Modifier.size(18.dp),
            tint = contentColor
        )
        Text(
            text = "PRIVACY",
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = contentColor
        )
    }
}

@Composable
private fun SourceIndicatorList(
    stats: hag1987haaa.pebble.iron.domain.tracker.RunStatistics,
    showValues: Boolean = false,
    modifier: Modifier = Modifier
) {
    val def = hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry.getDefinition(stats.activityType)
    val isStepBased = def.stepCadenceWindowSec > 0

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SourceBadge(
            icon = if (stats.hrSource == "BLE") Icons.Default.Bluetooth else Icons.Default.Watch,
            label = stats.hrSource,
            value = if (showValues && (stats.currentHeartRate ?: 0) > 0) stats.currentHeartRate.toString() else null,
            isActive = (stats.currentHeartRate ?: 0) > 0,
            activeColor = if (stats.hrSource == "BLE") Color(IronColors.HEART_RATE_PINK) else MaterialTheme.colorScheme.primary
        )
        if (def.usesGps) {
            SourceBadge(
                icon = Icons.Default.GpsFixed,
                label = "GPS",
                value = if (stats.hasGpsFix) "FIX" else null,
                isActive = stats.hasGpsFix,
                activeColor = MaterialTheme.colorScheme.primary
            )
        }
        if (isStepBased) {
            SourceBadge(
                icon = Icons.Default.DirectionsRun,
                label = "Watch",
                value = if (showValues && stats.steps > 0) stats.steps.toString() else null,
                isActive = stats.steps > 0,
                activeColor = MaterialTheme.colorScheme.secondary
            )
        }
        if (stats.isBleCscActive || stats.currentCadence != null) {
            SourceBadge(
                icon = Icons.Default.DirectionsBike,
                label = "CSC",
                value = if (showValues) stats.currentCadence?.let { "$it" } else null,
                isActive = stats.isBleCscActive,
                activeColor = MaterialTheme.colorScheme.primary
            )
        }
        if (stats.isBlePowerActive || stats.currentPower != null) {
            SourceBadge(
                icon = Icons.Default.Bolt,
                label = "PWR",
                value = if (showValues) stats.currentPower?.let { "$it" } else null,
                isActive = stats.isBlePowerActive,
                activeColor = Color(0xFFFFB300)
            )
        }
    }
}

@Composable
private fun SourceBadge(icon: ImageVector, label: String, value: String? = null, isActive: Boolean, activeColor: Color) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isActive) activeColor.copy(alpha = 0.1f) else Color.Transparent)
            .padding(4.dp)
    ) {
        if (value != null && isActive) {
            Text(text = value, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = activeColor, lineHeight = 9.sp)
        }
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(if (value != null && isActive) 18.dp else 22.dp),
            tint = if (isActive) activeColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
        Text(text = label, fontSize = 8.sp, fontWeight = FontWeight.Bold, color = if (isActive) activeColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    }
}

@Composable
private fun LowWatchBatteryCard(percent: Int) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(androidx.compose.material.icons.Icons.Default.BatteryAlert, contentDescription = null)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    stringResource(Res.string.watch_battery_low_title, percent),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(stringResource(Res.string.watch_battery_low_desc), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
