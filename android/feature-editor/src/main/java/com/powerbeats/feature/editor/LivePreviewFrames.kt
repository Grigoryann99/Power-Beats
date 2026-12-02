package com.powerbeats.feature.editor

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powerbeats.core.jni.Project
import com.powerbeats.core.jni.TimeRational
import com.powerbeats.core.media.FrameBitmapPool
import com.powerbeats.core.media.ProjectFrameRenderer
import com.powerbeats.core.media.thermalStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate

internal data class LivePreviewFrames(val after: Bitmap?=null,val before:Bitmap?=null,val updating:Boolean=false,val error:String?=null)
private data class PreviewRequest(val project:Project,val time:TimeRational,val before:Project?)

@Composable
internal fun rememberLivePreviewFrames(project:Project,time:TimeRational,before:Project?=null,initial:Bitmap?=null,enabled:Boolean=true):State<LivePreviewFrames> {
    return rememberLivePreviewFrames(project,rememberUpdatedState(time),before,initial,enabled)
}

@Composable
internal fun rememberLivePreviewFrames(project:Project,time:State<TimeRational>,before:Project?=null,initial:Bitmap?=null,enabled:Boolean=true):State<LivePreviewFrames> {
    val context=LocalContext.current
    val latestProject by rememberUpdatedState(project)
    val timeSource by rememberUpdatedState(time)
    val latestBefore by rememberUpdatedState(before)
    val latestEnabled by rememberUpdatedState(enabled)
    val thermal by remember(context) {thermalStatus(context)}.collectAsStateWithLifecycle(0)
    val latestThermal by rememberUpdatedState(thermal)
    val result=remember(project.id) {mutableStateOf(LivePreviewFrames(after=initial))}
    // Visual settings are request data, not lifecycle keys. A drag never reopens the decoder or scans the file.
    LaunchedEffect(project.id,project.width,project.height) {
        val scale=640f/maxOf(project.width,project.height)
        val width=(project.width*scale).toInt().coerceAtLeast(2)
        val height=(project.height*scale).toInt().coerceAtLeast(2)
        withContext(Dispatchers.IO) {
            ProjectFrameRenderer(context,project,width,height,allowProxies=true).use {renderer->
                var previous:PreviewRequest?=null
                var unsupportedProject:Project?=null
                var finished=0L
                snapshotFlow {if(latestEnabled)PreviewRequest(latestProject,timeSource.value,latestBefore)else null}.conflate().collect {
                    if(!latestEnabled)return@collect
                    val wait=interactivePreviewIntervalMs(latestThermal)-(SystemClock.elapsedRealtime()-finished)
                    if(wait>0) delay(wait)
                    if(!latestEnabled)return@collect
                    // Consume the newest value after waiting; do not render each intermediate slider position.
                    val request=PreviewRequest(latestProject,timeSource.value,latestBefore)
                    if(request.project==unsupportedProject) return@collect
                    if(request==previous) return@collect
                    withContext(Dispatchers.Main) {result.value=result.value.copy(updating=true,error=null)}
                    try {
                        renderer.updateProject(request.project)
                        val after=renderer.render(request.time,fastPreview=true)
                        val stableAfter=try {after.copy(Bitmap.Config.ARGB_8888,false)} finally {FrameBitmapPool.release(after)}
                        val stableBefore=request.before?.let {baseline->
                            // Same source cache and timestamp: comparison adds grading, not another decoder.
                            renderer.updateProject(baseline)
                            val raw=renderer.render(request.time,fastPreview=true)
                            try {raw.copy(Bitmap.Config.ARGB_8888,false)} finally {FrameBitmapPool.release(raw)}
                        }
                        withContext(Dispatchers.Main) {result.value=LivePreviewFrames(stableAfter,stableBefore)}
                        previous=request
                    } catch(cancelled:CancellationException) {throw cancelled}
                    catch(error:Exception) {
                        if(error is IllegalArgumentException) unsupportedProject=request.project
                        withContext(Dispatchers.Main) {result.value=result.value.copy(updating=false,error=error.message?:"Unable to read this frame")}
                    }
                    finally {finished=SystemClock.elapsedRealtime()}
                }
            }
        }
    }
    return result
}

