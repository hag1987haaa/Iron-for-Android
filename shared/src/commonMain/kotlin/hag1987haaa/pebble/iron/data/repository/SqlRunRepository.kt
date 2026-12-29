package hag1987haaa.pebble.iron.data.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import hag1987haaa.pebble.iron.db.PebbleTrackerDatabase
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.repository.ImportRunsResult
import hag1987haaa.pebble.iron.domain.repository.RunRepository
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.util.HealthUtils
import hag1987haaa.pebble.iron.util.RouteDistanceRepairer

class SqlRunRepository(db: PebbleTrackerDatabase) : RunRepository {

    private val queries = db.runActivityQueries

    override suspend fun saveRun(run: RunActivity): Long = withContext(Dispatchers.IO) {
        var insertedId: Long = 0
        queries.transaction {
            queries.insertRun(
                run.name,
                run.type.name,
                run.startTime.toString(),
            )
            val runId = queries.lastInsertId().executeAsOne()
            insertedId = runId

            run.route.forEach { point ->
                queries.insertLocation(
                    runId = runId,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    altitude = point.altitude,
                    speed = point.speed,
                    heartRate = point.heartRate?.toLong(),
                    steps = point.steps?.toLong(),
                    cadence = point.cadence?.toLong(),
                    power = point.power?.toLong(),
                    timestamp = point.timestamp.toString(),
                    isSegmentStart = if (point.isSegmentStart) 1L else 0L,
                )
            }

            queries.updateRun(
                name = run.name,
                endTime = run.endTime?.toString(),
                distanceMeters = run.distanceMeters,
                durationSeconds = run.durationSeconds,
                averagePaceSecondsPerKm = run.averagePaceSecondsPerKm,
                calories = run.calories,
                steps = run.steps?.toLong(),
                avgHeartRate = run.avgHeartRate,
                maxHeartRate = run.maxHeartRate,
                avgCadence = run.avgCadence,
                maxCadence = run.maxCadence,
                avgPower = run.avgPower,
                maxPower = run.maxPower,
                elevationGain = run.elevationGain,
                healthConnectId = run.healthConnectId,
                weatherCondition = run.weatherCondition,
                temperatureC = run.temperatureC,
                windSpeedMs = run.windSpeedMs,
                windDirectionDeg = run.windDirectionDeg?.toLong(),
                notes = run.notes,
                id = runId,
            )
            if (run.intervalsActivityId != null || run.intervalsExternalId != null || run.intervalsSyncStatus != null) {
                queries.updateIntervalsSyncStatus(
                    intervalsActivityId = run.intervalsActivityId,
                    intervalsExternalId = run.intervalsExternalId,
                    intervalsSyncStatus = run.intervalsSyncStatus,
                    intervalsLastError = run.intervalsLastError,
                    id = runId,
                )
            }
            if (run.skiRunEdits != null) {
                queries.updateSkiRunEdits(skiRunEdits = run.skiRunEdits, id = runId)
            }
        }
        insertedId
    }

    override fun getAllRuns(): Flow<List<RunActivity>> {
        return queries.getAllRuns()
            .asFlow()
            .mapToList(Dispatchers.IO)
            .map { entities ->
                entities.mapNotNull { entity ->
                    try {
                        RunActivity(
                            id = entity.id,
                            name = entity.name,
                            type = try {
                                ActivityType.valueOf(entity.type)
                            } catch (_: Exception) {
                                ActivityType.OTHER
                            },
                            startTime = try {
                                Instant.parse(entity.startTime)
                            } catch (_: Exception) {
                                Instant.fromEpochMilliseconds(0)
                            },
                            endTime = entity.endTime?.let {
                                try {
                                    Instant.parse(it)
                                } catch (_: Exception) {
                                    null
                                }
                            },
                            distanceMeters = entity.distanceMeters,
                            durationSeconds = entity.durationSeconds,
                            averagePaceSecondsPerKm = entity.averagePaceSecondsPerKm,
                            calories = entity.calories,
                            steps = entity.steps?.toInt(),
                            avgHeartRate = entity.avgHeartRate,
                            maxHeartRate = entity.maxHeartRate,
                            avgCadence = entity.avgCadence,
                            maxCadence = entity.maxCadence,
                            avgPower = entity.avgPower,
                            maxPower = entity.maxPower,
                            elevationGain = entity.elevationGain,
                            healthConnectId = entity.healthConnectId,
                            weatherCondition = entity.weatherCondition,
                            temperatureC = entity.temperatureC,
                            windSpeedMs = entity.windSpeedMs,
                            windDirectionDeg = entity.windDirectionDeg?.toInt(),
                            notes = entity.notes,
                            intervalsActivityId = entity.intervalsActivityId,
                            intervalsExternalId = entity.intervalsExternalId,
                            intervalsSyncStatus = entity.intervalsSyncStatus,
                            intervalsLastError = entity.intervalsLastError,
                            skiRunEdits = entity.skiRunEdits,
                        )
                    } catch (_: Exception) {
                        null
                    }
                }
            }
    }

    override suspend fun getAllRunsWithDetails(): List<RunActivity> = withContext(Dispatchers.IO) {
        val result = mutableListOf<RunActivity>()
        forEachRunWithDetails { result.add(it) }
        result
    }

    override suspend fun forEachRunWithDetails(
        onProgress: (suspend (processed: Int, total: Int) -> Unit)?,
        action: suspend (RunActivity) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val runs = queries.getAllRuns().executeAsList()
        val total = runs.size
        onProgress?.invoke(0, total)
        for ((index, runEntity) in runs.withIndex()) {
            val locations = queries.getLocationsForRun(runEntity.id).executeAsList().map {
                LocationPoint(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    altitude = it.altitude,
                    speed = it.speed,
                    heartRate = it.heartRate?.toInt(),
                    steps = it.steps?.toInt(),
                    cadence = it.cadence?.toInt(),
                    power = it.power?.toInt(),
                    timestamp = Instant.parse(it.timestamp),
                    isSegmentStart = it.isSegmentStart != 0L,
                )
            }

            val runActivity = RunActivity(
                id = runEntity.id,
                name = runEntity.name,
                type = try {
                    ActivityType.valueOf(runEntity.type)
                } catch (_: Exception) {
                    ActivityType.OTHER
                },
                startTime = Instant.parse(runEntity.startTime),
                endTime = runEntity.endTime?.let { Instant.parse(it) },
                distanceMeters = runEntity.distanceMeters,
                durationSeconds = runEntity.durationSeconds,
                averagePaceSecondsPerKm = runEntity.averagePaceSecondsPerKm,
                calories = runEntity.calories,
                steps = runEntity.steps?.toInt(),
                avgHeartRate = runEntity.avgHeartRate,
                maxHeartRate = runEntity.maxHeartRate,
                avgCadence = runEntity.avgCadence,
                maxCadence = runEntity.maxCadence,
                avgPower = runEntity.avgPower,
                maxPower = runEntity.maxPower,
                elevationGain = runEntity.elevationGain,
                healthConnectId = runEntity.healthConnectId,
                weatherCondition = runEntity.weatherCondition,
                temperatureC = runEntity.temperatureC,
                windSpeedMs = runEntity.windSpeedMs,
                windDirectionDeg = runEntity.windDirectionDeg?.toInt(),
                notes = runEntity.notes,
                intervalsActivityId = runEntity.intervalsActivityId,
                intervalsExternalId = runEntity.intervalsExternalId,
                intervalsSyncStatus = runEntity.intervalsSyncStatus,
                intervalsLastError = runEntity.intervalsLastError,
                skiRunEdits = runEntity.skiRunEdits,
                route = locations,
            )
            action(runActivity)
            onProgress?.invoke(index + 1, total)
        }
    }

    override suspend fun importRuns(
        runs: List<RunActivity>,
        onProgress: ((processed: Int, total: Int) -> Unit)?,
    ): ImportRunsResult = withContext(Dispatchers.IO) {
        var importedCount = 0
        var skippedCount = 0
        val total = runs.size
        onProgress?.invoke(0, total)
        queries.transaction {
            val existingStartTimes = queries.getAllRuns().executeAsList().mapTo(mutableSetOf()) { it.startTime }
            runs.forEachIndexed { index, run ->
                val startTimeKey = run.startTime.toString()
                if (!existingStartTimes.add(startTimeKey)) {
                    skippedCount++
                    onProgress?.invoke(index + 1, total)
                    return@forEachIndexed
                }

                queries.insertRun(run.name, run.type.name, startTimeKey)
                val runId = queries.lastInsertId().executeAsOne()

                run.route.forEach { point ->
                    queries.insertLocation(
                        runId = runId,
                        latitude = point.latitude,
                        longitude = point.longitude,
                        altitude = point.altitude,
                        speed = point.speed,
                        heartRate = point.heartRate?.toLong(),
                        steps = point.steps?.toLong(),
                        cadence = point.cadence?.toLong(),
                        power = point.power?.toLong(),
                        timestamp = point.timestamp.toString(),
                        isSegmentStart = if (point.isSegmentStart) 1L else 0L,
                    )
                }

                queries.updateRun(
                    name = run.name,
                    endTime = run.endTime?.toString(),
                    distanceMeters = run.distanceMeters,
                    durationSeconds = run.durationSeconds,
                    averagePaceSecondsPerKm = run.averagePaceSecondsPerKm,
                    calories = run.calories,
                    steps = run.steps?.toLong(),
                    avgHeartRate = run.avgHeartRate,
                    maxHeartRate = run.maxHeartRate,
                    avgCadence = run.avgCadence,
                    maxCadence = run.maxCadence,
                    avgPower = run.avgPower,
                    maxPower = run.maxPower,
                    elevationGain = run.elevationGain,
                    healthConnectId = null,
                    weatherCondition = run.weatherCondition,
                    temperatureC = run.temperatureC,
                    windSpeedMs = run.windSpeedMs,
                    windDirectionDeg = run.windDirectionDeg?.toLong(),
                    notes = run.notes,
                    id = runId,
                )
                if (run.intervalsActivityId != null || run.intervalsExternalId != null || run.intervalsSyncStatus != null) {
                    queries.updateIntervalsSyncStatus(
                        intervalsActivityId = run.intervalsActivityId,
                        intervalsExternalId = run.intervalsExternalId,
                        intervalsSyncStatus = run.intervalsSyncStatus,
                        intervalsLastError = run.intervalsLastError,
                        id = runId,
                    )
                }
                if (run.skiRunEdits != null) {
                    queries.updateSkiRunEdits(skiRunEdits = run.skiRunEdits, id = runId)
                }
                importedCount++
                onProgress?.invoke(index + 1, total)
            }
        }
        ImportRunsResult(importedCount = importedCount, skippedCount = skippedCount)
    }

    override suspend fun getRunDetails(runId: Long): RunActivity? = withContext(Dispatchers.IO) {
        val runEntity = queries.getAllRuns().executeAsList().find { it.id == runId } ?: return@withContext null
        val locations = queries.getLocationsForRun(runId).executeAsList().map {
            LocationPoint(
                latitude = it.latitude,
                longitude = it.longitude,
                altitude = it.altitude,
                speed = it.speed,
                heartRate = it.heartRate?.toInt(),
                steps = it.steps?.toInt(),
                cadence = it.cadence?.toInt(),
                power = it.power?.toInt(),
                timestamp = Instant.parse(it.timestamp),
                isSegmentStart = it.isSegmentStart != 0L,
            )
        }

        RunActivity(
            id = runEntity.id,
            name = runEntity.name,
            type = try {
                ActivityType.valueOf(runEntity.type)
            } catch (_: Exception) {
                ActivityType.OTHER
            },
            startTime = Instant.parse(runEntity.startTime),
            endTime = runEntity.endTime?.let { Instant.parse(it) },
            distanceMeters = runEntity.distanceMeters,
            durationSeconds = runEntity.durationSeconds,
            averagePaceSecondsPerKm = runEntity.averagePaceSecondsPerKm,
            calories = runEntity.calories,
            steps = runEntity.steps?.toInt(),
            avgHeartRate = runEntity.avgHeartRate,
            maxHeartRate = runEntity.maxHeartRate,
            avgCadence = runEntity.avgCadence,
            maxCadence = runEntity.maxCadence,
            avgPower = runEntity.avgPower,
            maxPower = runEntity.maxPower,
            elevationGain = runEntity.elevationGain,
            healthConnectId = runEntity.healthConnectId,
            weatherCondition = runEntity.weatherCondition,
            temperatureC = runEntity.temperatureC,
            windSpeedMs = runEntity.windSpeedMs,
            windDirectionDeg = runEntity.windDirectionDeg?.toInt(),
            notes = runEntity.notes,
            intervalsActivityId = runEntity.intervalsActivityId,
            intervalsExternalId = runEntity.intervalsExternalId,
            intervalsSyncStatus = runEntity.intervalsSyncStatus,
            intervalsLastError = runEntity.intervalsLastError,
            skiRunEdits = runEntity.skiRunEdits,
            route = locations,
        )
    }

    override suspend fun deleteRun(runId: Long) = withContext(Dispatchers.IO) {
        queries.transaction {
            queries.deleteLocationsForRun(runId)
            queries.deleteRun(runId)
        }
    }

    override suspend fun updateSkiRunEdits(runId: Long, edits: String?) = withContext(Dispatchers.IO) {
        queries.updateSkiRunEdits(skiRunEdits = edits, id = runId)
    }

    override suspend fun updateRunName(runId: Long, name: String) = withContext(Dispatchers.IO) {
        queries.updateRunName(name, runId)
    }

    override suspend fun updateRunWeatherAndNotes(
        runId: Long,
        weatherCondition: String?,
        temperatureC: Double?,
        windSpeedMs: Double?,
        windDirectionDeg: Int?,
        notes: String?,
    ) = withContext(Dispatchers.IO) {
        queries.updateRunWeatherAndNotes(
            weatherCondition = weatherCondition,
            temperatureC = temperatureC,
            windSpeedMs = windSpeedMs,
            windDirectionDeg = windDirectionDeg?.toLong(),
            notes = notes,
            id = runId,
        )
    }

    override suspend fun updateActivityType(runId: Long, type: ActivityType, profile: hag1987haaa.pebble.iron.domain.model.CalorieProfile?) = withContext(Dispatchers.IO) {
        val run = getRunDetails(runId)
        if (run == null) return@withContext

        val newCalories = if (profile != null) {
            HealthUtils.calculateCalories(
                type = type,
                profile = profile,
                durationSeconds = run.durationSeconds,
                distanceMeters = run.distanceMeters,
                elevationGainMeters = run.elevationGain ?: 0.0,
                avgHeartRate = run.avgHeartRate,
            )
        } else {
            run.calories
        }

        queries.transaction {
            if (newCalories != null) {
                queries.updateActivityTypeAndCalories(type.name, newCalories, runId)
            } else {
                queries.updateActivityType(type.name, runId)
            }
        }
    }

    override suspend fun updateHealthConnectId(runId: Long, healthConnectId: String?) = withContext(Dispatchers.IO) {
        queries.updateHealthConnectId(healthConnectId, runId)
    }

    override suspend fun updateIntervalsSyncStatus(
        runId: Long,
        activityId: String?,
        externalId: String?,
        syncStatus: String?,
        lastError: String?,
    ) = withContext(Dispatchers.IO) {
        queries.updateIntervalsSyncStatus(
            intervalsActivityId = activityId,
            intervalsExternalId = externalId,
            intervalsSyncStatus = syncStatus,
            intervalsLastError = lastError,
            id = runId,
        )
    }

    override suspend fun getPendingIntervalsRunIds(): List<Long> = withContext(Dispatchers.IO) {
        queries.getPendingIntervalsRuns().executeAsList().map { it.id }
    }

    override suspend fun updateRunTelemetry(run: RunActivity) = withContext(Dispatchers.IO) {
        if (run.id == 0L) return@withContext
        queries.transaction {
            queries.deleteLocationsForRun(run.id)
            run.route.forEach { point ->
                queries.insertLocation(
                    runId = run.id,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    altitude = point.altitude,
                    speed = point.speed,
                    heartRate = point.heartRate?.toLong(),
                    steps = point.steps?.toLong(),
                    cadence = point.cadence?.toLong(),
                    power = point.power?.toLong(),
                    timestamp = point.timestamp.toString(),
                    isSegmentStart = if (point.isSegmentStart) 1L else 0L,
                )
            }
            queries.updateRun(
                name = run.name,
                endTime = run.endTime?.toString(),
                distanceMeters = run.distanceMeters,
                durationSeconds = run.durationSeconds,
                averagePaceSecondsPerKm = run.averagePaceSecondsPerKm,
                calories = run.calories,
                steps = run.steps?.toLong(),
                avgHeartRate = run.avgHeartRate,
                maxHeartRate = run.maxHeartRate,
                avgCadence = run.avgCadence,
                maxCadence = run.maxCadence,
                avgPower = run.avgPower,
                maxPower = run.maxPower,
                elevationGain = run.elevationGain,
                healthConnectId = run.healthConnectId,
                weatherCondition = run.weatherCondition,
                temperatureC = run.temperatureC,
                windSpeedMs = run.windSpeedMs,
                windDirectionDeg = run.windDirectionDeg?.toLong(),
                notes = run.notes,
                id = run.id,
            )
        }
    }

    override suspend fun updateRunRoute(runId: Long, route: List<LocationPoint>) = withContext(Dispatchers.IO) {
        if (runId == 0L) return@withContext
        queries.transaction {
            queries.deleteLocationsForRun(runId)
            route.forEach { point ->
                queries.insertLocation(
                    runId = runId,
                    latitude = point.latitude,
                    longitude = point.longitude,
                    altitude = point.altitude,
                    speed = point.speed,
                    heartRate = point.heartRate?.toLong(),
                    steps = point.steps?.toLong(),
                    cadence = point.cadence?.toLong(),
                    power = point.power?.toLong(),
                    timestamp = point.timestamp.toString(),
                    isSegmentStart = if (point.isSegmentStart) 1L else 0L,
                )
            }
        }
    }

    override suspend fun findRunIdsWithRouteDistanceDiscrepancy(): Set<Long> = withContext(Dispatchers.IO) {
        val runs = queries.getAllRuns().executeAsList()
        val result = mutableSetOf<Long>()
        for (runEntity in runs) {
            if (runEntity.distanceMeters < RouteDistanceRepairer.MIN_RECORDED_DISTANCE_METERS) continue
            val activityType = try {
                ActivityType.valueOf(runEntity.type)
            } catch (_: Exception) {
                ActivityType.OTHER
            }
            if (!WorkoutTypeRegistry.getDefinition(activityType).usesGps) continue

            val locations = queries.getLocationsForRun(runEntity.id).executeAsList().map {
                LocationPoint(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    altitude = it.altitude,
                    speed = it.speed,
                    heartRate = it.heartRate?.toInt(),
                    steps = it.steps?.toInt(),
                    cadence = it.cadence?.toInt(),
                    power = it.power?.toInt(),
                    timestamp = Instant.parse(it.timestamp),
                    isSegmentStart = it.isSegmentStart != 0L,
                )
            }
            if (RouteDistanceRepairer.hasSignificantDiscrepancy(runEntity.distanceMeters, locations)) {
                result.add(runEntity.id)
            }
        }
        result
    }
}
