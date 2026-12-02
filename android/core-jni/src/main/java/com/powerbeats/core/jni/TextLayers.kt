package com.powerbeats.core.jni

const val TEXT_LAYER_ASSET="powerbeats:text"
val Clip.isTextLayer:Boolean get()=assetId==TEXT_LAYER_ASSET
val TrackType.isGenerated:Boolean get()=this==TrackType.Adjustment||this==TrackType.Text

fun Project.textLayersAt(time:TimeRational):List<Clip> = videoStackAt(time).let {stack->
    // This helper serves the separate lightweight player overlay. Full composition uses ordered layers.
    if(stack.layers.isNotEmpty()&&(stack.video?.settings?.blendMode!=LayerBlendMode.Normal||stack.video?.layerOpacity!=1f))
        stack.layers.map {it.clip}.filter {it.isTextLayer}else stack.adjustments.filter {it.isTextLayer}}

/** A lightweight preview can draw these over the player without decoding video frames. */
fun VideoFrameStack.textPreviewLayers():List<Clip> = adjustments.filter {it.isTextLayer}
