package com.powerbeats.core.jni

sealed class ExportSegment {
    data class Gap(val durationUs: Long, val adjustments: List<Clip> = emptyList()) : ExportSegment()
    data class Video(val clip: Clip, val asset: MediaAsset, val adjustments: List<Clip> = emptyList(),
        val layers:List<FrameLayer> = emptyList(),val layerAssets:List<MediaAsset> = emptyList()) : ExportSegment()
}

private fun Project.checkedAsset(clip: Clip): MediaAsset {
    require(clip.speedMultiplier.isFinite() && clip.speedMultiplier in 0.125..8.0) { "Invalid clip speed" }
    require(clip.opacity.isFinite()&&clip.opacity in 0f..1f&&clip.settings.blendOpacity.isFinite()&&clip.settings.blendOpacity in 0f..1f) { "Invalid layer opacity" }
    require(clip.effects.none { it.isEnabled }) { "Remove unsupported effects before exporting" }
    val asset = assets.firstOrNull { it.id == clip.assetId } ?: error("Missing media for ${clip.name}")
    require(clip.trimRange.sourceIn >= TimeRational.ZERO && clip.trimRange.sourceOut <= asset.duration &&
        clip.trimRange.duration() > TimeRational.ZERO) { "Invalid source range for ${clip.name}" }
    require(kotlin.math.abs(clip.trimRange.duration().toMicros() / clip.speedMultiplier - clip.duration().toMicros()) <= 2) {
        "Clip timing is inconsistent; re-import this clip"
    }
    return asset
}

/** Flatten opaque video layers at every cut. Upper tracks cover lower video, without discarding its audio. */
fun Project.exportPlan(): List<ExportSegment> {
    require(duration() > TimeRational.ZERO && tracks.any { !it.isMuted && it.clips.any { c -> !c.isDisabled } }) {
        "Add media to the timeline before exporting"
    }
    val visible = tracks.filter { it.trackType != TrackType.Audio && !it.isMuted }.flatMap { it.clips }.filterNot { it.isDisabled }
        .mapNotNull {if(it.parentClipId!=null)effectiveTextClip(it)else it}
    tracks.filter { it.trackType == TrackType.Video && !it.isMuted }.flatMap { it.clips }.filterNot { it.isDisabled }.forEach { checkedAsset(it) }
    val boundaries = (listOf(TimeRational.ZERO, duration()) +
        visible.flatMap { listOf(it.placement.timelineIn, it.placement.timelineOut) }).distinct().sorted()
    val result = mutableListOf<ExportSegment>()
    boundaries.zipWithNext().forEach { (start, end) ->
        if (end <= start) return@forEach
        val stack = videoStackAt(start)
        val original = stack.video
        val adjustments = stack.adjustments.map { it.slice(start, end) }
        val layers=if(stack.layers.count {it.type==TrackType.Video}>1)stack.layers.map {it.copy(clip=it.clip.slice(start,end))}else emptyList()
        if (original == null) {
            val previous = result.lastOrNull()
            if (previous is ExportSegment.Gap && previous.adjustments.isEmpty() && adjustments.isEmpty())
                result[result.lastIndex] = ExportSegment.Gap(previous.durationUs + (end - start).toMicros())
            else result += ExportSegment.Gap((end - start).toMicros(), adjustments)
        } else {
            val slice = original.slice(start, end)
            val previous = result.lastOrNull()
            if (previous is ExportSegment.Video && previous.clip.id == slice.id && !slice.settings.reverse &&
                previous.adjustments.isEmpty() && adjustments.isEmpty() &&previous.layers.isEmpty()&&layers.isEmpty()&&previous.clip.trimRange.sourceOut == slice.trimRange.sourceIn) {
                result[result.lastIndex] = previous.copy(clip = previous.clip.copy(
                    placement = previous.clip.placement.copy(timelineOut = end),
                    trimRange = previous.clip.trimRange.copy(sourceOut = slice.trimRange.sourceOut)))
            } else result += ExportSegment.Video(slice, checkedAsset(original), adjustments,layers,
                layers.filter {it.type==TrackType.Video}.map {checkedAsset(it.clip)}.distinctBy {it.id})
        }
    }
    return result
}

/** A complete, gap-preserving audio sequence per audible track, including embedded video sound. */
fun Project.audioExportPlans(): List<List<ExportSegment>> = tracks.filterNot { it.isMuted }.mapNotNull { track ->
    val clips = track.clips.filter { !it.isDisabled && !it.isMuted && assets.any { a -> a.id == it.assetId && a.hasAudio } }
        .sortedBy { it.placement.timelineIn }
    if (clips.isEmpty()) return@mapNotNull null
    val result = mutableListOf<ExportSegment>()
    var cursor = TimeRational.ZERO
    clips.forEach { clip ->
        require(clip.placement.timelineIn >= cursor) { "Audio clips overlap on the same track" }
        val asset = checkedAsset(clip)
        if (clip.placement.timelineIn > cursor) result += ExportSegment.Gap((clip.placement.timelineIn - cursor).toMicros())
        result += ExportSegment.Video(clip, asset)
        cursor = clip.placement.timelineOut
    }
    if (duration() > cursor) result += ExportSegment.Gap((duration() - cursor).toMicros())
    result
}
