package hag1987haaa.pebble.iron.util

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Runs as the user corrected them, stored with the workout. Once a session is edited its run list
 * is exactly [runs]: inclusive route index ranges, sorted and non-overlapping. [routeSize] ties
 * the edits to the route they were made on, so a rewritten route falls back to auto-detection
 * instead of pointing at the wrong points.
 */
@Serializable
data class SkiRunEdits(
    val version: Int = CURRENT_VERSION,
    val routeSize: Int,
    val runs: List<List<Int>>,
) {
    fun appliesTo(routeSize: Int): Boolean = version == CURRENT_VERSION && this.routeSize == routeSize

    fun ranges(): List<Pair<Int, Int>> = runs.mapNotNull { r ->
        if (r.size == 2 && r[0] in 0 until routeSize && r[1] in 0 until routeSize && r[0] < r[1]) r[0] to r[1] else null
    }

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** Why an edit could not be applied; the UI shows a matching message. */
enum class SkiEditError { TOO_SHORT, OVERLAPS, OUT_OF_RANGE, NOTHING_TO_MERGE }

sealed class SkiEditResult {
    data class Ok(val edits: SkiRunEdits) : SkiEditResult()
    data class Rejected(val reason: SkiEditError) : SkiEditResult()
}

object SkiRunEditor {
    /** Fewest route points a run may span. */
    const val MIN_RUN_POINTS = 5

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(edits: SkiRunEdits): String = json.encodeToString(SkiRunEdits.serializer(), edits)

    fun decode(raw: String?): SkiRunEdits? {
        if (raw.isNullOrBlank()) return null
        return try { json.decodeFromString(SkiRunEdits.serializer(), raw) } catch (_: Exception) { null }
    }

    /** Starting point for the first edit: the runs as currently shown. */
    fun fromSummary(summary: SkiSessionSummary, routeSize: Int): SkiRunEdits =
        SkiRunEdits(routeSize = routeSize, runs = summary.runs.map { listOf(it.startIndex, it.endIndex) })

    private fun SkiRunEdits.withRanges(ranges: List<Pair<Int, Int>>): SkiRunEdits =
        copy(runs = ranges.sortedBy { it.first }.map { listOf(it.first, it.second) })

    private fun overlapsAny(ranges: List<Pair<Int, Int>>, start: Int, end: Int, except: Int = -1): Boolean =
        ranges.withIndex().any { (i, r) -> i != except && start <= r.second && end >= r.first }

    /** Removes the run at [runIndex] (0-based, in order); its time is no longer counted as skiing. */
    fun delete(edits: SkiRunEdits, runIndex: Int): SkiEditResult {
        val ranges = edits.ranges()
        if (runIndex !in ranges.indices) return SkiEditResult.Rejected(SkiEditError.OUT_OF_RANGE)
        return SkiEditResult.Ok(edits.withRanges(ranges.filterIndexed { i, _ -> i != runIndex }))
    }

    /** Joins the run at [runIndex] with the one after it (and whatever lay between them). */
    fun mergeWithNext(edits: SkiRunEdits, runIndex: Int): SkiEditResult {
        val ranges = edits.ranges()
        if (runIndex !in ranges.indices) return SkiEditResult.Rejected(SkiEditError.OUT_OF_RANGE)
        if (runIndex + 1 !in ranges.indices) return SkiEditResult.Rejected(SkiEditError.NOTHING_TO_MERGE)
        val merged = ranges[runIndex].first to ranges[runIndex + 1].second
        val out = ranges.toMutableList()
        out[runIndex] = merged
        out.removeAt(runIndex + 1)
        return SkiEditResult.Ok(edits.withRanges(out))
    }

    /** Splits the run at [runIndex] in two at route index [at]: [start, at] and [at + 1, end]. */
    fun split(edits: SkiRunEdits, runIndex: Int, at: Int): SkiEditResult {
        val ranges = edits.ranges()
        if (runIndex !in ranges.indices) return SkiEditResult.Rejected(SkiEditError.OUT_OF_RANGE)
        val (s, e) = ranges[runIndex]
        if (at - s + 1 < MIN_RUN_POINTS || e - at < MIN_RUN_POINTS) return SkiEditResult.Rejected(SkiEditError.TOO_SHORT)
        val out = ranges.toMutableList()
        out[runIndex] = s to at
        out.add(runIndex + 1, (at + 1) to e)
        return SkiEditResult.Ok(edits.withRanges(out))
    }

    /** Moves the start and end of the run at [runIndex]; it may not run into its neighbours. */
    fun setBounds(edits: SkiRunEdits, runIndex: Int, start: Int, end: Int): SkiEditResult {
        val ranges = edits.ranges()
        if (runIndex !in ranges.indices) return SkiEditResult.Rejected(SkiEditError.OUT_OF_RANGE)
        validate(edits, ranges, start, end, except = runIndex)?.let { return SkiEditResult.Rejected(it) }
        val out = ranges.toMutableList()
        out[runIndex] = start to end
        return SkiEditResult.Ok(edits.withRanges(out))
    }

    /** Adds a run the detector missed. */
    fun add(edits: SkiRunEdits, start: Int, end: Int): SkiEditResult {
        val ranges = edits.ranges()
        validate(edits, ranges, start, end)?.let { return SkiEditResult.Rejected(it) }
        return SkiEditResult.Ok(edits.withRanges(ranges + (start to end)))
    }

    /** Problem with putting a run at [start]..[end], or null if it fits. */
    fun validate(edits: SkiRunEdits, start: Int, end: Int, exceptRunIndex: Int = -1): SkiEditError? =
        validate(edits, edits.ranges(), start, end, exceptRunIndex)

    private fun validate(edits: SkiRunEdits, ranges: List<Pair<Int, Int>>, start: Int, end: Int, except: Int = -1): SkiEditError? {
        if (start < 0 || end >= edits.routeSize || start >= end) return SkiEditError.OUT_OF_RANGE
        if (end - start + 1 < MIN_RUN_POINTS) return SkiEditError.TOO_SHORT
        if (overlapsAny(ranges, start, end, except)) return SkiEditError.OVERLAPS
        return null
    }
}
