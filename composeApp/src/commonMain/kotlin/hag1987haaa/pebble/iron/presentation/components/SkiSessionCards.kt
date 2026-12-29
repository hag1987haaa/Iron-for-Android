package hag1987haaa.pebble.iron.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.DownhillSkiing
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.domain.ski.PisteDifficulty
import hag1987haaa.pebble.iron.domain.ski.SkiOsmEnrichment
import hag1987haaa.pebble.iron.util.SkiAscent
import hag1987haaa.pebble.iron.util.SkiRun
import hag1987haaa.pebble.iron.util.SkiSessionSummary
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

private const val FEET_PER_METER = 3.28084

internal fun formatVertical(meters: Double, isMetric: Boolean): String {
    val v = (if (isMetric) meters else meters * FEET_PER_METER).roundToInt().coerceAtLeast(0)
    // Thousands separator without locale APIs (commonMain).
    val digits = v.toString()
    return digits.reversed().chunked(3).joinToString(",").reversed()
}

internal fun formatSkiDistance(meters: Double, isMetric: Boolean): String {
    val v = if (isMetric) meters / 1000.0 else meters / 1609.344
    val hundredths = (v * 100).roundToInt()
    return "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
}

internal fun formatSkiSpeed(mps: Double, isMetric: Boolean): String {
    val v = if (isMetric) mps * 3.6 else mps * 2.23694
    val tenths = (v * 10).roundToInt()
    return "${tenths / 10}.${tenths % 10}"
}

internal fun formatSkiClock(seconds: Long): String = formatClock(seconds)

private fun formatClock(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "$m:${s.toString().padStart(2, '0')}"
}

private fun formatDegrees(deg: Double): String = "${deg.roundToInt()}°"

/** Colour swatch for a piste difficulty, as shown on most resort maps. */
internal fun difficultyColorFor(d: PisteDifficulty): Color = difficultyColor(d)

@Composable
internal fun difficultyLabelFor(d: PisteDifficulty): String = difficultyLabel(d)

private fun difficultyColor(d: PisteDifficulty): Color = when (d) {
    PisteDifficulty.NOVICE, PisteDifficulty.EASY -> Color(0xFF2E9E44)
    PisteDifficulty.INTERMEDIATE -> Color(0xFF1E6FD9)
    PisteDifficulty.ADVANCED, PisteDifficulty.EXPERT -> Color(0xFF111111)
    PisteDifficulty.FREERIDE, PisteDifficulty.EXTREME -> Color(0xFFE8590C)
}

@Composable
private fun difficultyLabel(d: PisteDifficulty): String = stringResource(
    when (d) {
        PisteDifficulty.NOVICE -> Res.string.ski_difficulty_novice
        PisteDifficulty.EASY -> Res.string.ski_difficulty_easy
        PisteDifficulty.INTERMEDIATE -> Res.string.ski_difficulty_intermediate
        PisteDifficulty.ADVANCED -> Res.string.ski_difficulty_advanced
        PisteDifficulty.EXPERT -> Res.string.ski_difficulty_expert
        PisteDifficulty.FREERIDE -> Res.string.ski_difficulty_freeride
        PisteDifficulty.EXTREME -> Res.string.ski_difficulty_extreme
    }
)

@Composable
private fun SmallStat(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, maxLines = 1)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

/** Day totals for a downhill session. Lift rides are excluded from every figure except "Lifts". */
@Composable
fun SkiSummaryCard(summary: SkiSessionSummary, isMetric: Boolean, calories: Double?, modifier: Modifier = Modifier) {
    val vUnit = stringResource(if (isMetric) Res.string.unit_m else Res.string.unit_ft)
    val dUnit = stringResource(if (isMetric) Res.string.unit_km else Res.string.unit_mi)
    val sUnit = stringResource(if (isMetric) Res.string.unit_kmh else Res.string.unit_mph)
    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth()) {
                SmallStat(stringResource(Res.string.ski_stat_ski_distance), formatSkiDistance(summary.totalRunDistanceMeters, isMetric), dUnit, Modifier.weight(1f))
                SmallStat(stringResource(Res.string.ski_stat_max_speed), formatSkiSpeed(summary.maxSpeedMps, isMetric), sUnit, Modifier.weight(1f))
                SmallStat(stringResource(Res.string.ski_stat_avg_speed), formatSkiSpeed(summary.avgRunSpeedMps, isMetric), sUnit, Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                SmallStat(stringResource(Res.string.ski_stat_avg_slope), formatDegrees(summary.avgSlopeDegrees), "", Modifier.weight(1f))
                SmallStat(stringResource(Res.string.ski_stat_max_slope), formatDegrees(summary.maxSlopeDegrees), "", Modifier.weight(1f))
                SmallStat(stringResource(Res.string.detail_stat_calories), "${calories?.toInt() ?: 0}", stringResource(Res.string.unit_kcal), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))
            Text(
                "${stringResource(Res.string.ski_stat_ski_time)}: ${formatClock(summary.totalRunSeconds)}",
                style = MaterialTheme.typography.bodySmall,
            )
            summary.longestRun?.let { longest ->
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(
                        Res.string.ski_longest_run_line,
                        longest.number,
                        "${formatSkiDistance(longest.distanceMeters, isMetric)} $dUnit",
                        "${formatVertical(longest.verticalDropMeters, isMetric)} $vUnit",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (summary.lifts.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(
                        Res.string.ski_lifts_line,
                        summary.lifts.size,
                        formatClock(summary.totalLiftSeconds),
                        "${formatVertical(summary.totalLiftVerticalMeters, isMetric)} $vUnit",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The session split by runs (in place of km / mile splits), with the lift rides between them.
 * Piste names and difficulty come from OpenStreetMap when that lookup is enabled.
 */
@Composable
fun SkiRunsTable(
    summary: SkiSessionSummary,
    enrichment: SkiOsmEnrichment?,
    isMetric: Boolean,
    modifier: Modifier = Modifier,
    isEdited: Boolean = false,
    onRunClick: ((runIndex: Int) -> Unit)? = null,
    onAddRun: (() -> Unit)? = null,
    onResetEdits: (() -> Unit)? = null,
) {
    // An edited session may have no runs left; still show the table so runs can be added back.
    if (summary.runs.isEmpty() && !isEdited) return
    var menuOpen by remember { mutableStateOf(false) }
    val vUnit = stringResource(if (isMetric) Res.string.unit_m else Res.string.unit_ft)
    val dUnit = stringResource(if (isMetric) Res.string.unit_km else Res.string.unit_mi)
    val sUnit = stringResource(if (isMetric) Res.string.unit_kmh else Res.string.unit_mph)
    val longestNumber = summary.longestRun?.number

    // Interleave runs and ascents in the order they happened.
    val timeline: List<Any> = (summary.runs + summary.ascents).sortedBy {
        when (it) { is SkiRun -> it.startIndex; is SkiAscent -> it.startIndex; else -> 0 }
    }

    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.ski_runs_title, summary.runCount),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (isEdited) {
                    Spacer(Modifier.width(8.dp))
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            stringResource(Res.string.ski_runs_edited),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (onAddRun != null || (isEdited && onResetEdits != null)) {
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(Res.string.ski_edit_menu))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (onAddRun != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.ski_edit_add_run)) },
                                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                                    onClick = { menuOpen = false; onAddRun() },
                                )
                            }
                            if (isEdited && onResetEdits != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(Res.string.ski_edit_reset)) },
                                    leadingIcon = { Icon(Icons.Default.Restore, contentDescription = null) },
                                    onClick = { menuOpen = false; onResetEdits() },
                                )
                            }
                        }
                    }
                }
            }
            if (onRunClick != null && summary.runs.isNotEmpty()) {
                Text(
                    stringResource(if (onAddRun != null) Res.string.ski_runs_tap_hint_edit else Res.string.ski_runs_tap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            timeline.forEach { item ->
                when (item) {
                    is SkiRun -> SkiRunRow(
                        run = item,
                        onClick = onRunClick?.let { cb -> { cb(item.number - 1) } },
                        pisteName = enrichment?.runPistes?.get(item.startIndex)?.name,
                        difficulty = enrichment?.runPistes?.get(item.startIndex)?.difficulty,
                        isLongest = item.number == longestNumber && summary.runCount > 1,
                        isMetric = isMetric, vUnit = vUnit, dUnit = dUnit, sUnit = sUnit,
                    )
                    is SkiAscent -> LiftRow(
                        ascent = item,
                        liftName = enrichment?.ascentLifts?.get(item.startIndex)?.name,
                        isMetric = isMetric, vUnit = vUnit,
                    )
                }
            }
            if (enrichment != null && !enrichment.isEmpty) {
                Spacer(Modifier.height(8.dp))
                // OpenStreetMap data is ODbL-licensed and must be attributed where it is shown.
                Text(
                    stringResource(Res.string.ski_osm_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

@Composable
private fun SkiRunRow(
    run: SkiRun,
    onClick: (() -> Unit)?,
    pisteName: String?,
    difficulty: PisteDifficulty?,
    isLongest: Boolean,
    isMetric: Boolean,
    vUnit: String,
    dUnit: String,
    sUnit: String,
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Column(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${run.number}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (difficulty != null) {
                        Box(
                            Modifier.size(10.dp).clip(CircleShape)
                                .background(difficultyColor(difficulty))
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), CircleShape)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        pisteName ?: stringResource(Res.string.ski_run_label, run.number),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isLongest) {
                        Spacer(Modifier.width(6.dp))
                        Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(4.dp)) {
                            Text(
                                stringResource(Res.string.ski_longest_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                if (difficulty != null) {
                    Text(difficultyLabel(difficulty), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
            Text(
                "-${formatVertical(run.verticalDropMeters, isMetric)} $vUnit",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth().padding(start = 36.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            val style = MaterialTheme.typography.labelMedium
            Text("${formatSkiDistance(run.distanceMeters, isMetric)} $dUnit", style = style, color = muted)
            Text(formatClock(run.durationSeconds), style = style, color = muted)
            Text("${stringResource(Res.string.ski_max_short)} ${formatSkiSpeed(run.maxSpeedMps, isMetric)} $sUnit", style = style, color = muted)
            Text("${formatDegrees(run.avgSlopeDegrees)} / ${formatDegrees(run.maxSlopeDegrees)}", style = style, color = muted)
        }
    }
}

@Composable
private fun LiftRow(ascent: SkiAscent, liftName: String?, isMetric: Boolean, vUnit: String) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth().padding(start = 36.dp, top = 2.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (ascent.verticalGainMeters >= 0) Icons.Default.ArrowUpward else Icons.Default.DownhillSkiing,
            contentDescription = null,
            tint = muted,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        val label = when {
            ascent.verticalGainMeters < 0 -> stringResource(Res.string.ski_ride_down)
            !ascent.isLift -> stringResource(Res.string.ski_hike_up)
            liftName != null -> liftName
            else -> stringResource(Res.string.ski_lift)
        }
        val sign = if (ascent.verticalGainMeters >= 0) "+" else "-"
        Text(
            "$label · ${formatClock(ascent.durationSeconds)} · $sign${formatVertical(kotlin.math.abs(ascent.verticalGainMeters), isMetric)} $vUnit",
            style = MaterialTheme.typography.labelMedium,
            color = muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
