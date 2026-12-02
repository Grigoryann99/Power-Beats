package com.powerbeats.core.jni

/** Absolute source time, independent of timeline position, speed, or transform. */
data class ProxySourceRange(val assetId:String,val inUs:Long,val outUs:Long) {
    val durationUs:Long get()=outUs-inUs
    fun contains(other:ProxySourceRange)=assetId==other.assetId && inUs<=other.inUs && outUs>=other.outUs
    fun parts(stepUs:Long=4_000_000L):List<ProxySourceRange> {
        require(stepUs>0 && inUs>=0 && outUs>inUs)
        val result=mutableListOf<ProxySourceRange>();var start=inUs
        while(start<outUs) {
            val end=minOf(outUs,(start/stepUs+1)*stepUs)
            result+=copy(inUs=start,outUs=end);start=end
        }
        return result
    }
}

fun Project.proxySourceRanges():List<ProxySourceRange> = assets.filter {it.width>0&&it.duration>TimeRational.ZERO}.mapNotNull {asset->
    val clips=tracks.filter {it.trackType==TrackType.Video}.flatMap {it.clips}.filter {it.assetId==asset.id&&!it.isDisabled}
    if(clips.isEmpty()) null else {
        val start=clips.minOf {it.trimRange.sourceIn.toMicros()}.coerceAtLeast(0)
        val end=clips.maxOf {it.trimRange.sourceOut.toMicros()}.coerceAtMost(asset.duration.toMicros())
        if(end>start)ProxySourceRange(asset.id,start,end)else null
    }
}

/** Shift only the video reader's trim. Audio and the project's original media keep source time. */
fun Clip.relativeToProxy(sourceInUs:Long):Clip = if(sourceInUs==0L)this else copy(trimRange=TrimRange(
    TimeRational.fromMicros(trimRange.sourceIn.toMicros()-sourceInUs),
    TimeRational.fromMicros(trimRange.sourceOut.toMicros()-sourceInUs)))
