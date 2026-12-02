package com.powerbeats.core.jni

/** Visible rows group attached titles inside the video row above their parent, never in a gutter. */
data class TimelineRow(val track:Track,val top:Int,val texts:List<Pair<Clip,Int>>,val lanes:Int) {
    val videoTop get()=top
    val height get()=maxOf(1,lanes)*64
}

fun Project.textOverlayTrack(text:Clip):Track? {
    val parentIndex=tracks.indexOfFirst {track->track.trackType==TrackType.Video&&track.clips.any {it.id==text.parentClipId}}
    if(parentIndex<0)return null
    return tracks.take(parentIndex).lastOrNull {it.trackType==TrackType.Video}
}

/** Old projects and a title on the topmost video need a real, editable overlay row. */
fun Project.withTextOverlayTracks():Project {
    val parent=tracks.firstOrNull {it.trackType==TrackType.Video}?:return this
    val parentIds=parent.clips.map {it.id}.toSet()
    if(parentIds.isEmpty()||tracks.none {it.trackType==TrackType.Text&&it.clips.any {text->text.parentClipId in parentIds}})return this
    val number=(tracks.mapNotNull {it.id.removePrefix("V").toIntOrNull()}.maxOrNull()?:0)+1
    val overlay=Track("V$number","Video $number",TrackType.Video)
    return copy(tracks=tracks.toMutableList().apply {add(indexOf(parent),overlay)})
}

fun Project.timelineRows():List<TimelineRow> {
    val allTextClips=tracks.filter {it.trackType==TrackType.Text}.flatMap {it.clips}
        .filter {it.parentClipId!=null}.mapNotNull {effectiveTextClip(it)}
    val (subtitles,normalTexts)=allTextClips.partition {it.captionBatchId!=null}
    val grouped=normalTexts.groupBy {textOverlayTrack(it)?.id}
    val rows=mutableListOf<TimelineRow>()
    var top=28

    if(subtitles.isNotEmpty()) {
        val subTrack=Track("subtitles","Subtitles",TrackType.Text,
            isLocked=tracks.any {it.trackType==TrackType.Text&&it.clips.any {c->c.captionBatchId!=null}&&it.isLocked},
            isMuted=tracks.any {it.trackType==TrackType.Text&&it.clips.any {c->c.captionBatchId!=null}&&it.isMuted})
        val occupied=mutableListOf<MutableList<Pair<TimeRational,TimeRational>>>()
        val texts=subtitles.sortedBy {it.placement.timelineIn}.map {text->
            val lane=occupied.indexOfFirst {ranges->ranges.none {
                it.first<text.placement.timelineOut&&it.second>text.placement.timelineIn
            }}.takeIf {it>=0}?:occupied.size.also {occupied.add(mutableListOf())}
            occupied[lane].add(text.placement.timelineIn to text.placement.timelineOut)
            text to lane
        }
        val subRow=TimelineRow(subTrack,top,texts,maxOf(1,occupied.size))
        rows.add(subRow)
        top+=subRow.height
    }

    tracks.filterNot {it.isInlineTextStorage()}.forEach {track->
        val occupied=mutableListOf(track.clips.map {it.placement.timelineIn to it.placement.timelineOut}.toMutableList())
        val texts=grouped[track.id].orEmpty().sortedBy {it.placement.timelineIn}.map {text->
            val lane=occupied.indexOfFirst {ranges->ranges.none {
                it.first<text.placement.timelineOut&&it.second>text.placement.timelineIn
            }}.takeIf {it>=0}?:occupied.size.also {occupied.add(mutableListOf())}
            occupied[lane].add(text.placement.timelineIn to text.placement.timelineOut)
            text to lane
        }
        val row=TimelineRow(track,top,texts,occupied.size)
        rows.add(row)
        top+=row.height
    }
    return rows
}
