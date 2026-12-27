package hag1987haaa.pebble.iron.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import hag1987haaa.pebble.iron.AndroidDependencies
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.Res
import hag1987haaa.pebble.iron.fit_import_done
import hag1987haaa.pebble.iron.fit_import_done_hc
import hag1987haaa.pebble.iron.fit_import_duplicate
import hag1987haaa.pebble.iron.fit_import_failed
import hag1987haaa.pebble.iron.fit_import_no_data
import hag1987haaa.pebble.iron.fit_import_not_fit
import hag1987haaa.pebble.iron.presentation.FitImportUi
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.util.fit.FitActivityImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * Imports FIT workout files (picked in Iron or shared from another app such as Bryton
 * Active) as Iron workouts and writes them to Health Connect.
 */
object FitImportManager {
    private const val TAG = "FitImport"
    private const val MAX_FILE_BYTES = 64L * 1024 * 1024
    private val mutex = Mutex()

    suspend fun importUris(context: Context, uris: List<Uri>) = mutex.withLock {
        var lastImportedId: Long? = null
        for (uri in uris) {
            val id = try {
                importOne(context, uri)
            } catch (e: Exception) {
                Log.e(TAG, "Import failed for $uri", e)
                toast(context, getString(Res.string.fit_import_failed))
                null
            }
            if (id != null) lastImportedId = id
        }
        lastImportedId?.let { FitImportUi.open(it) }
    }

    /** Returns the id of the workout to show afterwards, or null if nothing was imported. */
    private suspend fun importOne(context: Context, uri: Uri): Long? {
        val bytes = withContext(Dispatchers.IO) { readBytes(context, uri) }
            ?: return failWith(context, Res.string.fit_import_failed)

        val parsed = withContext(Dispatchers.Default) { FitActivityImporter.parse(bytes) }
        val summary = when (parsed) {
            is FitActivityImporter.ParseResult.Success -> parsed.summary
            is FitActivityImporter.ParseResult.Failure -> return failWith(
                context,
                when (parsed.reason) {
                    FitActivityImporter.Reason.NOT_FIT -> Res.string.fit_import_not_fit
                    FitActivityImporter.Reason.NO_ACTIVITY_DATA -> Res.string.fit_import_no_data
                    FitActivityImporter.Reason.CORRUPT -> Res.string.fit_import_failed
                },
            )
        }

        val settings = KmpDependencies.appSettings
        val repo = KmpDependencies.runRepository
        var run = FitActivityImporter.toRunActivity(summary, settings.calorieProfile())

        val existing = repo.getAllRuns().first()
        val (hrOnly, workouts) = existing.partition { it.type == ActivityType.HR_ONLY }
        workouts.firstOrNull { FitActivityImporter.isSameRide(run, it) }?.let { same ->
            toast(context, getString(Res.string.fit_import_duplicate))
            return same.id
        }

        // Heart Rate Only recordings (the Pebble worn alongside the bike computer) merge in
        // automatically; only real workouts that overlap need the user's decision.
        val hrRecordings = hrOnly
            .filter { FitActivityImporter.overlapFraction(run, it) > 0.0 }
            .mapNotNull { repo.getRunDetails(it.id) }
        val merge = FitActivityImporter.mergeHeartRateOnly(run, hrRecordings)
        run = merge.run

        val overlapping = FitActivityImporter.findOverlapping(run, workouts)
        val decision = if (overlapping.isEmpty()) {
            FitImportUi.Decision.KEEP_BOTH
        } else {
            FitImportUi.ask(run, overlapping)
        }
        if (decision == FitImportUi.Decision.CANCEL) return null

        val toDelete = merge.consumed.toMutableList()
        if (decision == FitImportUi.Decision.REPLACE) {
            val details = overlapping.mapNotNull { repo.getRunDetails(it.id) }
            // Use the Iron recording with the most heart rate samples (usually the Pebble) to fill gaps.
            details.maxByOrNull { d -> d.route.count { it.heartRate != null } }?.let { source ->
                run = FitActivityImporter.withHeartRateFrom(run, source)
            }
            toDelete += details
        }
        for (old in toDelete) {
            try {
                AndroidDependencies.healthConnectManager.deleteRunActivity(old)
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete Health Connect copy of run ${old.id}", e)
            }
            repo.deleteRun(old.id)
        }
        if (merge.consumed.isNotEmpty()) Log.i(TAG, "Merged ${merge.consumed.size} Heart Rate Only recording(s) into the import")

        val savedId = repo.saveRun(run)
        val saved = repo.getRunDetails(savedId) ?: run.copy(id = savedId)
        Log.i(TAG, "Imported FIT as run $savedId type=${saved.type} points=${saved.route.size} manufacturer=${summary.manufacturer}")

        var hcSynced = false
        try {
            AndroidDependencies.healthConnectManager.writeRunActivity(saved)?.let { hcId ->
                repo.updateHealthConnectId(savedId, hcId)
                hcSynced = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Health Connect write failed for imported run $savedId", e)
        }

        val km = saved.distanceMeters / 1000.0
        val label = WorkoutTypeRegistry.getDefinition(saved.type).displayName +
            if (km > 0) " · " + ((km * 10).toLong() / 10.0) + " km" else ""
        toast(context, getString(if (hcSynced) Res.string.fit_import_done_hc else Res.string.fit_import_done, label))
        return savedId
    }

    private suspend fun failWith(context: Context, message: StringResource): Long? {
        toast(context, getString(message))
        return null
    }

    private fun readBytes(context: Context, uri: Uri): ByteArray? {
        val resolver = context.contentResolver
        val size = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull()
        if (size != null && size > MAX_FILE_BYTES) return null
        return resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_FILE_BYTES) return null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    private suspend fun toast(context: Context, text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
    }
}
