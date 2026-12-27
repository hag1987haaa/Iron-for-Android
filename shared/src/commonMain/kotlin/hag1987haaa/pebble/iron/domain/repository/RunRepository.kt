package hag1987haaa.pebble.iron.domain.repository

import kotlinx.coroutines.flow.Flow
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity

data class ImportRunsResult(
    val importedCount: Int,
    val skippedCount: Int,
)

interface RunRepository {
    suspend fun saveRun(run: RunActivity): Long
    fun getAllRuns(): Flow<List<RunActivity>>
    suspend fun getAllRunsWithDetails(): List<RunActivity>
    suspend fun forEachRunWithDetails(
        onProgress: (suspend (processed: Int, total: Int) -> Unit)? = null,
        action: suspend (RunActivity) -> Unit,
    ) {
        val all = getAllRunsWithDetails()
        val total = all.size
        onProgress?.invoke(0, total)
        all.forEachIndexed { index, run ->
            action(run)
            onProgress?.invoke(index + 1, total)
        }
    }
    suspend fun importRuns(
        runs: List<RunActivity>,
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
    ): ImportRunsResult
    suspend fun getRunDetails(runId: Long): RunActivity?
    suspend fun deleteRun(runId: Long)
    suspend fun updateRunName(runId: Long, name: String)
    /** Saves the user's ski run corrections (JSON from SkiRunEditor), or clears them with null. */
    suspend fun updateSkiRunEdits(runId: Long, edits: String?)
    suspend fun updateRunWeatherAndNotes(
        runId: Long,
        weatherCondition: String?,
        temperatureC: Double?,
        windSpeedMs: Double?,
        windDirectionDeg: Int? = null,
        notes: String?,
    )
    suspend fun updateActivityType(runId: Long, type: hag1987haaa.pebble.iron.domain.model.ActivityType, profile: hag1987haaa.pebble.iron.domain.model.CalorieProfile? = null)
    suspend fun updateHealthConnectId(runId: Long, healthConnectId: String?)
    suspend fun updateIntervalsSyncStatus(
        runId: Long,
        activityId: String?,
        externalId: String?,
        syncStatus: String?,
        lastError: String?,
    )
    suspend fun getPendingIntervalsRunIds(): List<Long>
    suspend fun updateRunTelemetry(run: RunActivity)
    suspend fun updateRunRoute(runId: Long, route: List<LocationPoint>)
    suspend fun findRunIdsWithRouteDistanceDiscrepancy(): Set<Long>
}
