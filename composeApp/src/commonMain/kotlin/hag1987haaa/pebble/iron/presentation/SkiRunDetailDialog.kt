package hag1987haaa.pebble.iron.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.ski.SkiOsmEnrichment
import hag1987haaa.pebble.iron.presentation.components.difficultyColorFor
import hag1987haaa.pebble.iron.presentation.components.difficultyLabelFor
import hag1987haaa.pebble.iron.presentation.components.formatSkiClock
import hag1987haaa.pebble.iron.presentation.components.formatSkiDistance
import hag1987haaa.pebble.iron.presentation.components.formatSkiSpeed
import hag1987haaa.pebble.iron.presentation.components.formatVertical
import hag1987haaa.pebble.iron.util.SkiEditError
import hag1987haaa.pebble.iron.util.SkiEditResult
import hag1987haaa.pebble.iron.util.SkiRun
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer
import hag1987haaa.pebble.iron.util.SkiRunEditor
import hag1987haaa.pebble.iron.util.SkiRunEdits
import hag1987haaa.pebble.iron.util.SkiSessionSummary
import kotlinx.coroutines.delay
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the run screen is showing: one run (to view or fix), or a new run being added. */
sealed class SkiRunTarget {
    data class Existing(val runIndex: Int) : SkiRunTarget()
    data object Add : SkiRunTarget()
}

private enum class EditMode { NONE, ADJUST, SPLIT }

/** Route points a nudge button moves a handle by (about five seconds at 1 Hz). */
private const val NUDGE_POINTS = 5

/**
 * Full-screen view of a single ski / snowboard run: that run alone on the map (the rest of the
 * day faint for context), its stats, and, when [canEdit], ways to fix a wrong detection.
 */
@Composable
fun SkiRunDetailDialog(
    target: SkiRunTarget,
    route: List<LocationPoint>,
    track: SkiRunAnalyzer.SkiTrack,
    summary: SkiSessionSummary,
    edits: SkiRunEdits,
    enrichment: SkiOsmEnrichment?,
    isMetric: Boolean,
    isPrivacyMode: Boolean,
    canEdit: Boolean,
    onTargetChange: (SkiRunTarget?) -> Unit,
    onEditsChange: (SkiRunEdits) -> Unit,
) {
    val runs = summary.runs
    val existing = target as? SkiRunTarget.Existing
    val run: SkiRun? = existing?.let { runs.getOrNull(it.runIndex) }
    // The run went away (deleted, or the route changed under us): close.
    if (existing != null && run == null) {
        LaunchedEffect(Unit) { onTargetChange(null) }
        return
    }
    val isAdding = target is SkiRunTarget.Add

    var mode by remember(target) { mutableStateOf(if (isAdding) EditMode.ADJUST else EditMode.NONE) }
    var confirmDelete by remember(target) { mutableStateOf(false) }

    // Handles for adjust / add, and the split point, in route indices.
    val initialRange = remember(target, run) {
        run?.let { it.startIndex to it.endIndex } ?: defaultNewRunRange(edits, route.size)
    }
    var rangeStart by remember(target, run) { mutableIntStateOf(initialRange.first) }
    var rangeEnd by remember(target, run) { mutableIntStateOf(initialRange.second) }
    var splitAt by remember(target, run) {
        mutableIntStateOf(run?.let { (it.startIndex + it.endIndex) / 2 } ?: 0)
    }

    // Where the handles may go: between the neighbouring runs, and not hours away.
    val runIndexForBounds = existing?.runIndex ?: -1
    val sliderBounds = remember(target, edits, route.size, initialRange) {
        handleBounds(edits, runIndexForBounds, initialRange, route.size)
    }

    val editing = mode == EditMode.ADJUST
    val previewRun: SkiRun? = remember(editing, rangeStart, rangeEnd, run, track) {
        if (editing) SkiRunAnalyzer.measureRange(track, rangeStart, rangeEnd, run?.number ?: 0) else run
    }
    val rangeError: SkiEditError? = remember(editing, rangeStart, rangeEnd, edits) {
        if (!editing) null else SkiRunEditor.validate(edits, rangeStart, rangeEnd, runIndexForBounds)
    }
    val splitParts = remember(mode, splitAt, run, track) {
        if (mode != EditMode.SPLIT || run == null) null
        else SkiRunAnalyzer.measureRange(track, run.startIndex, splitAt) to
            SkiRunAnalyzer.measureRange(track, splitAt + 1, run.endIndex)
    }

    // The map re-fits to its points, so wait for the handles to settle before moving it.
    val shownRange = (if (editing) rangeStart to rangeEnd else run?.let { it.startIndex to it.endIndex })
        ?: (0 to 0)
    var mapRange by remember(target) { mutableStateOf(shownRange) }
    LaunchedEffect(shownRange) {
        if (shownRange != mapRange) { delay(300); mapRange = shownRange }
    }
    val mapPoints = remember(route, mapRange) {
        val (s, e) = mapRange
        if (e > s && e < route.size) route.subList(s, e + 1) else emptyList()
    }

    val vUnit = stringResource(if (isMetric) Res.string.unit_m else Res.string.unit_ft)
    val dUnit = stringResource(if (isMetric) Res.string.unit_km else Res.string.unit_mi)
    val sUnit = stringResource(if (isMetric) Res.string.unit_kmh else Res.string.unit_mph)
    val piste = run?.let { enrichment?.runPistes?.get(it.startIndex) }

    fun apply(result: SkiEditResult, next: SkiRunTarget?) {
        if (result is SkiEditResult.Ok) {
            onEditsChange(result.edits)
            mode = EditMode.NONE
            onTargetChange(next)
        }
    }

    Dialog(
        onDismissRequest = { onTargetChange(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                // Title bar: close, run name, previous / next run.
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onTargetChange(null) }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.ski_run_detail_close))
                    }
                    Column(Modifier.weight(1f)) {
                        val pisteName = piste?.name
                        val title = when {
                            isAdding -> stringResource(Res.string.ski_edit_add_title)
                            pisteName != null -> pisteName
                            else -> stringResource(Res.string.ski_run_label, run!!.number)
                        }
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (run != null) {
                            val sub = buildString {
                                if (piste?.name != null) append(stringResource(Res.string.ski_run_label, run.number)).append(" · ")
                                append(formatTimeOfDay(run.startTime)).append(" – ").append(formatTimeOfDay(run.endTime))
                            }
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (existing != null && mode == EditMode.NONE) {
                        IconButton(enabled = existing.runIndex > 0, onClick = { onTargetChange(SkiRunTarget.Existing(existing.runIndex - 1)) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(Res.string.ski_run_prev))
                        }
                        IconButton(enabled = existing.runIndex < runs.lastIndex, onClick = { onTargetChange(SkiRunTarget.Existing(existing.runIndex + 1)) }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(Res.string.ski_run_next))
                        }
                    }
                }

                // Just this run on the map; the rest of the day in gray for context.
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    if (mapPoints.size >= 2) {
                        RouteMapView(
                            points = mapPoints,
                            modifier = Modifier.fillMaxSize(),
                            plannedCourses = listOf(route),
                            plannedCourseColor = Color(0x667F7F7F),
                            isPrivacyMode = isPrivacyMode,
                            isAutoCenter = false,
                            selectedIndex = if (mode == EditMode.SPLIT && run != null) (splitAt - run.startIndex).coerceIn(0, mapPoints.lastIndex) else null,
                            mapRotation = 0f,
                            numberMarkers = emptyList(),
                        )
                    }
                }

                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    val difficulty = piste?.difficulty
                    if (difficulty != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = difficultyColorFor(difficulty), shape = RoundedCornerShape(5.dp), modifier = Modifier.size(10.dp)) {}
                            Spacer(Modifier.width(6.dp))
                            Text(difficultyLabelFor(difficulty), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    if (previewRun != null) {
                        RunStatsGrid(previewRun, isMetric, vUnit, dUnit, sUnit)
                    }

                    if (canEdit) {
                        Spacer(Modifier.height(20.dp))
                        when (mode) {
                            EditMode.NONE -> if (run != null) {
                                Text(stringResource(Res.string.ski_edit_section), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                EditAction(Icons.Default.Tune, stringResource(Res.string.ski_edit_adjust)) { mode = EditMode.ADJUST }
                                EditAction(
                                    Icons.AutoMirrored.Filled.CallSplit, stringResource(Res.string.ski_edit_split),
                                    enabled = run.endIndex - run.startIndex + 1 >= 2 * SkiRunEditor.MIN_RUN_POINTS,
                                ) { mode = EditMode.SPLIT }
                                EditAction(Icons.AutoMirrored.Filled.CallMerge, stringResource(Res.string.ski_edit_merge_next), enabled = existing.runIndex < runs.lastIndex) {
                                    apply(SkiRunEditor.mergeWithNext(edits, existing.runIndex), SkiRunTarget.Existing(existing.runIndex))
                                }
                                EditAction(Icons.Default.DeleteOutline, stringResource(Res.string.ski_edit_delete), destructive = true) { confirmDelete = true }
                            }

                            EditMode.ADJUST -> {
                                Text(
                                    stringResource(if (isAdding) Res.string.ski_edit_add_hint else Res.string.ski_edit_adjust_hint),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                RangeSlider(
                                    value = rangeStart.toFloat()..rangeEnd.toFloat(),
                                    onValueChange = { r ->
                                        rangeStart = r.start.roundToInt()
                                        rangeEnd = max(r.endInclusive.roundToInt(), rangeStart + 1)
                                    },
                                    valueRange = sliderBounds.first.toFloat()..sliderBounds.second.toFloat(),
                                )
                                NudgeRow(stringResource(Res.string.ski_edit_start), formatTimeOfDay(route[rangeStart].timestamp),
                                    onEarlier = { rangeStart = max(sliderBounds.first, rangeStart - NUDGE_POINTS) },
                                    onLater = { rangeStart = min(rangeEnd - 1, rangeStart + NUDGE_POINTS) })
                                NudgeRow(stringResource(Res.string.ski_edit_end), formatTimeOfDay(route[rangeEnd].timestamp),
                                    onEarlier = { rangeEnd = max(rangeStart + 1, rangeEnd - NUDGE_POINTS) },
                                    onLater = { rangeEnd = min(sliderBounds.second, rangeEnd + NUDGE_POINTS) })
                                rangeError?.let { ErrorText(it) }
                                SaveCancelRow(
                                    canSave = rangeError == null,
                                    onCancel = { if (isAdding) onTargetChange(null) else mode = EditMode.NONE },
                                    onSave = {
                                        if (existing != null) {
                                            apply(SkiRunEditor.setBounds(edits, existing.runIndex, rangeStart, rangeEnd), null)
                                        } else {
                                            apply(SkiRunEditor.add(edits, rangeStart, rangeEnd), null)
                                        }
                                    },
                                )
                            }

                            EditMode.SPLIT -> if (run != null) {
                                Text(stringResource(Res.string.ski_edit_split_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(8.dp))
                                val lo = run.startIndex + SkiRunEditor.MIN_RUN_POINTS - 1
                                val hi = run.endIndex - SkiRunEditor.MIN_RUN_POINTS
                                Slider(
                                    value = splitAt.coerceIn(lo, hi).toFloat(),
                                    onValueChange = { splitAt = it.roundToInt() },
                                    valueRange = lo.toFloat()..hi.toFloat(),
                                )
                                NudgeRow(stringResource(Res.string.ski_edit_split_at), formatTimeOfDay(route[splitAt.coerceIn(lo, hi)].timestamp),
                                    onEarlier = { splitAt = max(lo, splitAt - NUDGE_POINTS) },
                                    onLater = { splitAt = min(hi, splitAt + NUDGE_POINTS) })
                                splitParts?.let { (a, b) ->
                                    Text(
                                        stringResource(
                                            Res.string.ski_edit_split_preview,
                                            formatVertical(a?.verticalDropMeters ?: 0.0, isMetric),
                                            formatVertical(b?.verticalDropMeters ?: 0.0, isMetric),
                                            vUnit,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                SaveCancelRow(
                                    canSave = true,
                                    onCancel = { mode = EditMode.NONE },
                                    onSave = { apply(SkiRunEditor.split(edits, existing.runIndex, splitAt.coerceIn(lo, hi)), SkiRunTarget.Existing(existing.runIndex)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(Res.string.ski_edit_delete_confirm_title)) },
            text = { Text(stringResource(Res.string.ski_edit_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    apply(SkiRunEditor.delete(edits, existing.runIndex), null)
                }) { Text(stringResource(Res.string.ski_edit_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.ski_edit_cancel)) } },
        )
    }
}

@Composable
private fun RunStatsGrid(run: SkiRun, isMetric: Boolean, vUnit: String, dUnit: String, sUnit: String) {
    val cells = listOf(
        Triple(stringResource(Res.string.ski_stat_vertical_drop), formatVertical(run.verticalDropMeters, isMetric), vUnit),
        Triple(stringResource(Res.string.ski_stat_distance), formatSkiDistance(run.distanceMeters, isMetric), dUnit),
        Triple(stringResource(Res.string.ski_stat_time), formatSkiClock(run.durationSeconds), ""),
        Triple(stringResource(Res.string.ski_stat_max_speed), formatSkiSpeed(run.maxSpeedMps, isMetric), sUnit),
        Triple(stringResource(Res.string.ski_stat_avg_speed), formatSkiSpeed(run.avgSpeedMps, isMetric), sUnit),
        Triple(stringResource(Res.string.ski_stat_avg_slope), "${run.avgSlopeDegrees.roundToInt()}°", ""),
        Triple(stringResource(Res.string.ski_stat_max_slope), "${run.maxSlopeDegrees.roundToInt()}°", ""),
        Triple(stringResource(Res.string.ski_stat_top), formatVertical(run.topAltitudeMeters, isMetric), vUnit),
        Triple(stringResource(Res.string.ski_stat_bottom), formatVertical(run.bottomAltitudeMeters, isMetric), vUnit),
    )
    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 8.dp)) {
            cells.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    row.forEach { (label, value, unit) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (unit.isNotEmpty()) {
                                    Spacer(Modifier.width(2.dp))
                                    Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, contentDescription = null, tint = if (enabled) color else MaterialTheme.colorScheme.outline, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = if (enabled) color else MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun NudgeRow(label: String, value: String, onEarlier: () -> Unit, onLater: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(96.dp))
        IconButton(onClick = onEarlier) { Icon(Icons.Default.Remove, contentDescription = stringResource(Res.string.ski_edit_nudge_earlier)) }
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = onLater) { Icon(Icons.Default.Add, contentDescription = stringResource(Res.string.ski_edit_nudge_later)) }
    }
}

@Composable
private fun ErrorText(error: SkiEditError) {
    val res = when (error) {
        SkiEditError.OVERLAPS -> Res.string.ski_edit_error_overlaps
        else -> Res.string.ski_edit_error_too_short
    }
    Text(stringResource(res), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SaveCancelRow(canSave: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onCancel) { Text(stringResource(Res.string.ski_edit_cancel)) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onSave, enabled = canSave) { Text(stringResource(Res.string.ski_edit_save)) }
    }
}

/** Slider limits for a run's handles: inside the gap between its neighbours, within reach of where it is now. */
private fun handleBounds(edits: SkiRunEdits, runIndex: Int, current: Pair<Int, Int>, routeSize: Int): Pair<Int, Int> {
    val ranges = edits.ranges()
    if (runIndex < 0) return 0 to (routeSize - 1).coerceAtLeast(1)
    val prevEnd = ranges.getOrNull(runIndex - 1)?.second ?: -1
    val nextStart = ranges.getOrNull(runIndex + 1)?.first ?: routeSize
    val reach = max(current.second - current.first, 600)
    val lo = max(prevEnd + 1, current.first - reach).coerceAtLeast(0)
    val hi = min(nextStart - 1, current.second + reach).coerceAtMost(routeSize - 1)
    return lo to max(hi, lo + 1)
}

/** Where a new run's handles start: in the longest stretch not covered by a run. */
private fun defaultNewRunRange(edits: SkiRunEdits, routeSize: Int): Pair<Int, Int> {
    if (routeSize < 2) return 0 to 1
    var bestStart = 0
    var bestEnd = routeSize - 1
    var bestLen = -1
    var cursor = 0
    (edits.ranges() + (routeSize to routeSize)).forEach { (s, e) ->
        val gapEnd = s - 1
        if (gapEnd - cursor > bestLen) { bestLen = gapEnd - cursor; bestStart = cursor; bestEnd = gapEnd }
        cursor = e + 1
    }
    if (bestLen < 1) return 0 to min(routeSize - 1, SkiRunEditor.MIN_RUN_POINTS * 4)
    val third = (bestEnd - bestStart) / 3
    return (bestStart + third) to max(bestEnd - third, bestStart + third + 1)
}

private fun formatTimeOfDay(instant: Instant): String {
    val t = instant.toLocalDateTime(TimeZone.currentSystemDefault())
    fun two(v: Int) = v.toString().padStart(2, '0')
    return "${two(t.hour)}:${two(t.minute)}:${two(t.second)}"
}
