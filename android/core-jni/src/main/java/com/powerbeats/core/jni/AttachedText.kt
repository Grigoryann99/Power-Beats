package com.powerbeats.core.jni

import java.util.UUID

fun Project.parentVideo(text:Clip):Clip?=text.parentClipId?.let {id->tracks.filter {it.trackType==TrackType.Video}.flatMap {it.clips}.firstOrNull {it.id==id}}
fun Project.inlineTextFor(track:Track):List<Clip> {
    val parents=track.clips.map {it.id}.toSet()
    return tracks.filter {it.trackType==TrackType.Text}.flatMap {it.clips}.filter {it.parentClipId in parents}
        .mapNotNull {effectiveTextClip(it)}.sortedBy {it.placement.timelineIn}
}
fun Project.effectiveTextClip(text:Clip):Clip? {
    if(text.parentClipId==null)return text
    val parent=parentVideo(text)?:return null
    val from=maxOf(text.placement.timelineIn,parent.placement.timelineIn)
    val to=minOf(text.placement.timelineOut,parent.placement.timelineOut)
    return if(to>from)text.slice(from,to)else null
}
fun Track.isInlineTextStorage()=trackType==TrackType.Text&&clips.all {it.parentClipId!=null}

fun Project.positionAttachedText(text:Clip,at:TimeRational):Clip {
    val parent=parentVideo(text)?:error("The video's text attachment is missing")
    val shown=effectiveTextClip(text)?:error("Place the text inside its video clip first")
    val start=at.coerceIn(parent.placement.timelineIn,parent.placement.timelineOut-shown.duration())
    return shown.copy(placement=shown.placement.copy(timelineIn=start,timelineOut=start+shown.duration()))
}

/** Preserve previously created text, attaching overlapping entries to their V1 clip on load. */
fun Project.attachLegacyText():Project {
    val videos=tracks.filter {it.trackType==TrackType.Video}.sortedBy {if(it.id=="V1")0 else 1}.flatMap {it.clips}
    return copy(tracks=tracks.map {track->if(track.trackType!=TrackType.Text)track else track.copy(clips=track.clips.map {text->
        if(text.parentClipId!=null)text else videos.firstOrNull {
            it.placement.timelineIn<text.placement.timelineOut&&it.placement.timelineOut>text.placement.timelineIn
        }?.let {text.copy(parentClipId=it.id)}?:text
    })}).withTextOverlayTracks()
}

/** Reconcile parent edits once, including RippleAll commands which may already have moved text. */
internal fun Project.followTextParents(previous:Project):Project {
    val oldParents=previous.tracks.filter {it.trackType==TrackType.Video}.flatMap {it.clips}.associateBy {it.id}
    val parents=tracks.filter {it.trackType==TrackType.Video}.flatMap {it.clips}.associateBy {it.id}
    val oldText=previous.tracks.filter {it.trackType==TrackType.Text}.flatMap {it.clips}.associateBy {it.id}
    return copy(tracks=tracks.map {track->if(track.trackType!=TrackType.Text)track else track.copy(clips=track.clips.mapNotNull {text->
        val parentId=text.parentClipId?:return@mapNotNull text
        val parent=parents[parentId]?:return@mapNotNull null
        val old=oldParents[parentId]?:return@mapNotNull text
        val original=oldText[text.id]?.takeIf {it.parentClipId==parentId}?:return@mapNotNull text
        if(old.speedMultiplier!=parent.speedMultiplier) {
            val ratio=old.speedMultiplier/parent.speedMultiplier
            val from=parent.placement.timelineIn+TimeRational.fromSeconds((original.placement.timelineIn-old.placement.timelineIn).toSeconds()*ratio)
            val length=TimeRational.fromSeconds(original.duration().toSeconds()*ratio)
            text.copy(placement=text.placement.copy(timelineIn=from,timelineOut=from+length),
                trimRange=text.trimRange.copy(sourceOut=text.trimRange.sourceIn+length),
                settings=text.settings.copy(animationOffsetSeconds=original.settings.animationOffsetSeconds*ratio,
                    animation=original.settings.animation.map {curve->curve.copy(keys=curve.keys.map {it.copy(seconds=it.seconds*ratio)})}))
        } else if(old.trimRange==parent.trimRange&&old.placement.timelineIn!=parent.placement.timelineIn) {
            val delta=parent.placement.timelineIn-old.placement.timelineIn
            text.copy(placement=text.placement.copy(timelineIn=original.placement.timelineIn+delta,timelineOut=original.placement.timelineOut+delta))
        } else text
    })})
}

internal fun Project.copyAttachedText(copies:List<Pair<Clip,Clip>>):Project = copy(tracks=tracks.map {track->
    if(track.trackType!=TrackType.Text)track else track.copy(clips=track.clips+copies.flatMap {(from,to)->
        val delta=to.placement.timelineIn-from.placement.timelineIn
        track.clips.filter {it.parentClipId==from.id}.map {text->text.copy(id=UUID.randomUUID().toString(),parentClipId=to.id,
            placement=text.placement.copy(timelineIn=text.placement.timelineIn+delta,timelineOut=text.placement.timelineOut+delta))}
    })
})

internal fun Project.splitAttachedText(parent:String,rightParent:String,at:TimeRational):Project=copy(tracks=tracks.map {track->
    if(track.trackType!=TrackType.Text)track else track.copy(clips=track.clips.flatMap {text->
        when {
            text.parentClipId!=parent||text.placement.timelineOut<=at->listOf(text)
            text.placement.timelineIn>=at->listOf(text.copy(parentClipId=rightParent))
            else->listOf(text.slice(text.placement.timelineIn,at),text.slice(at,text.placement.timelineOut).copy(id=UUID.randomUUID().toString(),parentClipId=rightParent))
        }
    })
})
