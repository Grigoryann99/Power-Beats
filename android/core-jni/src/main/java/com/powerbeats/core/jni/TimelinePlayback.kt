package com.powerbeats.core.jni

fun Clip.contains(time: TimeRational) = !isDisabled && time >= placement.timelineIn && time < placement.timelineOut

/** Tracks are stored top to bottom. An empty upper track reveals the lower video. */
fun Project.overlappingVideoClipsAt(time: TimeRational): Int =
    tracks.filter { it.trackType == TrackType.Video && !it.isMuted }
        .count { track -> track.clips.any { it.contains(time) } }

fun Project.visibleVideoAt(time: TimeRational): Clip? =
    tracks.filter { it.trackType == TrackType.Video && !it.isMuted }
        .firstNotNullOfOrNull { track -> track.clips.firstOrNull { it.contains(time) } }

/** Embedded video audio remains audible under other video layers unless explicitly muted/detached. */
fun Project.audibleClipsAt(time: TimeRational): List<Pair<String, Clip>> =
    tracks.filterNot { it.isMuted }.mapNotNull { track ->
        track.clips.firstOrNull { clip -> clip.contains(time) && !clip.isMuted && assets.any { it.id == clip.assetId && it.hasAudio } }
            ?.let { track.id to it }
    }

data class VideoFrameStack(val video: Clip?, val adjustments: List<Clip>, val layers:List<FrameLayer> = emptyList()) {
    fun requiresFrameRendering() = adjustments.isNotEmpty() || layers.count {it.type==TrackType.Video}>1 ||
        video?.settings?.requiresFrameRendering()==true || video?.opacity?.let {it<1f}==true
}

/** Bottom-to-top operations, stopping below an ordinary opaque covering video. */
fun Project.videoStackAt(time: TimeRational): VideoFrameStack {
    val topDown=mutableListOf<FrameLayer>()
    val hasMutedVideo=tracks.any {it.trackType==TrackType.Video&&it.isMuted}
    val captions=tracks.filter {it.trackType==TrackType.Text&&!it.isMuted}.flatMap {it.clips}
        .filter {it.contains(time)&&it.parentClipId!=null}
        .filter {!hasMutedVideo||textOverlayTrack(it)?.isMuted!=true}.groupBy {it.parentClipId}
    var primary:Clip?=null
    loop@for(track in tracks.filterNot {it.isMuted}) {
        if(track.trackType==TrackType.Text) {
            topDown+=track.clips.filter {it.contains(time)&&it.parentClipId==null}.map {FrameLayer(it,TrackType.Text)}
            continue
        }
        val clip=track.clips.firstOrNull {it.contains(time)}?:continue
        when(track.trackType) {
            TrackType.Video->{
                if(primary==null)primary=clip
                topDown+=captions[clip.id].orEmpty().asReversed().map {FrameLayer(it,TrackType.Text)}
                topDown+=FrameLayer(clip,TrackType.Video)
                val local=(time-clip.placement.timelineIn).toSeconds();val s=clip.settings
                val asset=assets.firstOrNull {it.id==clip.assetId}
                val sourceAspect=if(asset!=null&&asset.width>0&&asset.height>0)
                    asset.width.toFloat()*(1-s.cropLeft-s.cropRight)/(asset.height*(1-s.cropTop-s.cropBottom))else width.toFloat()/height
                val canvasAspect=width.toFloat()/height
                val fitX=minOf(1f,sourceAspect/canvasAspect);val fitY=minOf(1f,canvasAspect/sourceAspect)
                val zoom=s.animated(AnimatedProperty.Zoom,local,s.zoom)
                val covering=clip.layerOpacity>=1f&&s.blendMode==LayerBlendMode.Normal&&
                    !(s.aiSubjectMask.enabled&&s.aiSubjectMask.mode==AiSubjectMaskMode.Cutout)&&
                    s.animated(AnimatedProperty.Rotation,local,s.rotation)%180f==0f&&
                    fitX*zoom>=1+2*kotlin.math.abs(s.animated(AnimatedProperty.PositionX,local,s.positionX))-.00001f&&
                    fitY*zoom>=1+2*kotlin.math.abs(s.animated(AnimatedProperty.PositionY,local,s.positionY))-.00001f
                if(covering)break@loop
            }
            TrackType.Adjustment->topDown+=FrameLayer(clip,TrackType.Adjustment)
            else->Unit
        }
    }
    val operations=topDown.asReversed()
    val topVideoIndex=operations.indexOfLast {it.type==TrackType.Video}
    val above=operations.drop(topVideoIndex+1).map {it.clip}
    return VideoFrameStack(primary,above,operations)
}
