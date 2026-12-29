package hag1987haaa.pebble.iron.presentation

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.util.getDisplayName
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.settings.CockpitSlotType
import hag1987haaa.pebble.iron.domain.settings.MapColorPreset
import org.jetbrains.compose.resources.stringResource

@Composable
fun WatchSettingsTab(viewModel: SettingsViewModel, actions: AppActions) {
    val hrInterval by viewModel.hrSamplingInterval.collectAsState()
    val notifDistanceStep by viewModel.notifDistanceStep.collectAsState()
    val notifTime by viewModel.notifTime.collectAsState()
    val isAutoLaunchDistEnabled by viewModel.isAutoLaunchDistEnabled.collectAsState()
    val isAutoLaunchTimeEnabled by viewModel.isAutoLaunchTimeEnabled.collectAsState()
    val isMetric by viewModel.isMetric.collectAsState()

    var isNotifExpanded by remember { mutableStateOf(false) }
    var isCockpitExpanded by remember { mutableStateOf(false) }
    val cockpitSlots by viewModel.cockpitSlots.collectAsState()
    val activityCockpitSlots by viewModel.activityCockpitSlots.collectAsState()
    val enabledActivityTypeNames by viewModel.enabledActivityTypes.collectAsState()
    // null = the shared layout used by every activity without its own
    var cockpitActivity by remember { mutableStateOf<ActivityType?>(null) }
    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(16.dp)) {
        // 1. ウォッチ通知・コックピット表示（共通）
        SettingsSectionHeader(stringResource(Res.string.settings_section_common))
        ExpandableSubSection(
            title = stringResource(Res.string.settings_section_notification),
            expanded = isNotifExpanded,
            onToggle = { isNotifExpanded = !isNotifExpanded }
        ) {
            NotificationSettingsContent(
                notifDistanceStep = notifDistanceStep,
                time = notifTime,
                launchDist = isAutoLaunchDistEnabled,
                launchTime = isAutoLaunchTimeEnabled,
                isMetric = isMetric,
                viewModel = viewModel
            )
        }
        Spacer(Modifier.height(8.dp))
        ExpandableSubSection(
            title = stringResource(Res.string.settings_cockpit_title),
            expanded = isCockpitExpanded,
            onToggle = { isCockpitExpanded = !isCockpitExpanded }
        ) {
            val activityChoices = enabledActivityTypeNames
                .mapNotNull { name -> ActivityType.entries.find { it.name == name } }
                .ifEmpty { ActivityType.entries }
            val selected = cockpitActivity
            val isCustom = selected != null && activityCockpitSlots.containsKey(selected.name)
            CockpitActivitySelector(
                choices = activityChoices,
                customized = activityCockpitSlots.keys,
                selected = selected,
                onSelect = { cockpitActivity = it },
            )
            CockpitSlotsSettingsContent(
                slots = selected?.let { activityCockpitSlots[it.name] } ?: cockpitSlots,
                onSlotChange = { idx, slotId ->
                    if (selected == null) viewModel.updateCockpitSlot(idx, slotId)
                    else viewModel.updateCockpitSlot(selected, idx, slotId)
                },
                onReset = {
                    if (selected == null) viewModel.resetCockpitSlots()
                    else viewModel.clearCockpitSlots(selected)
                },
                layoutNote = when {
                    selected == null -> stringResource(Res.string.settings_cockpit_shared_note)
                    isCustom -> stringResource(Res.string.settings_cockpit_custom_note, selected.getDisplayName())
                    else -> stringResource(Res.string.settings_cockpit_follows_shared_note, selected.getDisplayName())
                },
                resetLabel = if (selected != null && isCustom) stringResource(Res.string.settings_cockpit_use_shared) else null,
                showReset = selected == null || isCustom,
            )
        }

        // 2. 心拍サンプリング設定
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_hr_interval))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(stringResource(Res.string.settings_hr_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(12.dp))
                HrIntervalSelector(hrInterval) { viewModel.updateHrSamplingInterval(it) }
            }
        }

        // 3. マップ表示・操作設定（共通）
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_map))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            MapSettingsContent(viewModel)
        }

        // 4. デバイス連携
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_device))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            val (showPebbleDialog, setShowPebbleDialog) = remember { mutableStateOf(false) }
            LocalPebblePermissionDialog.current.Show(show = showPebbleDialog, onDismiss = { setShowPebbleDialog(false) })
            ListItem(
                headlineContent = { Text(stringResource(Res.string.settings_pebble_app_title)) },
                supportingContent = { Text(stringResource(Res.string.settings_pebble_app_desc)) },
                leadingContent = { Icon(Icons.Default.Watch, null) },
                trailingContent = { TextButton(onClick = { setShowPebbleDialog(true) }) { Text(stringResource(Res.string.settings_button_configure)) } }
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun cockpitSlotLabel(slot: CockpitSlotType): String = when (slot) {
    CockpitSlotType.NONE -> stringResource(Res.string.cockpit_metric_none)
    CockpitSlotType.DISTANCE -> stringResource(Res.string.cockpit_metric_distance)
    CockpitSlotType.STEPS -> stringResource(Res.string.cockpit_metric_steps)
    CockpitSlotType.HEART_RATE -> stringResource(Res.string.cockpit_metric_hr)
    CockpitSlotType.CLOCK -> stringResource(Res.string.cockpit_metric_clock)
    CockpitSlotType.AVG_HR -> stringResource(Res.string.cockpit_metric_avg_hr)
    CockpitSlotType.MAX_HR -> stringResource(Res.string.cockpit_metric_max_hr)
    CockpitSlotType.CALORIES -> stringResource(Res.string.cockpit_metric_calories)
    CockpitSlotType.ELEVATION_GAIN -> stringResource(Res.string.cockpit_metric_elev_gain)
    CockpitSlotType.ALTITUDE -> stringResource(Res.string.cockpit_metric_altitude)
    CockpitSlotType.AVG_PACE -> stringResource(Res.string.cockpit_metric_avg_pace)
    CockpitSlotType.AVG_SPEED -> stringResource(Res.string.cockpit_metric_avg_speed)
    CockpitSlotType.AVG_POWER -> stringResource(Res.string.cockpit_metric_avg_power)
    CockpitSlotType.AVG_CADENCE -> stringResource(Res.string.cockpit_metric_avg_cadence)
    CockpitSlotType.SKI_DESCENT -> stringResource(Res.string.cockpit_metric_ski_descent)
    CockpitSlotType.SKI_RUNS -> stringResource(Res.string.cockpit_metric_ski_runs)
    CockpitSlotType.SKI_MAX_SPEED -> stringResource(Res.string.cockpit_metric_ski_max_speed)
}

private fun cockpitSlotIcon(slot: CockpitSlotType): ImageVector = when (slot) {
    CockpitSlotType.NONE -> Icons.Default.VisibilityOff
    CockpitSlotType.DISTANCE -> Icons.Default.LocationOn
    CockpitSlotType.STEPS -> Icons.Default.DirectionsRun
    CockpitSlotType.HEART_RATE -> Icons.Default.Favorite
    CockpitSlotType.CLOCK -> Icons.Default.Schedule
    CockpitSlotType.AVG_HR -> Icons.Default.MonitorHeart
    CockpitSlotType.MAX_HR -> Icons.Default.FavoriteBorder
    CockpitSlotType.CALORIES -> Icons.Default.LocalFireDepartment
    CockpitSlotType.ELEVATION_GAIN -> Icons.Default.TrendingUp
    CockpitSlotType.ALTITUDE -> Icons.Default.Terrain
    CockpitSlotType.AVG_PACE -> Icons.Default.Timer
    CockpitSlotType.AVG_SPEED -> Icons.Default.Speed
    CockpitSlotType.AVG_POWER -> Icons.Default.Bolt
    CockpitSlotType.AVG_CADENCE -> Icons.Default.Loop
    CockpitSlotType.SKI_DESCENT -> Icons.Default.DownhillSkiing
    CockpitSlotType.SKI_RUNS -> Icons.Default.Snowboarding
    CockpitSlotType.SKI_MAX_SPEED -> Icons.Default.Air
}

private fun cockpitSlotSampleValue(slot: CockpitSlotType): String = when (slot) {
    CockpitSlotType.NONE -> "---"
    CockpitSlotType.DISTANCE -> "1.26"
    CockpitSlotType.STEPS -> "110"
    CockpitSlotType.HEART_RATE -> "90"
    CockpitSlotType.CLOCK -> "12:34"
    CockpitSlotType.AVG_HR -> "148"
    CockpitSlotType.MAX_HR -> "172"
    CockpitSlotType.CALORIES -> "320"
    CockpitSlotType.ELEVATION_GAIN -> "145"
    CockpitSlotType.ALTITUDE -> "420"
    CockpitSlotType.AVG_PACE -> "5:12"
    CockpitSlotType.AVG_SPEED -> "24.5"
    CockpitSlotType.AVG_POWER -> "185"
    CockpitSlotType.AVG_CADENCE -> "82"
    CockpitSlotType.SKI_DESCENT -> "8420"
    CockpitSlotType.SKI_RUNS -> "14"
    CockpitSlotType.SKI_MAX_SPEED -> "62.3"
}

@Composable
private fun CockpitActivitySelector(
    choices: List<ActivityType>,
    customized: Set<String>,
    selected: ActivityType?,
    onSelect: (ActivityType?) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(Res.string.settings_cockpit_all_activities)) },
        )
        choices.forEach { type ->
            FilterChip(
                selected = selected == type,
                onClick = { onSelect(type) },
                label = { Text(type.getDisplayName()) },
                leadingIcon = if (type.name in customized) {
                    { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp)) }
                } else null,
            )
        }
    }
}

@Composable
private fun CockpitSlotsSettingsContent(
    slots: List<Int>,
    onSlotChange: (Int, Int) -> Unit,
    onReset: () -> Unit,
    layoutNote: String? = null,
    resetLabel: String? = null,
    showReset: Boolean = true,
) {
    val normalized = CockpitSlotType.normalizeSlots(slots)

    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(Res.string.settings_cockpit_desc),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.fillMaxWidth()
        )
        if (layoutNote != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = layoutNote,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(14.dp))

        // Pebble Watch ビジュアルプレビュー（中段4セルを直接タップして選択）
        PebbleCockpitInteractiveMockup(
            slots = normalized,
            onSlotChange = onSlotChange
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(Res.string.settings_cockpit_tap_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )

        Spacer(Modifier.height(4.dp))
        if (showReset) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onReset) {
                    Text(resetLabel ?: stringResource(Res.string.settings_cockpit_reset))
                }
            }
        }
    }
}

@Composable
private fun PebbleCockpitInteractiveMockup(
    slots: List<Int>,
    onSlotChange: (Int, Int) -> Unit
) {
    val bezelColor = Color(0xFF2B2D30)
    val bezelBorder = Color(0xFF4A4D52)
    val bandColor = Color(0xFF1F2124)
    val screenBg = Color(0xFF0E0F11)

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // 上ストラップ
        Box(
            modifier = Modifier
                .width(116.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                .background(bandColor)
        )

        // 本体 + 左右の物理ボタン
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 左ボタン (BACK)
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp))
                    .background(bezelBorder)
            )

            // ウォッチベゼル
            Box(
                modifier = Modifier
                    .width(276.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(bezelColor)
                    .border(2.dp, bezelBorder, RoundedCornerShape(22.dp))
                    .padding(12.dp)
            ) {
                // 画面（黒背景 + 右端にアクションバー）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(screenBg)
                        .border(1.dp, Color(0xFF3A3C40), RoundedCornerShape(10.dp))
                ) {
                    // メイン表示エリア
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // 上段: 経過時間モック
                        Text(
                            text = "35:15",
                            color = Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.sp
                        )

                        Spacer(Modifier.height(4.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.65f), thickness = 1.dp)
                        Spacer(Modifier.height(6.dp))

                        // 中段: 2x2 インタラクティブスロット
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CockpitWatchSlotCell(
                                slot = CockpitSlotType.fromId(slots[0]),
                                onSelect = { onSlotChange(0, it) },
                                modifier = Modifier.weight(1f)
                            )
                            CockpitWatchSlotCell(
                                slot = CockpitSlotType.fromId(slots[1]),
                                onSelect = { onSlotChange(1, it) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CockpitWatchSlotCell(
                                slot = CockpitSlotType.fromId(slots[2]),
                                onSelect = { onSlotChange(2, it) },
                                modifier = Modifier.weight(1f)
                            )
                            CockpitWatchSlotCell(
                                slot = CockpitSlotType.fromId(slots[3]),
                                onSelect = { onSlotChange(3, it) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.65f), thickness = 1.dp)
                        Spacer(Modifier.height(6.dp))

                        // 下段: ミニ折れ線グラフモック
                        Text(
                            text = "PAUSED / RESULT",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            val w = size.width
                            val h = size.height
                            val pts = listOf(
                                Offset(0f, h * 0.55f),
                                Offset(w * 0.25f, h * 0.55f),
                                Offset(w * 0.45f, h * 0.90f),
                                Offset(w * 0.72f, h * 0.45f),
                                Offset(w, h * 0.12f)
                            )
                            val path = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                pts.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            drawPath(
                                path = path,
                                color = Color.White,
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                            drawCircle(color = Color.White, radius = 2.5.dp.toPx(), center = pts.first())
                        }
                    }

                    // 右端の白いアクションバー（Pebble UI再現）
                    Column(
                        modifier = Modifier
                            .width(28.dp)
                            .height(226.dp)
                            .background(Color.White),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp)
                        )
                        Icon(
                            imageVector = Icons.Default.CheckBox,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp)
                        )
                        Icon(
                            imageVector = Icons.Default.ShowChart,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 右ボタン (UP / SELECT / DOWN)
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(5.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                            .background(bezelBorder)
                    )
                }
            }
        }

        // 下ストラップ
        Box(
            modifier = Modifier
                .width(116.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                .background(bandColor)
        )
    }
}

@Composable
private fun CockpitWatchSlotCell(
    slot: CockpitSlotType,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val isNone = slot == CockpitSlotType.NONE
    val borderColor = if (isNone) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
    val bgColor = if (isNone) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.10f)
    val contentColor = if (isNone) Color.White.copy(alpha = 0.45f) else Color.White

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(bgColor)
                .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                .clickable { expanded = true }
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = cockpitSlotIcon(slot),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = cockpitSlotSampleValue(slot),
                    color = contentColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = contentColor.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = cockpitSlotLabel(slot),
                color = contentColor.copy(alpha = 0.72f),
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            CockpitSlotType.entries.forEach { option ->
                val isSelected = option == slot
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = cockpitSlotIcon(option),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    },
                    text = {
                        Text(
                            text = cockpitSlotLabel(option),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Unspecified
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        onSelect(option.id)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun NotificationSettingsContent(
    notifDistanceStep: Float,
    time: Int,
    launchDist: Boolean,
    launchTime: Boolean,
    isMetric: Boolean,
    viewModel: SettingsViewModel
) {
    val isDistVibEnabled by viewModel.isDistNotificationVibrationEnabled.collectAsState()
    val distAutoShowMapSec by viewModel.autoShowMapAfterDistNotificationSeconds.collectAsState()

    val isTimeVibEnabled by viewModel.isTimeNotificationVibrationEnabled.collectAsState()
    val timeAutoShowMapSec by viewModel.autoShowMapAfterTimeNotificationSeconds.collectAsState()
    val isManualPauseMoveReminderEnabled by viewModel.isManualPauseMoveReminderEnabled.collectAsState()

    Column(modifier = Modifier.padding(12.dp)) {
        Text(text = stringResource(Res.string.settings_notif_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(12.dp))

        // --- 距離通知 (オートラップ) ---
        Text(
            text = stringResource(Res.string.settings_notif_distance_label),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.settings_notif_distance_label), style = MaterialTheme.typography.bodyMedium)
            var expanded by remember { mutableStateOf(false) }

            val unitLabel = if (isMetric) "km" else "mi"
            val displayValue = if (notifDistanceStep == 0.0f) {
                stringResource(Res.string.settings_notif_off)
            } else {
                "$notifDistanceStep $unitLabel"
            }

            Box {
                TextButton(onClick = { expanded = true }) { Text(displayValue) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    val steps = listOf(0.0, 0.5, 1.0, 2.0, 5.0, 10.0)
                    steps.forEach { step ->
                        val label = if (step == 0.0) {
                            stringResource(Res.string.settings_notif_off)
                        } else {
                            "$step $unitLabel"
                        }
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { viewModel.updateNotifDistanceStep(step); expanded = false }
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.settings_notif_distance_autolaunch), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Switch(checked = launchDist, onCheckedChange = { viewModel.updateAutoLaunchDistEnabled(it) }, modifier = Modifier.scale(0.7f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_notif_vibration_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_notif_vibration_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(checked = isDistVibEnabled, onCheckedChange = { viewModel.updateDistNotificationVibrationEnabled(it) }, modifier = Modifier.scale(0.7f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_notif_auto_show_map_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_notif_auto_show_map_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            var expanded by remember { mutableStateOf(false) }
            val displayValue = when (distAutoShowMapSec) {
                0 -> stringResource(Res.string.settings_notif_auto_show_map_off)
                3 -> stringResource(Res.string.settings_notif_auto_show_map_3s)
                5 -> stringResource(Res.string.settings_notif_auto_show_map_5s)
                10 -> stringResource(Res.string.settings_notif_auto_show_map_10s)
                else -> "${distAutoShowMapSec}s"
            }
            Box {
                TextButton(onClick = { expanded = true }) { Text(displayValue) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf(
                        0 to stringResource(Res.string.settings_notif_auto_show_map_off),
                        3 to stringResource(Res.string.settings_notif_auto_show_map_3s),
                        5 to stringResource(Res.string.settings_notif_auto_show_map_5s),
                        10 to stringResource(Res.string.settings_notif_auto_show_map_10s)
                    ).forEach { (sec, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                viewModel.updateAutoShowMapAfterDistNotificationSeconds(sec)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // --- 時間通知 (インターバル) ---
        Text(
            text = stringResource(Res.string.settings_notif_time_label),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(Res.string.settings_notif_time_label), style = MaterialTheme.typography.bodyMedium)
            var expanded by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { expanded = true }) { Text(if (time == 0) stringResource(Res.string.settings_notif_off) else "${time / 60} min") }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf(0, 60, 300, 600, 900, 1800, 3600).forEach { s ->
                        DropdownMenuItem(text = { Text(if (s == 0) stringResource(Res.string.settings_notif_off) else "${s / 60} min") }, onClick = { viewModel.updateNotifTime(s); expanded = false })
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.settings_notif_time_autolaunch), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Switch(checked = launchTime, onCheckedChange = { viewModel.updateAutoLaunchTimeEnabled(it) }, modifier = Modifier.scale(0.7f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_notif_vibration_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_notif_vibration_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(checked = isTimeVibEnabled, onCheckedChange = { viewModel.updateTimeNotificationVibrationEnabled(it) }, modifier = Modifier.scale(0.7f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_notif_auto_show_map_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_notif_auto_show_map_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            var expanded by remember { mutableStateOf(false) }
            val displayValue = when (timeAutoShowMapSec) {
                0 -> stringResource(Res.string.settings_notif_auto_show_map_off)
                3 -> stringResource(Res.string.settings_notif_auto_show_map_3s)
                5 -> stringResource(Res.string.settings_notif_auto_show_map_5s)
                10 -> stringResource(Res.string.settings_notif_auto_show_map_10s)
                else -> "${timeAutoShowMapSec}s"
            }
            Box {
                TextButton(onClick = { expanded = true }) { Text(displayValue) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf(
                        0 to stringResource(Res.string.settings_notif_auto_show_map_off),
                        3 to stringResource(Res.string.settings_notif_auto_show_map_3s),
                        5 to stringResource(Res.string.settings_notif_auto_show_map_5s),
                        10 to stringResource(Res.string.settings_notif_auto_show_map_10s)
                    ).forEach { (sec, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                viewModel.updateAutoShowMapAfterTimeNotificationSeconds(sec)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // --- 一時停止中の移動リマインド（再開忘れ通知） ---
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.settings_notif_pause_move_reminder_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(Res.string.settings_notif_pause_move_reminder_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Switch(
                checked = isManualPauseMoveReminderEnabled,
                onCheckedChange = { viewModel.updateManualPauseMoveReminderEnabled(it) },
                modifier = Modifier.scale(0.7f)
            )
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // --- 心拍ゾーン通知（共通設定） ---
        Text(
            text = stringResource(Res.string.settings_notif_hr_zone_common_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Text(
            text = stringResource(Res.string.settings_notif_hr_zone_common_desc),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        val hrZoneOutDuration by viewModel.hrZoneOutDurationSeconds.collectAsState()
        val hrZoneRepeatInterval by viewModel.hrZoneRepeatIntervalSeconds.collectAsState()

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_notif_hr_zone_out_duration), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_notif_hr_zone_out_duration_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            var durationExpanded by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { durationExpanded = true }) {
                    Text("${hrZoneOutDuration}s")
                }
                DropdownMenu(expanded = durationExpanded, onDismissRequest = { durationExpanded = false }) {
                    listOf(5, 10, 15, 20, 30, 45, 60).forEach { sec ->
                        DropdownMenuItem(
                            text = { Text("${sec}s") },
                            onClick = {
                                viewModel.updateHrZoneOutDurationSeconds(sec)
                                durationExpanded = false
                            }
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_notif_hr_zone_repeat_interval), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_notif_hr_zone_repeat_interval_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            var repeatExpanded by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { repeatExpanded = true }) {
                    Text(if (hrZoneRepeatInterval == 0) stringResource(Res.string.settings_notif_off) else "${hrZoneRepeatInterval}s")
                }
                DropdownMenu(expanded = repeatExpanded, onDismissRequest = { repeatExpanded = false }) {
                    listOf(0, 5, 10, 15, 20, 30, 45, 60).forEach { sec ->
                        DropdownMenuItem(
                            text = { Text(if (sec == 0) stringResource(Res.string.settings_notif_off) else "${sec}s") },
                            onClick = {
                                viewModel.updateHrZoneRepeatIntervalSeconds(sec)
                                repeatExpanded = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MapSettingsContent(viewModel: SettingsViewModel) {
    val isAutoShowMapOnReady by viewModel.isAutoShowMapOnReadyEnabled.collectAsState()
    val autoCloseTimeout by viewModel.mapAutoCloseTimeoutSeconds.collectAsState()
    val isMapSwipePan by viewModel.isMapSwipePanEnabled.collectAsState()
    val isMapHeadingUp by viewModel.isMapHeadingUp.collectAsState()

    val mapRouteColor by viewModel.mapRouteColor.collectAsState()
    val mapPlannedColor by viewModel.mapPlannedColor.collectAsState()
    val mapLocationColor by viewModel.mapLocationColor.collectAsState()

    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = stringResource(Res.string.settings_map_desc),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
        Spacer(modifier = Modifier.height(12.dp))

        // 1. マップ自動表示（準備完了時）
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_map_auto_show_ready_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_map_auto_show_ready_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(
                checked = isAutoShowMapOnReady,
                onCheckedChange = { viewModel.updateAutoShowMapOnReadyEnabled(it) },
                modifier = Modifier.scale(0.7f)
            )
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // 2. マップ自動終了タイマー
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_map_auto_close_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_map_auto_close_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            var expanded by remember { mutableStateOf(false) }
            val displayValue = "${autoCloseTimeout}s"
            Box {
                TextButton(onClick = { expanded = true }) { Text(displayValue) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    listOf(
                        5 to "5s",
                        10 to "10s",
                        15 to "15s",
                        30 to "30s"
                    ).forEach { (sec, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                viewModel.updateMapAutoCloseTimeoutSeconds(sec)
                                expanded = false
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // 3. マップ表示中のスワイプ操作
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_map_swipe_pan_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_map_swipe_pan_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(
                checked = isMapSwipePan,
                onCheckedChange = { viewModel.updateMapSwipePanEnabled(it) },
                modifier = Modifier.scale(0.7f)
            )
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // 3-B. マップの向き設定（デフォルト）
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_map_heading_up_title), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(Res.string.settings_map_heading_up_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(
                checked = isMapHeadingUp,
                onCheckedChange = { viewModel.updateMapHeadingUp(it) },
                modifier = Modifier.scale(0.7f)
            )
        }

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))

        // 4. マップ描画色設定ヘッダー
        Text(
            text = stringResource(Res.string.settings_map_colors_header),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        MapColorSettingRow(
            title = stringResource(Res.string.settings_map_route_color_title),
            description = stringResource(Res.string.settings_map_route_color_desc),
            currentColor = mapRouteColor,
            onColorSelected = { viewModel.updateMapRouteColor(it) }
        )

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 8.dp))

        MapColorSettingRow(
            title = stringResource(Res.string.settings_map_planned_color_title),
            description = stringResource(Res.string.settings_map_planned_color_desc),
            currentColor = mapPlannedColor,
            onColorSelected = { viewModel.updateMapPlannedColor(it) }
        )

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 8.dp))

        MapColorSettingRow(
            title = stringResource(Res.string.settings_map_location_color_title),
            description = stringResource(Res.string.settings_map_location_color_desc),
            currentColor = mapLocationColor,
            onColorSelected = { viewModel.updateMapLocationColor(it) }
        )

        HorizontalDivider(thickness = 0.5.dp, modifier = Modifier.padding(vertical = 12.dp))
        Text(
            text = "Map Data: \u00a9 CARTO, \u00a9 OpenStreetMap contributors",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun getMapColorName(color: MapColorPreset): String {
    return when (color) {
        MapColorPreset.RED -> stringResource(Res.string.map_color_red)
        MapColorPreset.MAGENTA -> stringResource(Res.string.map_color_magenta)
        MapColorPreset.ORANGE -> stringResource(Res.string.map_color_orange)
        MapColorPreset.YELLOW -> stringResource(Res.string.map_color_yellow)
        MapColorPreset.GREEN -> stringResource(Res.string.map_color_green)
        MapColorPreset.CYAN -> stringResource(Res.string.map_color_cyan)
        MapColorPreset.BLUE -> stringResource(Res.string.map_color_blue)
    }
}

@Composable
private fun MapColorSettingRow(
    title: String,
    description: String,
    currentColor: MapColorPreset,
    onColorSelected: (MapColorPreset) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
        Box {
            TextButton(
                onClick = { expanded = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .background(Color(currentColor.argbColor), CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(getMapColorName(currentColor), style = MaterialTheme.typography.bodySmall)
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                MapColorPreset.entries.forEach { preset ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .background(Color(preset.argbColor), CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(getMapColorName(preset), style = MaterialTheme.typography.bodyMedium)
                            }
                        },
                        onClick = {
                            onColorSelected(preset)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
