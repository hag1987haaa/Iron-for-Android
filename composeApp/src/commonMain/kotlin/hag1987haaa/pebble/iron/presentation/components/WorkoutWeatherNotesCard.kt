package hag1987haaa.pebble.iron.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.rotate
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.model.WeatherCondition
import hag1987haaa.pebble.iron.domain.model.WindDirection
import hag1987haaa.pebble.iron.domain.settings.TemperatureUnit
import hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private const val MS_TO_KMH = 3.6
private const val MS_TO_MPH = 2.23694

fun formatTemperatureInput(tempC: Double?, unit: TemperatureUnit): String {
    if (tempC == null) return ""
    val value = when (unit) {
        TemperatureUnit.CELSIUS -> tempC
        TemperatureUnit.FAHRENHEIT -> tempC * 9.0 / 5.0 + 32.0
    }
    val roundedTenths = (value * 10.0).roundToInt()
    return if (roundedTenths % 10 == 0) {
        (roundedTenths / 10).toString()
    } else {
        (roundedTenths / 10.0).toString()
    }
}

fun parseTemperatureToCelsius(input: String, unit: TemperatureUnit): Double? {
    val trimmed = input.trim().replace(',', '.')
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.toDoubleOrNull() ?: return null
    val tempC = when (unit) {
        TemperatureUnit.CELSIUS -> parsed
        TemperatureUnit.FAHRENHEIT -> (parsed - 32.0) * 5.0 / 9.0
    }
    if (tempC !in -80.0..80.0) return null
    return (tempC * 10.0).roundToInt() / 10.0
}

fun formatWindSpeedInput(windSpeedMs: Double?, unit: WindSpeedUnit): String {
    if (windSpeedMs == null) return ""
    val value = when (unit) {
        WindSpeedUnit.MS -> windSpeedMs
        WindSpeedUnit.KMH -> windSpeedMs * MS_TO_KMH
        WindSpeedUnit.MPH -> windSpeedMs * MS_TO_MPH
    }
    val roundedTenths = (value * 10.0).roundToInt()
    return if (roundedTenths % 10 == 0) {
        (roundedTenths / 10).toString()
    } else {
        (roundedTenths / 10.0).toString()
    }
}

fun parseWindSpeedToMs(input: String, unit: WindSpeedUnit): Double? {
    val trimmed = input.trim().replace(',', '.')
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.toDoubleOrNull() ?: return null
    val speedMs = when (unit) {
        WindSpeedUnit.MS -> parsed
        WindSpeedUnit.KMH -> parsed / MS_TO_KMH
        WindSpeedUnit.MPH -> parsed / MS_TO_MPH
    }
    if (speedMs !in 0.0..150.0) return null
    return (speedMs * 10.0).roundToInt() / 10.0
}

@Composable
private fun WeatherCondition.displayLabel(): String = when (this) {
    WeatherCondition.SUNNY -> stringResource(Res.string.detail_weather_sunny)
    WeatherCondition.CLOUDY -> stringResource(Res.string.detail_weather_cloudy)
    WeatherCondition.RAINY -> stringResource(Res.string.detail_weather_rainy)
    WeatherCondition.SNOWY -> stringResource(Res.string.detail_weather_snowy)
}

private fun WeatherCondition.displayIcon(): ImageVector = when (this) {
    WeatherCondition.SUNNY -> Icons.Default.WbSunny
    WeatherCondition.CLOUDY -> Icons.Default.Cloud
    WeatherCondition.RAINY -> Icons.Default.WaterDrop
    WeatherCondition.SNOWY -> Icons.Default.AcUnit
}

@Composable
private fun WindDirection.displayLabel(): String = when (this) {
    WindDirection.N -> stringResource(Res.string.detail_wind_dir_n)
    WindDirection.NE -> stringResource(Res.string.detail_wind_dir_ne)
    WindDirection.E -> stringResource(Res.string.detail_wind_dir_e)
    WindDirection.SE -> stringResource(Res.string.detail_wind_dir_se)
    WindDirection.S -> stringResource(Res.string.detail_wind_dir_s)
    WindDirection.SW -> stringResource(Res.string.detail_wind_dir_sw)
    WindDirection.W -> stringResource(Res.string.detail_wind_dir_w)
    WindDirection.NW -> stringResource(Res.string.detail_wind_dir_nw)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkoutWeatherNotesCard(
    selectedWeather: WeatherCondition?,
    onWeatherChange: (WeatherCondition?) -> Unit,
    temperatureInput: String,
    onTemperatureInputChange: (String) -> Unit,
    windSpeedInput: String,
    onWindSpeedInputChange: (String) -> Unit,
    windDirectionDeg: Int?,
    onWindDirectionDegChange: (Int?) -> Unit,
    notesInput: String,
    onNotesInputChange: (String) -> Unit,
    temperatureUnit: TemperatureUnit,
    windSpeedUnit: WindSpeedUnit,
    isConfirmMode: Boolean,
    isEditing: Boolean,
    onStartEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onSaveEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tempUnitSuffix = when (temperatureUnit) {
        TemperatureUnit.CELSIUS -> "°C"
        TemperatureUnit.FAHRENHEIT -> "°F"
    }
    val windUnitSuffix = when (windSpeedUnit) {
        WindSpeedUnit.MS -> "m/s"
        WindSpeedUnit.KMH -> "km/h"
        WindSpeedUnit.MPH -> "mph"
    }
    val parsedTempC = remember(temperatureInput, temperatureUnit) {
        parseTemperatureToCelsius(temperatureInput, temperatureUnit)
    }
    val parsedWindMs = remember(windSpeedInput, windSpeedUnit) {
        parseWindSpeedToMs(windSpeedInput, windSpeedUnit)
    }
    val selectedWindDirection = remember(windDirectionDeg) {
        WindDirection.fromDegrees(windDirectionDeg)
    }
    val hasAnyValue = selectedWeather != null || parsedTempC != null || parsedWindMs != null || selectedWindDirection != null || notesInput.isNotBlank()

    Surface(
        tonalElevation = 2.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.WbSunny,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(Res.string.detail_weather_notes_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isConfirmMode && !isEditing) {
                    TextButton(
                        onClick = onStartEdit,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(Res.string.detail_edit))
                    }
                }
            }

            if (isEditing || isConfirmMode) {
                Spacer(modifier = Modifier.height(10.dp))

                // Weather condition chips
                Text(
                    text = stringResource(Res.string.detail_weather_condition_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WeatherCondition.entries.forEach { condition ->
                        val selected = selectedWeather == condition
                        FilterChip(
                            selected = selected,
                            onClick = { onWeatherChange(if (selected) null else condition) },
                            label = { Text(condition.displayLabel()) },
                            leadingIcon = {
                                Icon(
                                    imageVector = condition.displayIcon(),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Temperature & Wind Speed (with compact Wind Direction dropdown) side by side
                var windDirMenuExpanded by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = temperatureInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' || it == '-' || it == ',' }
                            if (filtered.length <= 6) {
                                onTemperatureInputChange(filtered)
                            }
                        },
                        label = { Text(stringResource(Res.string.detail_weather_temp_label)) },
                        suffix = { Text(tempUnitSuffix) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )

                    val windFieldLabel = selectedWindDirection?.let { dir ->
                        "${stringResource(Res.string.detail_weather_wind_label)} (${dir.displayLabel()})"
                    } ?: stringResource(Res.string.detail_weather_wind_label)

                    OutlinedTextField(
                        value = windSpeedInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                            if (filtered.length <= 6) {
                                onWindSpeedInputChange(filtered)
                            }
                        },
                        label = { Text(windFieldLabel, maxLines = 1) },
                        suffix = { Text(windUnitSuffix) },
                        trailingIcon = {
                            Box {
                                IconButton(onClick = { windDirMenuExpanded = true }) {
                                    if (windDirectionDeg != null) {
                                        Icon(
                                            imageVector = Icons.Default.Navigation,
                                            contentDescription = stringResource(Res.string.detail_weather_wind_direction_label),
                                            modifier = Modifier
                                                .size(18.dp)
                                                .rotate((windDirectionDeg + 180).toFloat())
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.ArrowDropDown,
                                            contentDescription = stringResource(Res.string.detail_weather_wind_direction_label),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                DropdownMenu(
                                    expanded = windDirMenuExpanded,
                                    onDismissRequest = { windDirMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("--") },
                                        onClick = {
                                            onWindDirectionDegChange(null)
                                            windDirMenuExpanded = false
                                        }
                                    )
                                    WindDirection.entries.forEach { dir ->
                                        DropdownMenuItem(
                                            text = { Text(dir.displayLabel()) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Default.Navigation,
                                                    contentDescription = null,
                                                    modifier = Modifier
                                                        .size(16.dp)
                                                        .rotate((dir.degrees + 180).toFloat())
                                                )
                                            },
                                            onClick = {
                                                onWindDirectionDegChange(dir.degrees)
                                                windDirMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1.2f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Notes text field
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = onNotesInputChange,
                    label = { Text(stringResource(Res.string.detail_notes_label)) },
                    placeholder = { Text(stringResource(Res.string.detail_notes_placeholder)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!isConfirmMode) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onCancelEdit) {
                            Text(stringResource(Res.string.detail_cancel))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = onSaveEdit) {
                            Text(stringResource(Res.string.detail_save))
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))
                if (!hasAnyValue) {
                    Text(
                        text = stringResource(Res.string.detail_weather_notes_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                } else {
                    if (selectedWeather != null || parsedTempC != null || parsedWindMs != null || selectedWindDirection != null) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            selectedWeather?.let { condition ->
                                AssistChip(
                                    onClick = onStartEdit,
                                    label = { Text(condition.displayLabel()) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = condition.displayIcon(),
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                            parsedTempC?.let { tempC ->
                                AssistChip(
                                    onClick = onStartEdit,
                                    label = { Text("${formatTemperatureInput(tempC, temperatureUnit)}$tempUnitSuffix") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Thermostat,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                            if (parsedWindMs != null || selectedWindDirection != null) {
                                val windLabel = buildString {
                                    if (parsedWindMs != null) {
                                        append("${formatWindSpeedInput(parsedWindMs, windSpeedUnit)} $windUnitSuffix")
                                    }
                                    if (selectedWindDirection != null) {
                                        if (isNotEmpty()) append(" ")
                                        append(selectedWindDirection.displayLabel())
                                        windDirectionDeg?.let { deg ->
                                            append(" (${WindDirection.normalizeDegrees(deg)}°)")
                                        }
                                    }
                                }
                                AssistChip(
                                    onClick = onStartEdit,
                                    label = { Text(windLabel) },
                                    leadingIcon = {
                                        if (windDirectionDeg != null) {
                                            // Meteorological wind direction is where wind blows FROM;
                                            // rotate arrow +180 deg to show direction wind blows TOWARD.
                                            Icon(
                                                imageVector = Icons.Default.Navigation,
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .rotate((windDirectionDeg + 180).toFloat())
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.Air,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                    if (notesInput.isNotBlank()) {
                        if (selectedWeather != null || parsedTempC != null || parsedWindMs != null || selectedWindDirection != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Text(
                            text = notesInput.trim(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
