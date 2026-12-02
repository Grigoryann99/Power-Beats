package com.powerbeats.core.jni

import kotlin.math.abs

data class TimelineSnap(val seconds: Double, val guide: Double? = null)

/** Sorted once per structural edit. Scrubbing and playback never use this index. */
class TimelineSnapIndex(project: Project) {
    private data class Edge(val seconds: Double, val clipId: String, val parentId: String?)
    private val edges = project.tracks.flatMap { it.clips }.filterNot { it.isDisabled }.flatMap {
        listOf(Edge(it.placement.timelineIn.toSeconds(), it.id, it.parentClipId),
            Edge(it.placement.timelineOut.toSeconds(), it.id, it.parentClipId))
    }.sortedBy { it.seconds }

    fun edge(raw: Double, clip: Clip, playhead: Double, tolerance: Double,
             enabled: Boolean, minimum: Double = 0.0, maximum: Double = Double.POSITIVE_INFINITY): TimelineSnap {
        val time = raw.coerceIn(minimum, maximum)
        if (!enabled || tolerance <= 0 || !time.isFinite()) return TimelineSnap(time)
        var best: Double? = null
        fun consider(target: Double) {
            if (target in minimum..maximum && abs(target-time) <= tolerance &&
                (best == null || abs(target-time) < abs(best!!-time))) best = target
        }
        consider(0.0); consider(playhead)
        var from = edges.binarySearchBy(time-tolerance) { it.seconds }
        if (from < 0) from = -from-1
        while (from > 0 && edges[from-1].seconds >= time-tolerance) from--
        for (i in from until edges.size) {
            val edge = edges[i]
            if (edge.seconds > time+tolerance) break
            if (edge.clipId != clip.id && edge.parentId != clip.id) consider(edge.seconds)
        }
        return TimelineSnap(best ?: time, best)
    }

    fun move(raw: Double, clip: Clip, playhead: Double, tolerance: Double, enabled: Boolean,
             minimum: Double = 0.0, maximum: Double = Double.POSITIVE_INFINITY): TimelineSnap {
        val start = raw.coerceIn(minimum, maximum)
        val first = edge(start, clip, playhead, tolerance, enabled, minimum, maximum)
        val duration = clip.duration().toSeconds()
        val last = edge(start+duration, clip, playhead, tolerance, enabled, minimum+duration, maximum+duration)
        return if (last.guide != null && (first.guide == null || abs(last.seconds-start-duration) < abs(first.seconds-start)))
            TimelineSnap(last.seconds-duration, last.guide) else first
    }
}

/** Converts a gesture's timeline edge to source time, including speed and reverse. */
fun Clip.trimSourceAt(timelineSeconds: Double, start: Boolean): TimeRational {
    val edge = if (start) placement.timelineIn else placement.timelineOut
    val source = if (start != settings.reverse) trimRange.sourceIn else trimRange.sourceOut
    val delta = (timelineSeconds-edge.toSeconds()) * speedMultiplier * if (settings.reverse) -1 else 1
    return source + TimeRational.fromSeconds(delta)
}
