package hag1987haaa.pebble.iron.presentation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.Res
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.settings.BodyUnit
import hag1987haaa.pebble.iron.domain.settings.LongPressMode
import hag1987haaa.pebble.iron.domain.settings.TemperatureUnit
import hag1987haaa.pebble.iron.domain.settings.ThemeMode
import hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit
import hag1987haaa.pebble.iron.domain.model.BiologicalSex
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import kotlin.math.roundToInt
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PhoneSettingsTab(viewModel: SettingsViewModel, actions: AppActions, onShowLicenses: () -> Unit, onShowSimulation: () -> Unit) {
    val userWeight by viewModel.userWeight.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val isMetric by viewModel.isMetric.collectAsState()
    val bodyUnit by viewModel.bodyUnit.collectAsState()
    val temperatureUnit by viewModel.temperatureUnit.collectAsState()
    val windSpeedUnit by viewModel.windSpeedUnit.collectAsState()
    val isBodyMetric = bodyUnit == BodyUnit.METRIC
    val isPrivacyMapEnabled by viewModel.isPrivacyMapModeEnabled.collectAsState()
    val isOsmPisteLookupEnabled by viewModel.isOsmPisteLookupEnabled.collectAsState()
    val isSkiRunNotificationEnabled by viewModel.isSkiRunNotificationEnabled.collectAsState()
    val isAutoTcx by viewModel.isAutoExportTcxEnabled.collectAsState()
    val isAutoGpx by viewModel.isAutoExportGpxEnabled.collectAsState()
    val isAutoFit by viewModel.isAutoExportFitEnabled.collectAsState()
    val tcxUri by viewModel.autoExportTcxUri.collectAsState()
    val gpxUri by viewModel.autoExportGpxUri.collectAsState()
    val fitUri by viewModel.autoExportFitUri.collectAsState()
    var showCourseSheet by remember { mutableStateOf(false) }
    val userHeightCm by viewModel.userHeightCm.collectAsState()
    val userBodyFatPct by viewModel.userBodyFatPct.collectAsState()
    val userRestingHr by viewModel.userRestingHr.collectAsState()
    val userBmr by viewModel.userBmr.collectAsState()
    val userSex by viewModel.userSex.collectAsState()
    val userBirthDate by viewModel.userBirthDate.collectAsState()
    var showBirthDatePicker by remember { mutableStateOf(false) }

    if (showBirthDatePicker) {
        BirthDatePickerDialog(
            initial = userBirthDate,
            onDismiss = { showBirthDatePicker = false },
            onConfirm = { date ->
                viewModel.updateUserBirthDate(date)
                showBirthDatePicker = false
            }
        )
    }

    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState).padding(16.dp)) {
        // 0. 外観（テーマ）
        SettingsSectionHeader(stringResource(Res.string.settings_section_appearance))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(Res.string.settings_theme_title))
                Text(stringResource(Res.string.settings_theme_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(8.dp))
                val themeOptions = listOf(
                    ThemeMode.SYSTEM to Res.string.settings_theme_system,
                    ThemeMode.LIGHT to Res.string.settings_theme_light,
                    ThemeMode.DARK to Res.string.settings_theme_dark,
                    ThemeMode.AMOLED to Res.string.settings_theme_amoled,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeOptions.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { viewModel.updateThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = themeOptions.size),
                            icon = {},
                        ) {
                            Text(
                                text = stringResource(label),
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        // 1. プロファイル
        SettingsSectionHeader(stringResource(Res.string.settings_section_profile))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                val displayWeight = if (isBodyMetric) userWeight else (userWeight * 2.20462f)
                OutlinedTextField(
                    value = ( (displayWeight * 10).toInt() / 10.0 ).toString(),
                    onValueChange = { it.toFloatOrNull()?.let { input -> viewModel.updateUserWeight(if (isBodyMetric) input else (input / 2.20462f)) } },
                    label = { Text(stringResource(Res.string.settings_label_weight)) },
                    modifier = Modifier.fillMaxWidth(),
                    suffix = { Text(if (isBodyMetric) "kg" else "lb") }
                )
                Spacer(Modifier.height(16.dp))

                // 性別 (心拍ベースのカロリー計算に使用)
                Text(stringResource(Res.string.settings_label_sex))
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = userSex == BiologicalSex.MALE,
                        onClick = { viewModel.updateUserSex(BiologicalSex.MALE) },
                        label = { Text(stringResource(Res.string.settings_sex_male)) }
                    )
                    FilterChip(
                        selected = userSex == BiologicalSex.FEMALE,
                        onClick = { viewModel.updateUserSex(BiologicalSex.FEMALE) },
                        label = { Text(stringResource(Res.string.settings_sex_female)) }
                    )
                }
                Spacer(Modifier.height(16.dp))

                // 生年月日 (年齢をカロリー計算に使用)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showBirthDatePicker = true },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.settings_label_birth_date))
                        Text(
                            stringResource(Res.string.settings_birth_date_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    val birth = userBirthDate
                    Text(
                        if (birth == null) stringResource(Res.string.settings_birth_date_not_set)
                        else "$birth (${viewModel.userAgeYears() ?: "-"})",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(16.dp))

                // 任意の身体データ (カロリー推定の精度向上)。空欄 = 未設定（折りたたみ）
                var isOptionalBodyExpanded by remember { mutableStateOf(false) }
                val filledOptionalCount = listOf(userHeightCm, userBodyFatPct, userRestingHr, userBmr).count { it != null }
                Surface(
                    onClick = { isOptionalBodyExpanded = !isOptionalBodyExpanded },
                    tonalElevation = 1.dp,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${stringResource(Res.string.settings_optional_title)} ($filledOptionalCount/4)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(Res.string.settings_optional_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Icon(
                            imageVector = if (isOptionalBodyExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (isOptionalBodyExpanded) {
                    Spacer(Modifier.height(8.dp))
                    OptionalNumberField(
                        value = userHeightCm,
                        label = stringResource(Res.string.settings_label_height),
                        description = stringResource(Res.string.settings_height_desc),
                        suffix = if (isBodyMetric) "cm" else "in",
                        validRange = 100f..250f,
                        resetKey = isBodyMetric,
                        toDisplay = { cm -> if (isBodyMetric) cm else cm / 2.54f },
                        fromDisplay = { v -> if (isBodyMetric) v else v * 2.54f },
                        onValueChange = viewModel::updateUserHeight,
                    )
                    OptionalNumberField(
                        value = userBodyFatPct,
                        label = stringResource(Res.string.settings_label_body_fat),
                        description = stringResource(Res.string.settings_body_fat_desc),
                        suffix = "%",
                        validRange = 3f..60f,
                        decimals = true,
                        onValueChange = viewModel::updateUserBodyFat,
                    )
                    OptionalNumberField(
                        value = userRestingHr?.toFloat(),
                        label = stringResource(Res.string.settings_label_resting_hr),
                        description = stringResource(Res.string.settings_resting_hr_desc),
                        suffix = "bpm",
                        validRange = 30f..110f,
                        onValueChange = { viewModel.updateUserRestingHr(it?.roundToInt()) },
                    )
                    OptionalNumberField(
                        value = userBmr,
                        label = stringResource(Res.string.settings_label_bmr),
                        description = stringResource(Res.string.settings_bmr_desc),
                        suffix = "kcal",
                        validRange = 800f..4500f,
                        onValueChange = viewModel::updateUserBmr,
                    )
                }
                Spacer(Modifier.height(16.dp))
                // 週の始まり（履歴カレンダー・週表示）
                val weekStartsOnSunday by viewModel.weekStartsOnSunday.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.settings_week_start_title), modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = !weekStartsOnSunday,
                        onClick = { viewModel.updateWeekStartsOnSunday(false) },
                        label = { Text(stringResource(Res.string.settings_week_start_monday)) }
                    )
                    Spacer(Modifier.width(8.dp))
                    FilterChip(
                        selected = weekStartsOnSunday,
                        onClick = { viewModel.updateWeekStartsOnSunday(true) },
                        label = { Text(stringResource(Res.string.settings_week_start_sunday)) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                val distSummary = if (isMetric) "km" else "mi"
                val bodySummary = if (isBodyMetric) "kg" else "lb"
                val tempSummary = if (temperatureUnit == TemperatureUnit.CELSIUS) "°C" else "°F"
                val windSummary = when (windSpeedUnit) {
                    WindSpeedUnit.MS -> "m/s"
                    WindSpeedUnit.KMH -> "km/h"
                    WindSpeedUnit.MPH -> "mph"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.settings_unit_title))
                        Text(
                            text = "$distSummary · $bodySummary · $tempSummary · $windSummary",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    Switch(checked = isMetric, onCheckedChange = { viewModel.updateMetric(it) })
                }

                Spacer(Modifier.height(8.dp))
                var isUnitCustomExpanded by remember { mutableStateOf(false) }
                Surface(
                    onClick = { isUnitCustomExpanded = !isUnitCustomExpanded },
                    tonalElevation = 1.dp,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(Res.string.settings_unit_custom_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = stringResource(Res.string.settings_unit_custom_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Icon(
                            imageVector = if (isUnitCustomExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (isUnitCustomExpanded) {
                    Spacer(Modifier.height(10.dp))
                    // 1. Distance / Speed / Altitude
                    Text(
                        text = stringResource(Res.string.settings_unit_distance_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = isMetric,
                            onClick = { viewModel.updateDistanceMetric(true) },
                            label = { Text("km / km/h / m") }
                        )
                        FilterChip(
                            selected = !isMetric,
                            onClick = { viewModel.updateDistanceMetric(false) },
                            label = { Text("mi / mph / ft") }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    // 2. Weight / Height
                    Text(
                        text = stringResource(Res.string.settings_unit_body_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = bodyUnit == BodyUnit.METRIC,
                            onClick = { viewModel.updateBodyUnit(BodyUnit.METRIC) },
                            label = { Text("kg / cm") }
                        )
                        FilterChip(
                            selected = bodyUnit == BodyUnit.IMPERIAL,
                            onClick = { viewModel.updateBodyUnit(BodyUnit.IMPERIAL) },
                            label = { Text("lb / in") }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    // 3. Temperature
                    Text(
                        text = stringResource(Res.string.settings_unit_temp_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = temperatureUnit == TemperatureUnit.CELSIUS,
                            onClick = { viewModel.updateTemperatureUnit(TemperatureUnit.CELSIUS) },
                            label = { Text("°C") }
                        )
                        FilterChip(
                            selected = temperatureUnit == TemperatureUnit.FAHRENHEIT,
                            onClick = { viewModel.updateTemperatureUnit(TemperatureUnit.FAHRENHEIT) },
                            label = { Text("°F") }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    // 4. Wind Speed
                    Text(
                        text = stringResource(Res.string.settings_unit_wind_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = windSpeedUnit == WindSpeedUnit.MS,
                            onClick = { viewModel.updateWindSpeedUnit(WindSpeedUnit.MS) },
                            label = { Text("m/s") }
                        )
                        FilterChip(
                            selected = windSpeedUnit == WindSpeedUnit.KMH,
                            onClick = { viewModel.updateWindSpeedUnit(WindSpeedUnit.KMH) },
                            label = { Text("km/h") }
                        )
                        FilterChip(
                            selected = windSpeedUnit == WindSpeedUnit.MPH,
                            onClick = { viewModel.updateWindSpeedUnit(WindSpeedUnit.MPH) },
                            label = { Text("mph") }
                        )
                    }
                }
            }
        }

        // 2. プライバシー
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_privacy))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.settings_privacy_map_title))
                    Text(stringResource(Res.string.settings_privacy_map_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
                Switch(checked = isPrivacyMapEnabled, onCheckedChange = { viewModel.updatePrivacyMapModeEnabled(it) })
            }
        }

        // 2b. スキー・スノーボード
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_ski))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.settings_ski_run_notif_title))
                        Text(stringResource(Res.string.settings_ski_run_notif_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                    Switch(checked = isSkiRunNotificationEnabled, onCheckedChange = { viewModel.updateSkiRunNotificationEnabled(it) })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(Res.string.settings_ski_osm_title))
                        Text(stringResource(Res.string.settings_ski_osm_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                    }
                    Switch(checked = isOsmPisteLookupEnabled, onCheckedChange = { viewModel.updateOsmPisteLookupEnabled(it) })
                }
            }
        }

        // 3. 外部連携・自動化
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_automation))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                AutomationSettingsContent(viewModel, actions)
            }
        }

        // 4. マップ管理
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_map_management))
        val messenger = KmpDependencies.trackerEngine.pebbleMessenger
        var cacheSizeBytes by remember { mutableStateOf(messenger?.getMapTileCacheSizeBytes() ?: 0L) }
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                // GPX計画コース管理の起動ボタン
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(Res.string.settings_gpx_course_title),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(Res.string.settings_gpx_course_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { showCourseSheet = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Route, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.settings_gpx_course_btn))
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), thickness = 0.5.dp)

                // オフライン地図キャッシュ
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val sizeMb = cacheSizeBytes.toDouble() / (1024.0 * 1024.0)
                        val sizeStr = if (sizeMb < 0.1) "${cacheSizeBytes / 1024} KB" else "${(sizeMb * 10).toInt() / 10.0} MB"
                        Text(
                            stringResource(Res.string.settings_offline_map_cache_title, sizeStr),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(Res.string.settings_offline_map_cache_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(
                        onClick = {
                            messenger?.clearDiskTileCache()
                            cacheSizeBytes = messenger?.getMapTileCacheSizeBytes() ?: 0L
                        }
                    ) {
                        Text(stringResource(Res.string.settings_offline_map_cache_clear))
                    }
                }
            }
        }

        // 5. Data (データ連携・エクスポート・バックアップ)
        Spacer(Modifier.height(24.dp))
        SettingsSectionHeader(stringResource(Res.string.settings_section_data))

        // 5-1. Health Connect
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(Res.string.settings_hc_title), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(Res.string.settings_hc_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { actions.requestHealthPermissions() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Favorite, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.settings_hc_button_manage))
                }
                Spacer(Modifier.height(16.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp).padding(top = 2.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                stringResource(Res.string.settings_hc_duplicate_warning_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(Res.string.settings_hc_duplicate_warning_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // 5-2. Intervals.icu 連携（BYOK・初期値オフ）
        Spacer(Modifier.height(12.dp))
        IntervalsIcuSettingsCard(actions = actions)

        // 5-3. 自動エクスポート（FIT / TCX / GPX）
        Spacer(Modifier.height(12.dp))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(Res.string.settings_section_auto_export),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(12.dp))
                ExportToggleRow(stringResource(Res.string.settings_auto_export_fit), isAutoFit, fitUri, { viewModel.updateAutoExportFitEnabled(it) }, { actions.selectAutoExportFolder("fit") }, { actions.openAutoExportFolder("fit") })
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), thickness = 0.5.dp)
                ExportToggleRow(stringResource(Res.string.settings_auto_export_tcx), isAutoTcx, tcxUri, { viewModel.updateAutoExportTcxEnabled(it) }, { actions.selectAutoExportFolder("tcx") }, { actions.openAutoExportFolder("tcx") })
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), thickness = 0.5.dp)
                ExportToggleRow(stringResource(Res.string.settings_auto_export_gpx), isAutoGpx, gpxUri, { viewModel.updateAutoExportGpxEnabled(it) }, { actions.selectAutoExportFolder("gpx") }, { actions.openAutoExportFolder("gpx") })
                Spacer(modifier = Modifier.height(12.dp))
                Text(text = stringResource(Res.string.settings_auto_export_strava_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(6.dp))
                Text(text = stringResource(Res.string.settings_auto_export_indoor_gpx_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
        }

        // 5-4. バックアップと復元
        var pendingDataAction by remember { mutableStateOf<String?>(null) }
        pendingDataAction?.let { actionKey ->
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
                onDismissRequest = { pendingDataAction = null },
                title = { Text(dialogTitle) },
                text = { Text(dialogBody) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingDataAction = null
                            onConfirmAction()
                        }
                    ) {
                        Text("OK")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDataAction = null }) {
                        Text(stringResource(Res.string.run_btn_cancel))
                    }
                }
            )
        }
        Spacer(Modifier.height(12.dp))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(Res.string.settings_backup_title), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(Res.string.settings_backup_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { pendingDataAction = "backup" },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(Res.string.settings_backup_export_btn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { pendingDataAction = "restore" },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(Res.string.settings_backup_import_btn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 5-5. ワークアウトファイル (FIT) の読み込み（Bryton などのサイクルコンピューター）
        Spacer(Modifier.height(12.dp))
        Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(stringResource(Res.string.fit_import_title), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(Res.string.fit_import_desc),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { pendingDataAction = "fit_import" },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(Res.string.fit_import_btn), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Release Notes & Feedback (external browser)
        val uriHandler = LocalUriHandler.current
        Spacer(Modifier.height(24.dp))
        Surface(
            tonalElevation = 1.dp,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                runCatching { uriHandler.openUri(ExternalLinks.RELEASE_NOTES_AND_FEEDBACK_URL) }
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.NewReleases, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.settings_label_release_notes_feedback),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        stringResource(Res.string.settings_desc_release_notes_feedback),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.outline
                )
            }
        }

        // Open Source Licenses & Map Attribution Navigation
        Spacer(Modifier.height(12.dp))
        Surface(
            tonalElevation = 1.dp,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
            onClick = onShowLicenses
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.settings_label_license),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "CARTO, OpenStreetMap, OSS Libraries",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForwardIos,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.outline
                )
            }
        }
        Spacer(Modifier.height(32.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { /* Nothing */ },
                    onLongClick = onShowSimulation
                ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "Iron for Pebble", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.outline)
            Text(text = "Version ${KmpDependencies.appSettings.appVersion}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.height(32.dp))
    }

    if (showCourseSheet) {
        GpxCoursesSheet(
            actions = actions,
            onDismissRequest = { showCourseSheet = false }
        )
    }
}

@Composable
fun AutomationSettingsContent(viewModel: SettingsViewModel, actions: AppActions) {
    val isMusicEnabled by viewModel.isMusicControlEnabled.collectAsState()
    val isMusicSwipeInverted by viewModel.isMusicSwipeInverted.collectAsState()
    val isLongPressEnabled by viewModel.isLongPressEnabled.collectAsState()
    val upLongPressMode by viewModel.upLongPressMode.collectAsState()
    val selectLongPressMode by viewModel.selectLongPressMode.collectAsState()
    val downLongPressMode by viewModel.downLongPressMode.collectAsState()
    val isMetric by viewModel.isMetric.collectAsState()
    val voiceMemoClock by viewModel.voiceMemoIncludeClockTime.collectAsState()
    val voiceMemoElapsed by viewModel.voiceMemoIncludeElapsedTime.collectAsState()
    val voiceMemoDistance by viewModel.voiceMemoIncludeDistance.collectAsState()
    val isVoiceMemoNotifyEnabled by viewModel.isVoiceMemoNotificationEnabled.collectAsState()
    val isAutoEnabled by viewModel.isAutomationEnabled.collectAsState()
    val isCmd50Enabled by viewModel.isCommand50Enabled.collectAsState()
    val isCmd51Enabled by viewModel.isCommand51Enabled.collectAsState()
    val isCmd52Enabled by viewModel.isCommand52Enabled.collectAsState()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.TouchApp, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_touch_title), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(Res.string.settings_touch_desc), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
            }
            Switch(checked = isMusicEnabled, onCheckedChange = { viewModel.updateMusicControlEnabled(it) })
        }
        Text(stringResource(Res.string.settings_touch_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        if (isMusicEnabled) {
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 32.dp)
            ) {
                Icon(Icons.Default.SwapHoriz, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.settings_music_swipe_swap_title), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = stringResource(
                            if (isMusicSwipeInverted) Res.string.settings_music_swipe_swap_desc_inverted
                            else Res.string.settings_music_swipe_swap_desc_normal
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Switch(
                    checked = isMusicSwipeInverted,
                    onCheckedChange = { viewModel.updateMusicSwipeInverted(it) }
                )
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 0.5.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AdsClick, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_longpress_enable), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(Res.string.settings_longpress_desc), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Switch(checked = isLongPressEnabled, onCheckedChange = { viewModel.updateLongPressEnabled(it) })
        }
        if (isLongPressEnabled) {
            Spacer(Modifier.height(12.dp))
            val isOverlayGranted by actions.isOverlayPermissionGranted.collectAsState()
            val firstAssistantSlot = when {
                upLongPressMode == LongPressMode.ASSISTANT -> 0
                selectLongPressMode == LongPressMode.ASSISTANT -> 1
                downLongPressMode == LongPressMode.ASSISTANT -> 2
                else -> -1
            }
            val firstVoiceMemoSlot = when {
                upLongPressMode == LongPressMode.VOICE_MEMO -> 0
                selectLongPressMode == LongPressMode.VOICE_MEMO -> 1
                downLongPressMode == LongPressMode.VOICE_MEMO -> 2
                else -> -1
            }

            @Composable
            fun LongPressSlotExtra(slotIndex: Int) {
                if (firstAssistantSlot == slotIndex) {
                    val cardBg = if (isOverlayGranted) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    }
                    val cardFg = if (isOverlayGranted) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                    Surface(
                        color = cardBg,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (isOverlayGranted) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = cardFg,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        if (isOverlayGranted) Res.string.settings_assistant_overlay_granted_title
                                        else Res.string.settings_assistant_overlay_title
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = cardFg
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(Res.string.settings_assistant_overlay_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = cardFg
                            )
                            Spacer(Modifier.height(8.dp))
                            if (isOverlayGranted) {
                                OutlinedButton(
                                    onClick = { actions.requestOverlayPermission() },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = stringResource(Res.string.settings_assistant_overlay_btn),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            } else {
                                Button(
                                    onClick = { actions.requestOverlayPermission() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = stringResource(Res.string.settings_assistant_overlay_btn),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
                if (firstVoiceMemoSlot == slotIndex) {
                    val sampleText = stringResource(Res.string.settings_voice_memo_stamp_preview_sample)
                    val previewParts = buildList {
                        if (voiceMemoClock) add("03:02 PM")
                        if (voiceMemoElapsed) add("25m10s")
                        if (voiceMemoDistance) add(if (isMetric) "4.2km" else "2.6mi")
                    }
                    val previewText = if (previewParts.isNotEmpty()) {
                        "[${previewParts.joinToString(" / ")}] $sampleText"
                    } else {
                        sampleText
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.EditNote, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(Res.string.settings_voice_memo_stamp_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilterChip(
                                    selected = voiceMemoClock,
                                    onClick = { viewModel.updateVoiceMemoIncludeClockTime(!voiceMemoClock) },
                                    label = { Text(stringResource(Res.string.settings_voice_memo_stamp_clock), style = MaterialTheme.typography.labelSmall) }
                                )
                                FilterChip(
                                    selected = voiceMemoElapsed,
                                    onClick = { viewModel.updateVoiceMemoIncludeElapsedTime(!voiceMemoElapsed) },
                                    label = { Text(stringResource(Res.string.settings_voice_memo_stamp_elapsed), style = MaterialTheme.typography.labelSmall) }
                                )
                                FilterChip(
                                    selected = voiceMemoDistance,
                                    onClick = { viewModel.updateVoiceMemoIncludeDistance(!voiceMemoDistance) },
                                    label = { Text(stringResource(Res.string.settings_voice_memo_stamp_distance), style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (voiceMemoDistance) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = stringResource(Res.string.settings_voice_memo_stamp_gps_note),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Notifications, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(Res.string.settings_voice_memo_notify_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = stringResource(Res.string.settings_voice_memo_notify_desc),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                Switch(
                                    checked = isVoiceMemoNotifyEnabled,
                                    onCheckedChange = { viewModel.updateVoiceMemoNotificationEnabled(it) }
                                )
                            }
                        }
                    }
                }
            }

            LongPressButtonSettingDropdown(
                buttonLabel = stringResource(Res.string.settings_longpress_up),
                currentMode = upLongPressMode,
                onModeChanged = { viewModel.updateUpLongPressMode(it) },
                musicLabel = stringResource(Res.string.settings_longpress_mode_music_prev),
                intentAction = "ACTION_LONGPRESS_UP",
                isIntentEnabled = isCmd50Enabled,
                onIntentEnabledChanged = { viewModel.updateCommand50Enabled(it) },
                actions = actions
            )
            LongPressSlotExtra(0)
            LongPressButtonSettingDropdown(
                buttonLabel = stringResource(Res.string.settings_longpress_select),
                currentMode = selectLongPressMode,
                onModeChanged = { viewModel.updateSelectLongPressMode(it) },
                musicLabel = stringResource(Res.string.settings_longpress_mode_music_play),
                intentAction = "ACTION_LONGPRESS_SELECT",
                isIntentEnabled = isCmd51Enabled,
                onIntentEnabledChanged = { viewModel.updateCommand51Enabled(it) },
                actions = actions
            )
            LongPressSlotExtra(1)
            LongPressButtonSettingDropdown(
                buttonLabel = stringResource(Res.string.settings_longpress_down),
                currentMode = downLongPressMode,
                onModeChanged = { viewModel.updateDownLongPressMode(it) },
                musicLabel = stringResource(Res.string.settings_longpress_mode_music_next),
                intentAction = "ACTION_LONGPRESS_DOWN",
                isIntentEnabled = isCmd52Enabled,
                onIntentEnabledChanged = { viewModel.updateCommand52Enabled(it) },
                actions = actions
            )
            LongPressSlotExtra(2)
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 0.5.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Terminal, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.settings_auto_title), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(Res.string.settings_auto_desc), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
            }
            Switch(checked = isAutoEnabled, onCheckedChange = { viewModel.updateAutomationEnabled(it) })
        }
        if (isAutoEnabled) {
            val stateIntentName = "hag1987haaa.pebble.iron.ACTION_STATE_CHANGED"
            Spacer(Modifier.height(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.padding(start = 32.dp).fillMaxWidth().clickable { actions.copyToClipboard(stateIntentName) }
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(text = stateIntentName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Extras: state_name (IDLE, ACTIVE, PAUSED, etc.), state_code (0-6)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

@Composable
fun LongPressButtonSettingDropdown(
    buttonLabel: String,
    currentMode: LongPressMode,
    onModeChanged: (LongPressMode) -> Unit,
    musicLabel: String,
    intentAction: String,
    isIntentEnabled: Boolean,
    onIntentEnabledChanged: (Boolean) -> Unit,
    actions: AppActions
) {
    var expanded by remember { mutableStateOf(false) }

    val currentModeLabel = when (currentMode) {
        LongPressMode.MUSIC -> musicLabel
        LongPressMode.MAP -> stringResource(Res.string.settings_longpress_mode_map)
        LongPressMode.ASSISTANT -> stringResource(Res.string.settings_longpress_mode_assistant)
        LongPressMode.VOICE_MEMO -> stringResource(Res.string.settings_longpress_mode_voice_memo)
        LongPressMode.INTENT -> stringResource(Res.string.settings_longpress_mode_intent)
        LongPressMode.NONE -> stringResource(Res.string.settings_longpress_mode_none)
    }

    val currentModeIcon = when (currentMode) {
        LongPressMode.MUSIC -> Icons.Default.MusicNote
        LongPressMode.MAP -> Icons.Default.Map
        LongPressMode.ASSISTANT -> Icons.Default.Mic
        LongPressMode.VOICE_MEMO -> Icons.Default.EditNote
        LongPressMode.INTENT -> Icons.Default.Terminal
        LongPressMode.NONE -> Icons.Default.Block
    }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = buttonLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(90.dp)
            )

            Box(modifier = Modifier.weight(1f)) {
                OutlinedCard(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = currentModeIcon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (currentMode == LongPressMode.NONE) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = currentModeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.outline
                        )
                    }
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(musicLabel) },
                        leadingIcon = { Icon(Icons.Default.MusicNote, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            onModeChanged(LongPressMode.MUSIC)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.settings_longpress_mode_map)) },
                        leadingIcon = { Icon(Icons.Default.Map, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) },
                        onClick = {
                            onModeChanged(LongPressMode.MAP)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.settings_longpress_mode_assistant)) },
                        leadingIcon = { Icon(Icons.Default.Mic, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            onModeChanged(LongPressMode.ASSISTANT)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.settings_longpress_mode_voice_memo)) },
                        leadingIcon = { Icon(Icons.Default.EditNote, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            onModeChanged(LongPressMode.VOICE_MEMO)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.settings_longpress_mode_intent)) },
                        leadingIcon = { Icon(Icons.Default.Terminal, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            onModeChanged(LongPressMode.INTENT)
                            expanded = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.settings_longpress_mode_none)) },
                        leadingIcon = { Icon(Icons.Default.Block, null, modifier = Modifier.size(20.dp)) },
                        onClick = {
                            onModeChanged(LongPressMode.NONE)
                            expanded = false
                        }
                    )
                }
            }
        }

        if (currentMode == LongPressMode.MAP) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(Res.string.map_snapshot_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 94.dp)
            )
        }

        if (currentMode == LongPressMode.INTENT) {
            val fullIntentName = "hag1987haaa.pebble.iron.$intentAction"
            Spacer(Modifier.height(6.dp))
            Column(modifier = Modifier.padding(start = 94.dp).fillMaxWidth()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        Text(stringResource(Res.string.settings_auto_enable_label), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Switch(checked = isIntentEnabled, onCheckedChange = onIntentEnabledChanged, modifier = Modifier.scale(0.7f))
                    }
                }
                if (isIntentEnabled) {
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().clickable { actions.copyToClipboard(fullIntentName) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = fullIntentName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDatePickerDialog(
    initial: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate?) -> Unit,
) {
    // DatePicker は UTC 0時のミリ秒で日付を扱う
    val state = rememberDatePickerState(
        initialSelectedDateMillis = (initial ?: LocalDate(1990, 1, 1))
            .atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis
                onConfirm(millis?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date } ?: initial)
            }) { Text(stringResource(Res.string.settings_birth_date_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.settings_birth_date_cancel)) }
        }
    ) {
        DatePicker(state = state)
    }
}

/**
 * Optional numeric profile field: empty = not set (null). Keeps its own text so partial input
 * like "1" or "17." isn't reformatted while typing. [resetKey] re-reads [value] (e.g. unit change).
 * Values outside [validRange] (in stored units, same limits as the calorie model) show an error
 * and are saved as not set.
 */
@Composable
private fun OptionalNumberField(
    value: Float?,
    label: String,
    description: String,
    suffix: String,
    validRange: ClosedFloatingPointRange<Float>,
    decimals: Boolean = false,
    resetKey: Any? = null,
    toDisplay: (Float) -> Float = { it },
    fromDisplay: (Float) -> Float = { it },
    onValueChange: (Float?) -> Unit,
) {
    var text by remember(resetKey) {
        mutableStateOf(
            value?.let { v ->
                val d = toDisplay(v)
                if (decimals) ((d * 10).roundToInt() / 10.0).toString() else d.roundToInt().toString()
            } ?: ""
        )
    }
    val parsed = text.replace(',', '.').toFloatOrNull()?.let(fromDisplay)
    val invalid = text.isNotBlank() && (parsed == null || parsed !in validRange)
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            val v = t.replace(',', '.').toFloatOrNull()?.let(fromDisplay)
            onValueChange(v?.takeIf { it in validRange })
        },
        label = { Text(label) },
        supportingText = { Text(description) },
        isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimals) KeyboardType.Decimal else KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        suffix = { Text(suffix) }
    )
}

@Composable
private fun IntervalsIcuSettingsCard(actions: AppActions) {
    val uriHandler = LocalUriHandler.current
    val isIntervalsEnabled by KmpDependencies.appSettings.isIntervalsIcuEnabledFlow.collectAsState()
    val isIntervalsAutoSync by KmpDependencies.appSettings.isIntervalsIcuAutoSyncEnabledFlow.collectAsState()
    var hasIntervalsKey by remember { mutableStateOf(actions.hasIntervalsIcuApiKey()) }
    var isExpanded by remember { mutableStateOf(isIntervalsEnabled || hasIntervalsKey) }
    var intervalsApiKeyInput by remember { mutableStateOf("") }
    var showIntervalsKey by remember { mutableStateOf(false) }
    var isTestingIntervals by remember { mutableStateOf(false) }
    var intervalsTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var isFlushingIntervals by remember { mutableStateOf(false) }
    var intervalsFlushCounts by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val keySavedMsg = stringResource(Res.string.settings_intervals_key_saved_msg)
    val keyClearedMsg = stringResource(Res.string.settings_intervals_key_cleared_msg)

    Surface(
        tonalElevation = 2.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (isIntervalsEnabled && hasIntervalsKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.settings_intervals_title),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(Res.string.settings_intervals_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
                Switch(
                    checked = isIntervalsEnabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            isExpanded = true
                            if (!hasIntervalsKey && intervalsApiKeyInput.trim().isNotEmpty()) {
                                actions.saveIntervalsIcuApiKey(intervalsApiKeyInput.trim())
                                intervalsApiKeyInput = ""
                                hasIntervalsKey = actions.hasIntervalsIcuApiKey()
                            }
                            KmpDependencies.appSettings.isIntervalsIcuEnabled = hasIntervalsKey
                        } else {
                            KmpDependencies.appSettings.isIntervalsIcuEnabled = false
                        }
                    }
                )
            }

            if (isExpanded) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = when {
                        isIntervalsEnabled && hasIntervalsKey -> stringResource(Res.string.settings_intervals_status_enabled)
                        hasIntervalsKey -> stringResource(Res.string.settings_intervals_status_key_saved)
                        else -> stringResource(Res.string.settings_intervals_status_disabled)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isIntervalsEnabled && hasIntervalsKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .clickable {
                            runCatching { uriHandler.openUri("https://intervals.icu/settings") }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(Res.string.settings_intervals_open_settings),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = intervalsApiKeyInput,
                    onValueChange = { intervalsApiKeyInput = it },
                    label = {
                        Text(
                            stringResource(
                                if (hasIntervalsKey) Res.string.settings_intervals_api_key_replace_label
                                else Res.string.settings_intervals_api_key_label
                            )
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showIntervalsKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showIntervalsKey = !showIntervalsKey }) {
                            Icon(
                                imageVector = if (showIntervalsKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val trimmed = intervalsApiKeyInput.trim()
                            if (trimmed.isNotEmpty()) {
                                actions.saveIntervalsIcuApiKey(trimmed)
                                intervalsApiKeyInput = ""
                                hasIntervalsKey = actions.hasIntervalsIcuApiKey()
                                KmpDependencies.appSettings.isIntervalsIcuEnabled = true
                                intervalsTestResult = true to keySavedMsg
                            }
                        },
                        enabled = intervalsApiKeyInput.trim().isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(Res.string.settings_intervals_save_key))
                    }
                    OutlinedButton(
                        onClick = {
                            isTestingIntervals = true
                            intervalsTestResult = null
                            val keyArg = intervalsApiKeyInput.trim().takeIf { it.isNotEmpty() }
                            actions.testIntervalsIcuConnection(keyArg) { ok, msg ->
                                isTestingIntervals = false
                                intervalsTestResult = ok to msg
                            }
                        },
                        enabled = !isTestingIntervals && (hasIntervalsKey || intervalsApiKeyInput.trim().isNotEmpty()),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (isTestingIntervals) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(Res.string.settings_intervals_test))
                        }
                    }
                    if (hasIntervalsKey) {
                        OutlinedButton(
                            onClick = {
                                actions.clearIntervalsIcuApiKey()
                                hasIntervalsKey = false
                                intervalsApiKeyInput = ""
                                intervalsTestResult = true to keyClearedMsg
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(stringResource(Res.string.settings_intervals_clear))
                        }
                    }
                }
                intervalsTestResult?.let { (ok, msg) ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }

                if (hasIntervalsKey) {
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), thickness = 0.5.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(Res.string.settings_intervals_auto_upload_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(Res.string.settings_intervals_auto_upload_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Switch(
                            checked = isIntervalsAutoSync,
                            enabled = isIntervalsEnabled,
                            onCheckedChange = { KmpDependencies.appSettings.isIntervalsIcuAutoSyncEnabled = it }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            isFlushingIntervals = true
                            intervalsFlushCounts = null
                            actions.flushIntervalsIcuPending { synced, failed ->
                                isFlushingIntervals = false
                                intervalsFlushCounts = synced to failed
                            }
                        },
                        enabled = isIntervalsEnabled && !isFlushingIntervals,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(
                                if (isFlushingIntervals) Res.string.settings_intervals_flushing_btn
                                else Res.string.settings_intervals_flush_btn
                            )
                        )
                    }
                    intervalsFlushCounts?.let { (synced, failed) ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(Res.string.settings_intervals_flush_result, synced, failed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(Res.string.settings_intervals_privacy_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}
