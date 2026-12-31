package hag1987haaa.pebble.iron.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import hag1987haaa.pebble.iron.*
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.Res
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.util.FormatUtils
import hag1987haaa.pebble.iron.util.getDisplayName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource

/**
 * Hand-off between the platform FIT importer and the UI: asks the user what to do when an
 * imported ride overlaps a workout already in Iron, and opens the imported ride afterwards.
 */
object FitImportUi {

    enum class Decision { REPLACE, KEEP_BOTH, CANCEL }

    class Question(
        val imported: RunActivity,
        val overlapping: List<RunActivity>,
        internal val answer: CompletableDeferred<Decision>,
    )

    private val _question = MutableStateFlow<Question?>(null)
    val question: StateFlow<Question?> = _question.asStateFlow()

    private val _openRun = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    /** Run ids the UI should open (the ride just imported). */
    val openRun: SharedFlow<Long> = _openRun.asSharedFlow()

    /** Suspends until the user answers; cancelled imports answer [Decision.CANCEL]. */
    suspend fun ask(imported: RunActivity, overlapping: List<RunActivity>): Decision {
        val q = Question(imported, overlapping, CompletableDeferred())
        _question.value = q
        return try {
            q.answer.await()
        } finally {
            if (_question.value === q) _question.value = null
        }
    }

    fun answer(question: Question, decision: Decision) {
        question.answer.complete(decision)
        if (_question.value === question) _question.value = null
    }

    fun open(runId: Long) {
        _openRun.tryEmit(runId)
    }
}

private fun RunActivity.timeRangeLabel(): String {
    val tz = TimeZone.currentSystemDefault()
    val s = startTime.toLocalDateTime(tz)
    val e = endTime?.toLocalDateTime(tz)
    fun two(v: Int) = v.toString().padStart(2, '0')
    val date = "${s.year}-${two(s.monthNumber)}-${two(s.dayOfMonth)}"
    val range = "${two(s.hour)}:${two(s.minute)}" + (e?.let { "–${two(it.hour)}:${two(it.minute)}" } ?: "")
    return "$date $range"
}

@Composable
private fun RunActivity.summaryLine(): String {
    val isMetric = KmpDependencies.appSettings.isMetric
    val parts = mutableListOf(type.getDisplayName(), timeRangeLabel())
    if (distanceMeters > 0) {
        val dist = if (isMetric) distanceMeters / 1000.0 else distanceMeters / 1609.344
        parts += ((dist * 10).toLong() / 10.0).toString() + " " +
            stringResource(if (isMetric) Res.string.unit_km else Res.string.unit_mi)
    }
    parts += FormatUtils.formatDuration(durationSeconds)
    return parts.joinToString(" · ")
}

/** Shown while an imported ride waits for the user to decide about an overlapping workout. */
@Composable
fun FitImportDialog() {
    val question by FitImportUi.question.collectAsState()
    val q = question ?: return
    AlertDialog(
        onDismissRequest = { FitImportUi.answer(q, FitImportUi.Decision.CANCEL) },
        title = { Text(stringResource(Res.string.fit_import_overlap_title)) },
        text = {
            Column {
                Text(stringResource(Res.string.fit_import_overlap_imported), style = MaterialTheme.typography.labelMedium)
                Text(q.imported.summaryLine(), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(Res.string.fit_import_overlap_existing), style = MaterialTheme.typography.labelMedium)
                q.overlapping.forEach { Text(it.summaryLine(), style = MaterialTheme.typography.bodyMedium) }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(Res.string.fit_import_overlap_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { FitImportUi.answer(q, FitImportUi.Decision.REPLACE) }) {
                Text(stringResource(Res.string.fit_import_replace))
            }
        },
        dismissButton = {
            Column {
                TextButton(onClick = { FitImportUi.answer(q, FitImportUi.Decision.KEEP_BOTH) }) {
                    Text(stringResource(Res.string.fit_import_keep_both))
                }
                TextButton(onClick = { FitImportUi.answer(q, FitImportUi.Decision.CANCEL) }) {
                    Text(stringResource(Res.string.fit_import_cancel))
                }
            }
        },
    )
}
