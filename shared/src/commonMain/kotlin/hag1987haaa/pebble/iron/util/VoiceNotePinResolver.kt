package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs

data class VoiceNotePin(
    val index: Int,
    val header: String,
    val text: String,
    val latitude: Double,
    val longitude: Double,
)

/**
 * Resolves timestamped / distance-stamped voice memo lines in [RunActivity.notes]
 * back to their GPS coordinates along [route] without requiring DB schema changes.
 *
 * Supported stamp tokens inside `[...]`:
 * - Distance: `4.2km`, `2.6mi`
 * - Elapsed time: `25m10s`, `1h05m10s`, `45s`, or legacy `02:06` / `1:05:10`
 * - Clock time: `03:02 PM`, `08:15 AM`, or legacy 24h `13:59`
 *
 * Lines after `--- Post ---` are post-workout notes and are intentionally excluded from map pins.
 */
object VoiceNotePinResolver {
    private const val PAUSE_GAP_MS = 10_000L
    private const val POST_DIVIDER = "--- Post ---"

    private val bracketRegex = Regex("""^\[([^\]]+)]\s*(.+)$""")
    private val distRegex = Regex("""^(\d+(?:\.\d+)?)(km|mi)$""", RegexOption.IGNORE_CASE)
    private val hmsUnitRegex = Regex("""^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)$""")
    private val clockAmPmRegex = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""", RegexOption.IGNORE_CASE)
    private val colonTimeRegex = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""")

    fun resolve(
        notes: String?,
        route: List<LocationPoint>,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): List<VoiceNotePin> {
        if (notes.isNullOrBlank()) return emptyList()
        val validPoints = route.filter { it.hasValidGpsCoordinate() }
        if (validPoints.isEmpty()) return emptyList()

        // Precompute cumulative distance (meters) and cumulative active elapsed seconds per valid point
        val cumDistMeters = DoubleArray(validPoints.size)
        val cumElapsedSec = LongArray(validPoints.size)
        var accDist = 0.0
        var accElapsedMs = 0L
        for (i in 1 until validPoints.size) {
            val prev = validPoints[i - 1]
            val cur = validPoints[i]
            val dtMs = cur.timestamp.toEpochMilliseconds() - prev.timestamp.toEpochMilliseconds()
            val isPause = cur.isSegmentStart || dtMs >= PAUSE_GAP_MS || dtMs < 0L
            if (!isPause) {
                accDist += LocationUtils.calculateDistance(prev.latitude, prev.longitude, cur.latitude, cur.longitude)
                accElapsedMs += dtMs
            }
            cumDistMeters[i] = accDist
            cumElapsedSec[i] = accElapsedMs / 1000L
        }

        val pins = mutableListOf<VoiceNotePin>()
        var pinIndex = 1

        for (rawLine in notes.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line == POST_DIVIDER) break

            val match = bracketRegex.matchEntire(line) ?: continue
            val headerContent = match.groupValues[1].trim()
            val text = match.groupValues[2].trim()
            if (text.isEmpty()) continue

            val tokens = headerContent.split("/").map { it.trim() }.filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue

            var distMeters: Double? = null
            var elapsedSec: Long? = null
            var clockMinutesOfDay: Int? = null

            val colonTokens = mutableListOf<MatchResult>()
            for (token in tokens) {
                val dm = distRegex.matchEntire(token)
                if (dm != null) {
                    val v = dm.groupValues[1].toDoubleOrNull() ?: continue
                    val unit = dm.groupValues[2].lowercase()
                    distMeters = if (unit == "mi") v * 1609.344 else v * 1000.0
                    continue
                }
                val hm = hmsUnitRegex.matchEntire(token)
                if (hm != null) {
                    val h = hm.groupValues[1].toLongOrNull() ?: 0L
                    val m = hm.groupValues[2].toLongOrNull() ?: 0L
                    val s = hm.groupValues[3].toLongOrNull() ?: 0L
                    elapsedSec = h * 3600L + m * 60L + s
                    continue
                }
                val ampm = clockAmPmRegex.matchEntire(token)
                if (ampm != null) {
                    val h12 = ampm.groupValues[1].toIntOrNull() ?: continue
                    val min = ampm.groupValues[2].toIntOrNull() ?: continue
                    val isPm = ampm.groupValues[3].equals("PM", ignoreCase = true)
                    val h24 = when {
                        isPm && h12 < 12 -> h12 + 12
                        !isPm && h12 == 12 -> 0
                        else -> h12
                    }
                    clockMinutesOfDay = h24 * 60 + min
                    continue
                }
                val cm = colonTimeRegex.matchEntire(token)
                if (cm != null) {
                    colonTokens.add(cm)
                }
            }

            // Legacy format disambiguation (e.g. `[13:59 / 02:06 / 0.3km]` where first is 24h clock, second is MM:SS elapsed)
            if (colonTokens.size >= 2 && clockMinutesOfDay == null && elapsedSec == null) {
                val c0 = colonTokens[0]
                val h24 = c0.groupValues[1].toIntOrNull()
                val min = c0.groupValues[2].toIntOrNull()
                if (h24 != null && min != null && c0.groupValues[3].isEmpty() && h24 in 0..23 && min in 0..59) {
                    clockMinutesOfDay = h24 * 60 + min
                }
                val c1 = colonTokens[1]
                elapsedSec = parseColonElapsedSeconds(c1)
            } else if (colonTokens.size == 1 && elapsedSec == null) {
                val c0 = colonTokens[0]
                if (c0.groupValues[3].isNotEmpty()) {
                    elapsedSec = parseColonElapsedSeconds(c0)
                } else if (clockMinutesOfDay == null) {
                    // Single HH:MM / MM:SS token: check if it matches elapsed or clock
                    val a = c0.groupValues[1].toIntOrNull() ?: 0
                    val b = c0.groupValues[2].toIntOrNull() ?: 0
                    val totalRouteSec = cumElapsedSec.lastOrNull() ?: 0L
                    val asElapsed = a * 60L + b
                    if (asElapsed <= totalRouteSec + 60L) {
                        elapsedSec = asElapsed
                    } else if (a in 0..23 && b in 0..59) {
                        clockMinutesOfDay = a * 60 + b
                    }
                } else {
                    elapsedSec = parseColonElapsedSeconds(c0)
                }
            }

            val bestIdx = findBestPointIndex(
                validPoints = validPoints,
                cumDistMeters = cumDistMeters,
                cumElapsedSec = cumElapsedSec,
                distMeters = distMeters,
                elapsedSec = elapsedSec,
                clockMinutesOfDay = clockMinutesOfDay,
                timeZone = timeZone,
            ) ?: continue

            val pt = validPoints[bestIdx]
            pins.add(
                VoiceNotePin(
                    index = pinIndex++,
                    header = "[$headerContent]",
                    text = text,
                    latitude = pt.latitude,
                    longitude = pt.longitude,
                )
            )
        }

        return pins
    }

    private fun parseColonElapsedSeconds(match: MatchResult): Long? {
        val g1 = match.groupValues[1].toLongOrNull() ?: return null
        val g2 = match.groupValues[2].toLongOrNull() ?: return null
        val g3 = match.groupValues[3].toLongOrNull()
        return if (g3 != null) g1 * 3600L + g2 * 60L + g3 else g1 * 60L + g2
    }

    private fun findBestPointIndex(
        validPoints: List<LocationPoint>,
        cumDistMeters: DoubleArray,
        cumElapsedSec: LongArray,
        distMeters: Double?,
        elapsedSec: Long?,
        clockMinutesOfDay: Int?,
        timeZone: TimeZone,
    ): Int? {
        if (elapsedSec != null) {
            var bestIdx = 0
            var bestDiff = Long.MAX_VALUE
            for (i in cumElapsedSec.indices) {
                val diff = abs(cumElapsedSec[i] - elapsedSec)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i
                }
            }
            return bestIdx
        }

        if (distMeters != null && (cumDistMeters.lastOrNull() ?: 0.0) > 0.0) {
            var bestIdx = 0
            var bestDiff = Double.MAX_VALUE
            for (i in cumDistMeters.indices) {
                val diff = abs(cumDistMeters[i] - distMeters)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i
                }
            }
            return bestIdx
        }

        if (clockMinutesOfDay != null) {
            var bestIdx = -1
            var bestDiff = Int.MAX_VALUE
            for (i in validPoints.indices) {
                val local = validPoints[i].timestamp.toLocalDateTime(timeZone)
                val ptMin = local.hour * 60 + local.minute
                val diff = minOf(abs(ptMin - clockMinutesOfDay), 1440 - abs(ptMin - clockMinutesOfDay))
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i
                }
            }
            if (bestIdx >= 0 && bestDiff <= 2) {
                return bestIdx
            }
        }

        return null
    }
}
