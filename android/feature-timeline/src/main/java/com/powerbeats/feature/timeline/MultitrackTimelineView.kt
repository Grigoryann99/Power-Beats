package com.powerbeats.feature.timeline

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*
import com.powerbeats.core.ui.components.rememberTimelineSnapping
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

private data class ClipDrag(val clip: Clip, val trackIndex: Int, val delta: Offset,
    val scrollX: Int, val scrollY: Int, val grab: Offset, val moved: Boolean = false)
private data class InlineTextDrag(val clip:Clip,val delta:Float,val scrollX:Int,val grabX:Float,val moved:Boolean=false)

@Composable
fun MultitrackTimelineView(
    project: Project, selectedClipId: String?, rippleMode: RippleMode,
    onSelectClip: (String?) -> Unit, onSeekPlayhead: (TimeRational) -> Unit,
    onTrimClipOut: (String, TimeRational) -> Unit, onTrimClipIn: (String, TimeRational) -> Unit,
    onSplitClip: (String, TimeRational) -> Unit, onRemoveClip: (String) -> Unit,
    onToggleRippleMode: () -> Unit, modifier: Modifier = Modifier,
    onToggleTrackLock: (String) -> Unit = {}, onToggleTrackMute: (String) -> Unit = {},
    onMoveClip: (String, String, TimeRational) -> Unit = { _, _, _ -> },
    onAddTrack: (TrackType) -> Unit = {}, onExtractAudio: () -> Unit = {},
    onAddAdjustment: () -> Unit = {}, onRemoveTrack: (String) -> Unit = {},
    onRenameTrack: (String, String) -> Unit = { _, _ -> }, onDuplicateTrack: (String) -> Unit = {},
    renderCacheEnabled: Boolean = false, renderCacheProgress: Float = 0f,
    renderCacheReady: Boolean = false, renderCacheActive: Boolean = false,
    compactChrome: Boolean = false, onImport: ()->Unit = {}, onDuplicate: ()->Unit = {},
    onUndo: ()->Unit = {}, onRedo: ()->Unit = {}, canUndo: Boolean = false, canRedo: Boolean = false,
    generateWaveforms: Boolean = true,showToolbar:Boolean=true,scaleOverride:Float?=null,
    onScaleChange:(Float)->Unit={},
    playhead:State<TimeRational>?=null,onScrubStart:()->Unit={},onScrubEnd:()->Unit={},onLongPressClip:(String)->Unit={},
    onClipAction:(String,String)->Unit={_,_->},onDragSelectClip:(String)->Unit={onSelectClip(it)}
) {
    val snapping by rememberTimelineSnapping()
    val snapIndex = remember(project.tracks) { TimelineSnapIndex(project) }
    var trimGuide by remember { mutableStateOf<Double?>(null) }
    var scale by rememberSaveable { mutableFloatStateOf((scaleOverride?:80f).coerceIn(8f,300f)) }
    val latestScale by rememberUpdatedState(scale)
    val commitScale by rememberUpdatedState(onScaleChange)
    var pinching by remember { mutableStateOf(false) }
    var pendingZoom by remember { mutableStateOf<TimelineViewportZoom?>(null) }
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val density = LocalDensity.current.density
    val rows=remember(project.tracks){project.timelineRows()}
    val contentHeight=28+rows.sumOf {it.height}
    var drag by remember { mutableStateOf<ClipDrag?>(null) }
    var textDrag by remember {mutableStateOf<InlineTextDrag?>(null)}
    val dragSelect by rememberUpdatedState(onDragSelectClip)
    var viewportWidth by remember { mutableStateOf(0) }
    var viewportHeight by remember { mutableStateOf(0) }
    fun changeScale(next:Float) {
        val centre=viewportWidth/2f
        pendingZoom=zoomTimelineViewport(scale,pendingZoom?.scrollPx?:horizontal.value.toDouble(),
            centre,centre,next.coerceIn(8f,300f)/scale,density).also {scale=it.scale}
        commitScale(scale)
    }
    LaunchedEffect(scaleOverride,density) {
        scaleOverride?.coerceIn(8f,300f)?.let {if(it!=scale)changeScale(it)}
    }
    val currentMove by rememberUpdatedState(onMoveClip)
    val longPress by rememberUpdatedState(onLongPressClip)
    val currentSeek by rememberUpdatedState(onSeekPlayhead)
    val head=playhead?:rememberUpdatedState(project.playheadPosition)
    val tolerance = 8.0 / scale
    fun snappedMove(clip:Clip, raw:Double):TimelineSnap {
        val parent = project.parentVideo(clip)
        return snapIndex.move(raw,clip,head.value.toSeconds(),tolerance,snapping,
            parent?.placement?.timelineIn?.toSeconds() ?: 0.0,
            parent?.let {(it.placement.timelineOut-clip.duration()).toSeconds().coerceAtLeast(it.placement.timelineIn.toSeconds())}
                ?: Double.POSITIVE_INFINITY)
    }
    fun trim(clip:Clip, raw:Double, start:Boolean) {
        val frame = 1.0/project.frameRate
        val parent=project.parentVideo(clip)
        val sourceDuration=project.assets.firstOrNull {it.id==clip.assetId}?.duration?.toSeconds()?:86400.0
        val remaining=if(start == clip.settings.reverse)sourceDuration-clip.trimRange.sourceOut.toSeconds()
            else clip.trimRange.sourceIn.toSeconds()
        val minimum=if(start)maxOf(0.0,clip.placement.timelineIn.toSeconds()-remaining/clip.speedMultiplier,
            parent?.placement?.timelineIn?.toSeconds()?:0.0) else clip.placement.timelineIn.toSeconds()+frame
        val maximum=if(start)clip.placement.timelineOut.toSeconds()-frame else minOf(
            clip.placement.timelineOut.toSeconds()+remaining/clip.speedMultiplier,
            parent?.placement?.timelineOut?.toSeconds()?:Double.POSITIVE_INFINITY)
        val snapped = snapIndex.edge(raw,clip,head.value.toSeconds(),tolerance,snapping,
            minimum=minimum, maximum=maximum.coerceAtLeast(minimum))
        trimGuide=snapped.guide
        if(start) onTrimClipIn(clip.id,clip.trimSourceAt(snapped.seconds,true))
        else onTrimClipOut(clip.id,clip.trimSourceAt(snapped.seconds,false))
    }
    val beginScrub by rememberUpdatedState(onScrubStart)
    val endScrub by rememberUpdatedState(onScrubEnd)
    val horizontalDrag by horizontal.interactionSource.collectIsDraggedAsState()
    DisposableEffect(Unit){onDispose {endScrub()}}
    val candidateTime = drag?.let {
        (it.clip.placement.timelineIn.toSeconds() + (it.delta.x + horizontal.value - it.scrollX) / (scale * density)).coerceAtLeast(0.0)
    }
    val moveSnap = drag?.let { snappedMove(it.clip,candidateTime ?: 0.0) }
    val textMoveSnap = textDrag?.let {snappedMove(it.clip,it.clip.placement.timelineIn.toSeconds()+
        (it.delta+horizontal.value-it.scrollX)/(scale*density))}
    val snapGuide = if(snapping) moveSnap?.guide ?: textMoveSnap?.guide ?: trimGuide else null
    val totalSecs = maxOf(15.0, project.duration().toSeconds() + 15.0,
        (candidateTime ?: 0.0) + (drag?.clip?.duration()?.toSeconds() ?: 0.0) + 15.0)
    LaunchedEffect(pendingZoom,viewportWidth,totalSecs,density) {
        val request=pendingZoom?:return@LaunchedEffect
        if(viewportWidth<=0)return@LaunchedEffect
        // The old scroll bounds would clamp a zoom near the end. Wait for the new layout.
        val expectedMax=((totalSecs*request.scale*density).roundToInt()-viewportWidth).coerceAtLeast(0)
        snapshotFlow {horizontal.maxValue}.first {kotlin.math.abs(it-expectedMax)<=1}
        val target=request.scrollPx.roundToInt().coerceIn(0,horizontal.maxValue)
        horizontal.scroll(MutatePriority.PreventUserInput) {scrollBy((target-horizontal.value).toFloat())}
        if(pendingZoom==request)pendingZoom=null
    }
    val selected = project.tracks.flatMap { it.clips }.firstOrNull { it.id == selectedClipId }
    val selectedVideo = project.tracks.any { it.trackType == TrackType.Video && it.clips.any { c -> c.id == selectedClipId } }
    LaunchedEffect(head,viewportWidth,density) {
        snapshotFlow {head.value}.collect {position->
        if(!pinching&&pendingZoom==null&&drag==null&&textDrag==null&&!horizontal.isScrollInProgress&&viewportWidth>0){val x=(position.toSeconds()*latestScale*density).toFloat()
            val anchor=viewportWidth*.7f
            if(x<horizontal.value+12*density||x>horizontal.value+anchor)
                horizontal.scrollTo((x-anchor).toInt().coerceAtLeast(0))}
        }
    }
    // Moving the filmstrip scrubs from the finger's initial playhead anchor. Programmatic follow never seeks.
    LaunchedEffect(horizontal,density) {
        var session=false;var startScroll=0;var startTime=0.0;var startScale=scale;var ignoreDrag=false
        try {snapshotFlow {Triple(horizontalDrag,horizontal.isScrollInProgress,horizontal.value) to (pinching||pendingZoom!=null)}.collect {(scroll,zooming)->
            val(touch,scrolling,x)=scroll
            if(zooming){ignoreDrag=true;if(session){session=false;endScrub()};return@collect}
            if(ignoreDrag){if(!touch&&!scrolling)ignoreDrag=false;return@collect}
            if(touch&&!session&&drag==null&&textDrag==null){session=true;startScroll=x;startTime=head.value.toSeconds();startScale=latestScale;beginScrub()}
            if(session){currentSeek(TimeRational.fromSeconds((startTime+(x-startScroll)/(startScale*density)).coerceAtLeast(0.0)))
                if(!touch&&!scrolling){session=false;endScrub()}}
        }} finally {if(session)endScrub()}
    }
    // Hold at an edge to scroll while keeping the grabbed point under the finger.
    LaunchedEffect(drag?.clip?.id) {
        while (drag != null) {
            val moving = drag ?: break
            if(!moving.moved){delay(16);continue}
            val x = moving.clip.placement.timelineIn.toSeconds() * scale * density - moving.scrollX + moving.grab.x + moving.delta.x
            val y = (rows.getOrNull(moving.trackIndex)?.videoTop?:28)*density - moving.scrollY + moving.grab.y + moving.delta.y
            val edge = 32f * density
            if (x < edge) horizontal.scrollBy(-12f * density)
            else if (x > viewportWidth - edge) horizontal.scrollBy(12f * density)
            if (y < edge) vertical.scrollBy(-8f * density)
            else if (y > viewportHeight - edge) vertical.scrollBy(8f * density)
            delay(16)
        }
    }

    LaunchedEffect(textDrag?.clip?.id){while(textDrag!=null){
        val moving=textDrag?:break
        if(moving.moved){val x=moving.clip.placement.timelineIn.toSeconds()*scale*density-moving.scrollX+moving.grabX+moving.delta
            val edge=32*density
            if(x<edge)horizontal.scrollBy(-12*density)else if(x>viewportWidth-edge)horizontal.scrollBy(12*density)
        }
        delay(16)
    }}
    Column(modifier.background(SlateDark)) {
        if(compactChrome&&showToolbar) Row(Modifier.fillMaxWidth().height(40.dp).background(PanelBackground).padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=onImport,modifier=Modifier.size(36.dp)) {Icon(Icons.Default.Add,"Import media",Modifier.size(20.dp),tint=AccentAmber)}
            IconButton(onClick={selectedClipId?.let {onSplitClip(it,project.playheadPosition)}},enabled=selected!=null,modifier=Modifier.size(36.dp)) {Icon(Icons.Default.ContentCut,"Split",Modifier.size(20.dp))}
            IconButton(onClick=onDuplicate,enabled=selected!=null,modifier=Modifier.size(36.dp)) {Icon(Icons.Default.ContentCopy,"Duplicate",Modifier.size(20.dp))}
            IconButton(onClick={selectedClipId?.let {onRemoveClip(it);onSelectClip(null)}},enabled=selected!=null,modifier=Modifier.size(36.dp)) {Icon(Icons.Default.DeleteOutline,"Delete",Modifier.size(20.dp))}
            Spacer(Modifier.weight(1f))
            Text(if(renderCacheEnabled) if(renderCacheReady) "Cache ready" else if(renderCacheActive) "Cache ${(renderCacheProgress*100).toInt()}%" else "Cache waiting" else "",fontSize=10.sp,color=TextSecondary)
            var menu by remember {mutableStateOf(false)}
            Box {
                IconButton(onClick={menu=true},modifier=Modifier.size(36.dp)) {Icon(Icons.Default.MoreHoriz,"Timeline tools",Modifier.size(21.dp))}
                DropdownMenu(menu,{menu=false}) {
                    DropdownMenuItem(text={Text("Undo")},enabled=canUndo,onClick={menu=false;onUndo()})
                    DropdownMenuItem(text={Text("Redo")},enabled=canRedo,onClick={menu=false;onRedo()})
                    DropdownMenuItem(text={Text("Extract audio")},enabled=selectedVideo,onClick={menu=false;onExtractAudio()})
                    DropdownMenuItem(text={Text("Add video track")},onClick={menu=false;onAddTrack(TrackType.Video)})
                    DropdownMenuItem(text={Text("Add audio track")},onClick={menu=false;onAddTrack(TrackType.Audio)})
                    DropdownMenuItem(text={Text("Add adjustment layer")},onClick={menu=false;onAddAdjustment()})
                    DropdownMenuItem(text={Text("Change ripple mode")},onClick={menu=false;onToggleRippleMode()})
                    DropdownMenuItem(text={Text("Zoom in")},onClick={menu=false;changeScale(scale*1.25f)})
                    DropdownMenuItem(text={Text("Zoom out")},onClick={menu=false;changeScale(scale*.8f)})
                }
            }
        }
        if(!compactChrome&&showToolbar) {
        Row(Modifier.fillMaxWidth().height(40.dp).background(PanelElevated).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onToggleRippleMode) {
                Text(when (rippleMode) {
                    RippleMode.Independent -> "Independent"
                    RippleMode.RippleTrack -> "Ripple track"
                    RippleMode.RippleAll -> "Ripple all"
                }, color = AccentAmber, fontSize = 11.sp)
            }
            TextButton(onClick = { onAddTrack(TrackType.Video) }, enabled = drag == null) { Text("+ Video", fontSize = 11.sp) }
            TextButton(onClick = { onAddTrack(TrackType.Audio) }, enabled = drag == null) { Text("+ Audio", fontSize = 11.sp) }
            TextButton(onClick = onAddAdjustment, enabled = drag == null) { Text("+ Adjust", fontSize = 11.sp) }
        }
        Row(Modifier.fillMaxWidth().height(40.dp).background(PanelElevated).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(if (drag == null) "Hold clip to move" else "Release to place",color = TextSecondary,fontSize = 10.sp)
                if(renderCacheEnabled) Text(
                    if(renderCacheReady) "Cache 100% · ready" else if(renderCacheActive)
                        "Cache %d%% · %.1f / %.1f s".format((renderCacheProgress*100).toInt(),project.duration().toSeconds()*renderCacheProgress,project.duration().toSeconds())
                    else "Cache waiting · 0%",
                    color=if(renderCacheReady) Color(0xFF42A5F5) else AccentAmber,fontSize=9.sp,maxLines=1)
            }
            IconButton(onClick = { selectedClipId?.let { onSplitClip(it, project.playheadPosition) } },
                enabled = selectedClipId != null, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.ContentCut, "Split Clip", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onExtractAudio, enabled = selectedVideo && selected != null,
                modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.AudioFile, "Extract audio", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { selectedClipId?.let { onRemoveClip(it); onSelectClip(null) } },
                enabled = selectedClipId != null, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Delete, "Delete Clip", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { changeScale(scale*0.8f) },
                enabled = drag == null, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.ZoomOut, "Zoom Out", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = { changeScale(scale*1.25f) },
                enabled = drag == null, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.ZoomIn, "Zoom In", modifier = Modifier.size(18.dp))
            }
        }
        }
        Box(Modifier.fillMaxWidth().weight(1f).onSizeChanged { viewportHeight = it.height }.verticalScroll(vertical,enabled=!pinching)) {
            Row(Modifier.fillMaxWidth().height(contentHeight.dp)) {
                Column(Modifier.width(if(compactChrome) 74.dp else 132.dp).fillMaxHeight().background(PanelBackground)) {
                    Spacer(Modifier.height(28.dp))
                    rows.forEach {row->val track=row.track
                        TrackHeader(track, { onToggleTrackLock(track.id) }, { onToggleTrackMute(track.id) }, {},
                            Modifier.height(row.height.dp).fillMaxWidth(),
                            onRename = { onRenameTrack(track.id,it) },onDuplicate = { onDuplicateTrack(track.id) },onDelete = { onRemoveTrack(track.id) },compact=compactChrome)
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().onSizeChanged { viewportWidth = it.width }
                    .pointerInput(density) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                            var claimed=false
                            var previousIds=emptyList<androidx.compose.ui.input.pointer.PointerId>()
                            var previousSpan=0f;var previousFocus=0f
                            var zoom=TimelineViewportZoom(scale,pendingZoom?.scrollPx?:horizontal.value.toDouble())
                            try {
                                do {
                                    val event=awaitPointerEvent(PointerEventPass.Initial)
                                    val fingers=event.changes.filter {it.pressed}
                                    if(fingers.size>=2) {
                                        if(!claimed) {
                                            claimed=true;pinching=true
                                            drag=null;textDrag=null;trimGuide=null
                                            zoom=TimelineViewportZoom(scale,pendingZoom?.scrollPx?:horizontal.value.toDouble())
                                        }
                                        val pair=fingers.take(2)
                                        val ids=pair.map {it.id}
                                        val focus=(pair[0].position.x+pair[1].position.x)/2f
                                        val span=(pair[0].position-pair[1].position).getDistance()
                                        if(ids==previousIds&&previousSpan>1f&&span>1f) {
                                            zoom=zoomTimelineViewport(zoom.scale,zoom.scrollPx,previousFocus,focus,span/previousSpan,density)
                                            scale=zoom.scale;pendingZoom=zoom
                                        }
                                        previousIds=ids;previousSpan=span;previousFocus=focus
                                    } else previousIds=emptyList()
                                    // Claim in Initial, before clip/trim/playhead handlers. Keep claiming
                                    // until every finger lifts so a pinch cannot turn into an edit or seek.
                                    if(claimed)event.changes.forEach {it.consume()}
                                } while(event.changes.any {it.pressed})
                            } finally {
                                if(claimed){pinching=false;commitScale(scale)}
                            }
                        }
                    }
                    .horizontalScroll(horizontal,enabled=!pinching)) {
                    Box(Modifier.width((totalSecs * scale).dp).fillMaxHeight()) {
                        Column {
                            TimelineRuler(totalSecs, scale, onSeekPlayhead,{beginScrub()},{endScrub()},horizontal,{viewportWidth})
                            rows.forEach {row->val track=row.track
                                Box(Modifier.fillMaxWidth().height(row.height.dp)
                                    .background(if (track.trackType == TrackType.Video) Color(0xFF13161C) else Color(0xFF111419))
                                    .border(0.5.dp, PanelBorder))
                            }
                        }
                        if(renderCacheEnabled && project.duration()>TimeRational.ZERO) {
                            Box(Modifier.offset(y=24.dp).width((project.duration().toSeconds()*scale).dp).height(4.dp)
                                .background(Color(0xFF5F232C)).zIndex(3f)
                                .progressSemantics(renderCacheProgress.coerceIn(0f,1f))
                                .semantics{contentDescription="Render cache progress"}) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(renderCacheProgress.coerceIn(0f,1f))
                                    .background(if(renderCacheReady) Color(0xFF2196F3) else AccentAmber))
                            }
                        }
                        rows.forEachIndexed { trackIndex,row ->val track=row.track
                            row.texts.forEach {(text,lane)->
                                val moving=textDrag?.takeIf {it.clip.id==text.id}
                                val shown=if(moving!=null)project.positionAttachedText(text,TimeRational.fromSeconds(textMoveSnap?.seconds?:text.placement.timelineIn.toSeconds()))else text
                                val locked=track.isLocked||project.tracks.any {it.isLocked&&it.clips.any {c->c.id==text.id||c.id==text.parentClipId}}
                                ClipItem(text,TrackType.Text,selectedClipId==text.id,scale,locked,null,false,
                                    {action->onClipAction(text.id,action)},{onSelectClip(text.id)},
                                    {base,edge->trim(base,edge,false)},
                                    {base,edge->trim(base,edge,true)},
                                    {point->dragSelect(text.id);textDrag=InlineTextDrag(text,0f,horizontal.value,point.x)},
                                    {delta->textDrag=textDrag?.let {it.copy(delta=it.delta+delta.x,moved=it.moved||kotlin.math.abs(it.delta+delta.x)>8*density)}},
                                    {val held=textDrag;if(held!=null){
                                        if(held.moved){
                                            val at=TimeRational.fromSeconds(snappedMove(held.clip,held.clip.placement.timelineIn.toSeconds()+(held.delta+horizontal.value-held.scrollX)/(scale*density)).seconds)
                                            currentMove(text.id,text.placement.trackId,project.positionAttachedText(held.clip,at).placement.timelineIn)
                                        }else longPress(text.id)
                                    };textDrag=null}, {textDrag=null},
                                    Modifier.offset(x=(shown.placement.timelineIn.toSeconds()*scale).dp,y=(row.top+lane*64).dp)
                                        .width((text.duration().toSeconds()*scale).dp.coerceAtLeast(24.dp)).height(64.dp).padding(vertical=4.dp).zIndex(if(moving!=null)10f else 1f),
                                    onTrimSelect={dragSelect(text.id)},onTrimEnd={trimGuide=null})
                            }
                            track.clips.forEach { clip ->
                                val moving = drag?.takeIf { it.clip.id == clip.id }
                                val offsetX = (if(moving!=null)moveSnap?.seconds?:clip.placement.timelineIn.toSeconds()
                                    else clip.placement.timelineIn.toSeconds()) * scale
                                val offsetY = row.videoTop.toFloat() +
                                    (if (moving != null) (moving.delta.y + vertical.value - moving.scrollY) / density else 0f)
                                ClipItem(clip, track.trackType, selectedClipId == clip.id, scale, track.isLocked,
                                    project.assets.firstOrNull {it.id==clip.assetId},
                                    generateWaveforms,
                                    {action->onClipAction(clip.id,action)},
                                    { onSelectClip(clip.id) },
                                    {base,edge->trim(base,edge,false)},
                                    {base,edge->trim(base,edge,true)},
                                    { point -> if (!track.isLocked) {
                                        onSelectClip(clip.id)
                                        drag = ClipDrag(clip, trackIndex, Offset.Zero, horizontal.value, vertical.value, point)
                                    } },
                                    { delta -> drag = drag?.let { it.copy(delta = it.delta + delta, moved=it.moved||(it.delta+delta).getDistance()>8f*density) } },
                                    {
                                        val movingClip = drag
                                        if (movingClip != null && !movingClip.moved) longPress(movingClip.clip.id)
                                        else if (movingClip != null) {
                                            val centre=(rows.getOrNull(movingClip.trackIndex)?.videoTop?:28)*density+32*density+
                                                movingClip.delta.y+vertical.value-movingClip.scrollY
                                            val sourceType=rows.getOrNull(movingClip.trackIndex)?.track?.trackType
                                            val target=rows.filter {it.track.trackType==sourceType}.minByOrNull {kotlin.math.abs((it.videoTop+32)*density-centre)}?:row
                                            val time = movingClip.clip.placement.timelineIn.toSeconds() +
                                                (movingClip.delta.x + horizontal.value - movingClip.scrollX) / (scale * density)
                                            currentMove(movingClip.clip.id, target.track.id, TimeRational.fromSeconds(snappedMove(movingClip.clip,time).seconds))
                                        }
                                        drag = null
                                    }, { drag = null },
                                    Modifier.offset(x = offsetX.coerceAtLeast(0.0).dp, y = offsetY.dp)
                                        .width((clip.duration().toSeconds() * scale).dp.coerceAtLeast(24.dp))
                                        .height(64.dp).padding(vertical = 4.dp).zIndex(if (moving != null) 10f else 1f),onTrimEnd={trimGuide=null})
                                if(clip.beatAnalysis!=null)BeatMarks(clip,scale,horizontal,viewportWidth,
                                    Modifier.offset(x=offsetX.coerceAtLeast(0.0).dp,y=offsetY.dp)
                                        .width((clip.duration().toSeconds()*scale).dp.coerceAtLeast(24.dp)).height(64.dp)
                                        .zIndex(if(moving!=null)11f else 1.5f))
                            }
                        }
                        snapGuide?.let {guide->Box(Modifier.offset(x=(guide*scale).dp).width(1.dp).fillMaxHeight()
                            .background(AccentAmber).zIndex(12f).semantics {contentDescription="Snapping guide"})}
                        Box(Modifier.offset {IntOffset((head.value.toSeconds()*scale*density).roundToInt(),0)}
                            .width(2.dp).fillMaxHeight().background(BrandCyan).zIndex(2f))
                        Box(Modifier.offset {IntOffset((head.value.toSeconds()*scale*density).roundToInt(),0)}.width(9.dp).height(7.dp).background(BrandCyan).zIndex(3f))
                        Box(Modifier.offset {IntOffset((head.value.toSeconds()*scale*density-12*density).roundToInt(),0)}.width(24.dp).fillMaxHeight().zIndex(4f)
                            .semantics {contentDescription="Drag playhead"}
                            .pointerInput(scale,density){var seconds=0.0
                                detectHorizontalDragGestures(onDragStart={seconds=head.value.toSeconds();beginScrub()},onDragEnd={endScrub()},onDragCancel={endScrub()}) {change,delta->
                                    change.consume();seconds=(seconds+delta/(scale*density)).coerceAtLeast(0.0);currentSeek(TimeRational.fromSeconds(seconds))
                                }
                            })
                    }
                }
            }
        }
    }
}

@Composable
private fun BeatMarks(clip:Clip,scale:Float,scroll:ScrollState,viewport:Int,modifier:Modifier) {
    val beats=remember(clip.beatAnalysis,clip.trimRange,clip.speedMultiplier,clip.settings.reverse,clip.placement){
        clip.beatTimelineSeconds().map {it-clip.placement.timelineIn.toSeconds()}
    }
    Canvas(modifier.semantics {contentDescription="${beats.size} detected beat marks"}) {
        val pixelsPerSecond=scale*density
        val start=clip.placement.timelineIn.toSeconds()*pixelsPerSecond
        val from=((scroll.value-start-8*density)/pixelsPerSecond).coerceAtLeast(0.0)
        val to=(scroll.value+viewport-start+8*density)/pixelsPerSecond
        var first=beats.binarySearch(from);if(first<0)first=-first-1
        var lastX=Float.NEGATIVE_INFINITY
        for(i in first until beats.size) {
            val time=beats[i];if(time>to)break
            val x=(time*pixelsPerSecond).toFloat()
            if(x-lastX<3.dp.toPx())continue
            drawLine(BrandCyan,Offset(x,6.dp.toPx()),Offset(x,17.dp.toPx()),1.5.dp.toPx())
            drawCircle(BrandCyan,2.dp.toPx(),Offset(x,7.dp.toPx()))
            lastX=x
        }
    }
}

@Composable
private fun TimelineRuler(duration: Double, scale: Float, onSeek: (TimeRational) -> Unit,onBegin:()->Unit,onEnd:()->Unit,scroll:ScrollState,viewport:()->Int) {
    val density = LocalDensity.current.density
    val seek by rememberUpdatedState(onSeek)
    val begin by rememberUpdatedState(onBegin);val end by rememberUpdatedState(onEnd)
    val paint = remember(density) { android.graphics.Paint().apply {
        color = android.graphics.Color.LTGRAY; textSize = 10f * density; isAntiAlias = true
    } }
    Canvas(Modifier.fillMaxWidth().height(28.dp).background(PanelElevated)
        .pointerInput(scale, density) { detectTapGestures {begin();seek(TimeRational.fromSeconds((it.x / (scale * density)).toDouble()));end()} }
        .pointerInput(scale, density) { detectHorizontalDragGestures(onDragStart={begin()},onDragEnd={end()},onDragCancel={end()}) { change, _ ->
            change.consume(); seek(TimeRational.fromSeconds((change.position.x / (scale * density)).toDouble()))
        } }) {
        val step = if (scale < 20f) 5 else 1
        val first=((scroll.value/(scale*density)).toInt()/step*step-step).coerceAtLeast(0)
        val last=minOf(duration.toInt(),((scroll.value+viewport())/(scale*density)).toInt()+step)
        for (sec in first..last step step) {
            val x = sec * scale * density
            drawContext.canvas.nativeCanvas.drawText("${sec}s", x + 3.dp.toPx(), 10.dp.toPx(), paint)
            drawLine(PanelBorder, Offset(x, size.height * 0.5f), Offset(x, size.height), 1.dp.toPx())
        }
    }
}

@Composable
private fun ClipItem(clip: Clip, type: TrackType, selected: Boolean, scale: Float, locked: Boolean,
    asset: MediaAsset?,
    generateWaveforms: Boolean,
    onAction: (String) -> Unit,
    onSelect: () -> Unit, onTrimOut: (Clip,Double) -> Unit, onTrimIn: (Clip,Double) -> Unit,
    onDragStart: (Offset) -> Unit, onDrag: (Offset) -> Unit, onDragEnd: () -> Unit,
    onDragCancel: () -> Unit, modifier: Modifier,onTrimSelect:()->Unit=onSelect,onTrimEnd:()->Unit={}) {
    val isSubtitle = clip.captionBatchId != null
    val color = if (isSubtitle) Color(0xFF00BCD4) else when(type){TrackType.Text->Color(0xFF9D64FF);TrackType.Adjustment->Color(0xFFFFA64D);TrackType.Video->VideoTrackColor;else->AudioTrackColor}
    val density = LocalDensity.current.density
    val select by rememberUpdatedState(onSelect)
    val selectForTrim by rememberUpdatedState(onTrimSelect)
    var menuOpen by remember(clip.id) {mutableStateOf(false)}
    LaunchedEffect(selected){if(!selected)menuOpen=false}
    val trimIn by rememberUpdatedState(onTrimIn)
    val trimOut by rememberUpdatedState(onTrimOut)
    val currentClip by rememberUpdatedState(clip)
    val finishTrim by rememberUpdatedState(onTrimEnd)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)
    Box(modifier.clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.35f))
        .border(if (selected) 2.dp else 1.dp, if (selected) AccentAmber else color, RoundedCornerShape(4.dp))
        .clickable { select();menuOpen=type!=TrackType.Text }
        .pointerInput(clip.id, locked) {
            if (!locked) detectDragGesturesAfterLongPress(
                onDragStart = { menuOpen=false;start(it) }, onDragEnd = { end() }, onDragCancel = { cancel() }
            ) { change, delta -> change.consume(); move(delta) }
        }) {
        if(menuOpen)ClipQuickMenu(locked,onDismiss={menuOpen=false},onAction=onAction)
        ClipMediaVisual(asset,clip,type,Modifier.fillMaxSize(),generateWaveforms)
        val displayName = if(isSubtitle) "CC · ${clip.name}" else clip.name
        Text(displayName, color = TextPrimary, fontSize = if(type==TrackType.Text)12.sp else 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(if(type==TrackType.Text)Alignment.CenterStart else Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 3.dp).background(if(type==TrackType.Text)Color.Transparent else SlateDark.copy(alpha=.65f)))
        Box(Modifier.align(Alignment.CenterStart).width(10.dp).fillMaxHeight().background(if(selected) AccentAmber.copy(alpha=.45f) else Color.Transparent)
            .pointerInput(scale, density, locked) {
                var base=currentClip;var seconds=0.0
                if (!locked) detectHorizontalDragGestures(onDragStart = { base=currentClip;seconds=base.placement.timelineIn.toSeconds();selectForTrim() },onDragEnd={finishTrim()},onDragCancel={finishTrim()}) { change, amount ->
                    change.consume();seconds+=amount/(scale*density);trimIn(base,seconds)
                }
            })
        Box(Modifier.align(Alignment.CenterEnd).width(10.dp).fillMaxHeight().background(if(selected) AccentAmber.copy(alpha=.45f) else Color.Transparent)
            .pointerInput(scale, density, locked) {
                var base=currentClip;var seconds=0.0
                if (!locked) detectHorizontalDragGestures(onDragStart = { base=currentClip;seconds=base.placement.timelineOut.toSeconds();selectForTrim() },onDragEnd={finishTrim()},onDragCancel={finishTrim()}) { change, amount ->
                    change.consume();seconds+=amount/(scale*density);trimOut(base,seconds)
                }
            })
    }
}
