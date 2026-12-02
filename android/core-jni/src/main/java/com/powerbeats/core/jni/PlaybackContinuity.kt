package com.powerbeats.core.jni

/** Visual settings and labels do not change the decoder's source or clipping window. */
data class PlaybackSourceKey(val clipId:String,val assetId:String,val uri:String,val inUs:Long,val outUs:Long)
fun Clip.playbackSourceKey(uri:String)=PlaybackSourceKey(id,assetId,uri,trimRange.sourceIn.toMicros(),trimRange.sourceOut.toMicros())
fun Clip.samePlaybackTiming(other:Clip)=placement.timelineIn==other.placement.timelineIn && speedMultiplier==other.speedMultiplier

/** The audio master is never chased by video; followers correct only persistent large drift. */
fun playbackCorrectionNeeded(errorMs:Long,nowMs:Long,lastCorrectionMs:Long,audioMaster:Boolean=false):Boolean =
    !audioMaster && kotlin.math.abs(errorMs)>300 && nowMs-lastCorrectionMs>=1500

/** Spatial animation is drawn by the preview GPU layer, not by a bitmap decoder. */
fun ClipSettings.requiresSoftwarePreview():Boolean = copy(positionX=0f,positionY=0f,zoom=1f,rotation=0f,
    animation=animation.filterNot {it.property in setOf(AnimatedProperty.PositionX,AnimatedProperty.PositionY,AnimatedProperty.Zoom,AnimatedProperty.Rotation)})
    .requiresFrameRendering()
fun VideoFrameStack.requiresSoftwarePreview()=layers.count {it.type==TrackType.Video}>1||
    layers.any {it.clip.settings.blendMode!=LayerBlendMode.Normal}||adjustments.any {!it.isTextLayer}||
    video?.settings?.requiresSoftwarePreview()==true||video?.opacity?.let {it<1f}==true

/** These layers need a shared destination; a separate player surface cannot blend them. */
fun Project.requiresSoftwarePreviewAt(time: TimeRational): Boolean =
    overlappingVideoClipsAt(time) > 1 || videoStackAt(time).requiresSoftwarePreview()

fun Project.requiresBlendCompositionAt(time: TimeRational): Boolean =
    overlappingVideoClipsAt(time) > 1 || videoStackAt(time).requiresBlendComposition()

fun VideoFrameStack.requiresBlendComposition()=layers.count {it.type==TrackType.Video}>1||
    layers.any {it.type==TrackType.Adjustment}||
    layers.any {it.clip.settings.blendMode!=LayerBlendMode.Normal||it.type!=TrackType.Text&&it.clip.layerOpacity<1f}||
    video?.layerOpacity?.let {it<1f}==true
