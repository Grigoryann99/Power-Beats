package com.powerbeats.feature.editor

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.google.gson.Gson
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.CacheActivity
import com.powerbeats.core.media.ExportState
import com.powerbeats.core.media.TextOverlayRenderer
import com.powerbeats.core.ui.components.*
import com.powerbeats.core.ui.theme.*
import com.powerbeats.feature.export.ExportSettingsPanel
import com.powerbeats.feature.timeline.MultitrackTimelineView
import kotlinx.coroutines.delay

private val settingsSaver=Saver<ClipSettings,String>(save={Gson().toJson(it)},restore={Gson().fromJson(it,ClipSettings::class.java)})
private val colorSaver=Saver<ColorGrade,String>(save={Gson().toJson(it)},restore={Gson().fromJson(it,ColorGrade::class.java)})

@Composable
internal fun CurtainDivider(
    onDrag:(Float)->Unit,
    onReset:()->Unit={},
    modifier:Modifier=Modifier
) {
    var isDragging by remember {mutableStateOf(false)}
    val density=LocalDensity.current
    Box(
        modifier=modifier
            .fillMaxWidth()
            .height(18.dp)
            .pointerInput(density) {
                detectDragGestures(
                    onDragStart={isDragging=true},
                    onDragEnd={isDragging=false},
                    onDragCancel={isDragging=false}
                ) {change,dragAmount->
                    change.consume()
                    val deltaDp=with(density) {dragAmount.y.toDp().value}
                    onDrag(deltaDp)
                }
            },
        contentAlignment=Alignment.Center
    ) {
        Box(
            modifier=Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0xFF22242F))
        )
        Box(
            modifier=Modifier
                .width(44.dp)
                .height(18.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap={onReset()})
                },
            contentAlignment=Alignment.Center
        ) {
            Box(
                modifier=Modifier
                    .width(38.dp)
                    .height(4.5.dp)
                    .clip(RoundedCornerShape(2.5.dp))
                    .background(if(isDragging) AccentAmber else Color(0xFF6B7082).copy(alpha=0.85f))
            )
        }
    }
}

@Composable
fun EditorScreen(viewModel:EditorViewModel,modifier:Modifier=Modifier) {
    val fontContext=LocalContext.current
    val project by viewModel.workspaceProject.collectAsStateWithLifecycle()
    val playhead=viewModel.playhead.collectAsStateWithLifecycle()
    val softwarePreviewNeeded by viewModel.softwarePreviewNeeded.collectAsStateWithLifecycle()
    val blendPreviewNeeded by viewModel.blendPreviewNeeded.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedClipId.collectAsStateWithLifecycle()
    val active by viewModel.activePanel.collectAsStateWithLifecycle()
    val saveStatus by viewModel.saveStatus.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val playing by viewModel.isPlaying.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.canRedo.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val previewFrame by viewModel.previewFrame.collectAsStateWithLifecycle()
    val cached by viewModel.mediaPipeline.usingRenderCache.collectAsStateWithLifecycle()
    val cache by viewModel.renderCacheProgress.collectAsStateWithLifecycle()
    val cacheActivity by viewModel.cacheActivity.collectAsStateWithLifecycle()
    val beatScan by viewModel.beatScan.collectAsStateWithLifecycle()
    val captionGeneration by viewModel.captionGeneration.collectAsStateWithLifecycle()
    val selected=project.tracks.flatMap {it.clips}.firstOrNull {it.id==selectedId}
    val track=project.tracks.firstOrNull {t->t.clips.any {it.id==selectedId}}
    var section by rememberSaveable {mutableStateOf(runCatching {StudioSection.valueOf(viewModel.requestedWorkspaceSection)}.getOrDefault(StudioSection.Edit))}
    var fullscreen by rememberSaveable {mutableStateOf(false)}
    var inspectorOpen by rememberSaveable {mutableStateOf(section!=StudioSection.Edit)}
    var showComparison by rememberSaveable {mutableStateOf(false)}
    var requestedTool by rememberSaveable {mutableStateOf("Transform")}
    var timelineOptions by remember {mutableStateOf(false)}
    var timelineZoom by rememberSaveable {mutableFloatStateOf(32f)}
    var userPreviewHeightOffset by rememberSaveable {mutableFloatStateOf(0f)}
    var importOptions by remember(project.id) {mutableStateOf(project.assets.isEmpty()&&project.duration()<=TimeRational.ZERO)}
    var addText by remember {mutableStateOf(false)}
    var autoCaptions by rememberSaveable(project.id) {mutableStateOf(false)}
    var subtitleListOpen by rememberSaveable(project.id) {mutableStateOf(false)}
    var captionSample by remember {mutableStateOf(CaptionStyle.Clean.settings("Make every word count"))}
    var monitorVolume by rememberSaveable {mutableFloatStateOf(1f)}
    var loop by rememberSaveable {mutableStateOf(false)}
    val settings=rememberSaveable(selected?.id,selected?.settings,stateSaver=settingsSaver) {mutableStateOf(selected?.settings?:ClipSettings())}
    val color=rememberSaveable(selected?.id,selected?.color,stateSaver=colorSaver) {mutableStateOf(selected?.color?:ColorGrade())}
    val speed=rememberSaveable(selected?.id,selected?.speedMultiplier) {mutableStateOf(selected?.speedMultiplier?:1.0)}
    val volume=rememberSaveable(selected?.id,selected?.volume) {mutableStateOf(selected?.volume?:1f)}
    var previewTouchActive by remember(selectedId) {mutableStateOf(false)}
    var gestureBase by remember(selectedId) {mutableStateOf<ClipSettings?>(null)}
    val dirty=selected!=null&&(settings.value!=selected.settings||color.value!=selected.color||speed.value!=selected.speedMultiplier||volume.value!=selected.volume)
    val rendering=exportState is ExportState.Progress||exportState is ExportState.Saving
    fun commit():Boolean {
        val clip=selected?:return true
        if(!dirty) return true
        return viewModel.configureClip(clip.id,settings.value,speed.value,volume.value,color.value,pausePlayback=false)
    }
    fun restoreFromEngine() {
        viewModel.projectState.value.tracks.flatMap {it.clips}.firstOrNull {it.id==selectedId}?.let {
            settings.value=it.settings;color.value=it.color;speed.value=it.speedMultiplier;volume.value=it.volume
        }
    }
    fun undoLiveEdit() {if(commit()) {viewModel.undo();restoreFromEngine()}}
    fun redoLiveEdit() {if(dirty) commit() else {viewModel.redo();restoreFromEngine()}}
    fun selectSection(next:StudioSection) {
        if(rendering) return
        if(next==StudioSection.Projects) {if(commit()) viewModel.saveAndClose();return}
        if(next==StudioSection.Export) {if(!commit()) return;viewModel.setActivePanel(ActivePanel.Export)}
        else if(active==ActivePanel.Export) viewModel.closePanel()
        val sameSection=next==section
        section=next
        inspectorOpen=if(next==StudioSection.Edit&&sameSection) !inspectorOpen else true
    }
    LaunchedEffect(selected?.id,settings.value,color.value,speed.value,volume.value,previewTouchActive) {
        if(dirty&&!previewTouchActive) {delay(180);commit()}
    }
    DisposableEffect(dirty,previewTouchActive) {viewModel.setInteractiveEditing(dirty||previewTouchActive);onDispose {viewModel.setInteractiveEditing(false)}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {it?.let(viewModel::onImportVideo)}
    val audioPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {it?.let(viewModel::onImportAudio)}
    var exportName by remember {mutableStateOf("PowerBeats")}
    val exportPicker=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4"),viewModel::exportTo)
    val lifecycle=LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        viewModel.setUiForeground(lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        val observer=LifecycleEventObserver {_,event->
            if(event==Lifecycle.Event.ON_START) viewModel.setUiForeground(true)
            if(event==Lifecycle.Event.ON_STOP) {viewModel.pause();viewModel.setUiForeground(false)}
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {lifecycle.lifecycle.removeObserver(observer);viewModel.setUiForeground(false)}
    }
    BackHandler(!previewTouchActive && (dirty||fullscreen||inspectorOpen||section!=StudioSection.Edit||active!=ActivePanel.None)) {
        if(previewTouchActive) return@BackHandler
        if(fullscreen) fullscreen=false else if(inspectorOpen&&!rendering){if(commit()){inspectorOpen=false;section=StudioSection.Edit;viewModel.closePanel()}} else if(!rendering) {
            if(section==StudioSection.Edit&&active==ActivePanel.None) {if(commit()) viewModel.saveAndClose()}
            else {section=StudioSection.Edit;viewModel.closePanel()}
        }
    }
    LaunchedEffect(active) {if(active==ActivePanel.Export) section=StudioSection.Export}
    LaunchedEffect(project.id) {
        if(project.canvasAspect==null)viewModel.setAspectRatio("9:16")
        viewModel.requestedWorkspaceSection="Edit"
        if(section==StudioSection.Export) viewModel.setActivePanel(ActivePanel.Export)
        if(selectedId==null) project.tracks.flatMap {it.clips}.firstOrNull()?.let {viewModel.selectClip(it.id)}
    }
    LaunchedEffect(playing,loop,project.duration()) {
        if(loop&&!playing&&project.duration()>TimeRational.ZERO&&playhead.value>=project.duration()) {viewModel.seekPlayhead(TimeRational.ZERO);viewModel.togglePlayPause()}
    }
    if(active==ActivePanel.AiStudio&&selected!=null) {AiStudioDialog(selected,viewModel,viewModel::closePanel);return}
    val cropEditing=section==StudioSection.Edit&&inspectorOpen&&requestedTool=="Crop"&&track?.trackType==TrackType.Video
    val normalized=remember(project.tracks,project.assets,project.width,project.height,project.frameRate) {project.copy(playheadPosition=TimeRational.ZERO,modifiedAt=0)}
    val draftProject=remember(normalized,settings.value,color.value,speed.value,volume.value,selectedId) {
        normalized.copy(tracks=normalized.tracks.map {t->t.copy(clips=t.clips.map {if(it.id==selectedId) it.copy(settings=settings.value,color=color.value,speedMultiplier=speed.value,volume=volume.value) else it})})
    }
    val colorBeforeProject=remember(normalized,selectedId) {
        normalized.copy(tracks=normalized.tracks.map {t->t.copy(clips=t.clips.map {
            if(it.id==selectedId) it.copy(color=ColorGrade(),settings=it.settings.copy(curves=ColorCurves(),colorAdjustments=ColorAdjustments(),filter=VideoFilter.None,aiSmartMask=it.settings.aiSmartMask.copy(enabled=false))) else it
        })})
    }

    val spatialStack=draftProject.videoStackAt(playhead.value)
    val hasMultipleVideoTracks=draftProject.overlappingVideoClipsAt(playhead.value)>1
    val calculatedNeedsDraft=!playing&&(hasMultipleVideoTracks||cropEditing||(!cached&&draftProject.requiresSoftwarePreviewAt(playhead.value))||
        (dirty&&(draftProject.requiresSoftwarePreviewAt(playhead.value)||(cached&&selected?.isTextLayer==true)))||(section==StudioSection.Color&&showComparison))
    var lockedNeedsDraft by remember {mutableStateOf<Boolean?>(null)}
    LaunchedEffect(previewTouchActive) {if(!previewTouchActive) lockedNeedsDraft=null}
    val needsDraft=if(previewTouchActive&&lockedNeedsDraft!=null) lockedNeedsDraft!! else calculatedNeedsDraft


    DisposableEffect(needsDraft) {viewModel.setWorkspacePreviewOwned(needsDraft);onDispose {viewModel.setWorkspacePreviewOwned(false)}}
    LaunchedEffect(selectedId,color.value) {viewModel.mediaPipeline.setPreviewGrade(selectedId,color.value)}
    // Crop uses a full-source reference. Only this preview is neutralized; stored/exported transforms stay intact.

    val canMoveWholePreview=!hasMultipleVideoTracks&&spatialStack.layers.size==1&&spatialStack.video?.layerOpacity==1f&&spatialStack.video?.settings?.blendMode==LayerBlendMode.Normal
    val directSpatialPreview=!playing&&section==StudioSection.Edit&&!cropEditing&&selected!=null&&
        canMoveWholePreview&&spatialStack.video?.id==selected.id&&
        !settings.value.aiSubjectMask.enabled&&!settings.value.aiSmartMask.enabled&&settings.value.text.isBlank()
    val monitorProject=remember(draftProject,cropEditing,selectedId,directSpatialPreview) {
        if(!cropEditing&&!directSpatialPreview)draftProject else draftProject.copy(tracks=draftProject.tracks.map {t->t.copy(clips=t.clips.map {c->
            if(c.id!=selectedId)c else c.copy(settings=c.settings.copy(positionX=0f,positionY=0f,zoom=1f,rotation=0f,
                cropLeft=if(cropEditing)0f else c.settings.cropLeft,cropRight=if(cropEditing)0f else c.settings.cropRight,
                cropTop=if(cropEditing)0f else c.settings.cropTop,cropBottom=if(cropEditing)0f else c.settings.cropBottom,
                animation=c.settings.animation.filterNot {it.property in setOf(AnimatedProperty.PositionX,AnimatedProperty.PositionY,AnimatedProperty.Zoom,AnimatedProperty.Rotation)}))
        })})
    }
    val liveFrames=if(needsDraft) rememberLivePreviewFrames(monitorProject,playhead,
        before=colorBeforeProject.takeIf {section==StudioSection.Color&&showComparison},initial=previewFrame,enabled=directSpatialPreview||!previewTouchActive||cropEditing||!canMoveWholePreview) else null
    val fingerprint=remember(normalized) {normalized.renderFingerprint()}
    val matching=cache.fingerprint==fingerprint
    BoxWithConstraints(modifier.fillMaxSize().background(SlateDark).safeDrawingPadding()) {
        val totalHeightDp=maxHeight.value
        val totalWidthDp=maxWidth.value
        val wide=totalWidthDp>totalHeightDp
        val preview:@Composable (Modifier)->Unit={previewModifier->
            val frames=liveFrames?.value
            StudioPreviewMonitor(viewModel,draftProject,if(needsDraft) frames?.after else previewFrame,
                bitmapMode=needsDraft||(playing&&!cached&&blendPreviewNeeded),
                previewError=frames?.error,
                original=frames?.before,compare=section==StudioSection.Color&&showComparison,playing=playing,fullscreen=fullscreen&&section!=StudioSection.Export,
                cacheText=if(matching&&cache.ready) "Cache Ready" else if(matching&&cache.active) "Cache ${(cache.fraction*100).toInt()}%" else if(project.smartRenderCache) "Cache Waiting" else "Cache Off",
                cacheReady=matching&&cache.ready,onCache={viewModel.setActivePanel(ActivePanel.PlaybackTools)},
                volume=monitorVolume,onVolume={monitorVolume=it;viewModel.mediaPipeline.setMonitorVolume(it)},
                onFullscreen={fullscreen=!fullscreen},onImport={importOptions=true},modifier=previewModifier,playhead=playhead,
                onUndo=::undoLiveEdit,onRedo=::redoLiveEdit,canUndo=(canUndo||dirty)&&!rendering,canRedo=canRedo&&!dirty&&!rendering,exportPreview=section==StudioSection.Export,playbackEnabled=!rendering,
                gestureBase=if(directSpatialPreview&&needsDraft)ClipSettings() else gestureBase.takeIf {needsDraft&&previewTouchActive&&!cropEditing&&canMoveWholePreview},
                gestureSettings=settings.value,gestureTime={selected?.let {(playhead.value-it.placement.timelineIn).toSeconds()}?:0.0},
                cached=cached,selectedClip=selected,proxyActivity=cacheActivity,
                touchOverlay={
                    if(autoCaptions)Canvas(Modifier.fillMaxSize()) {
                        TextOverlayRenderer.draw(fontContext,drawContext.canvas.nativeCanvas,size.width.toInt(),size.height.toInt(),captionSample,0.0)
                    }
                    if(!autoCaptions&&!playing&&!fullscreen&&selected?.isTextLayer==true&&selected.contains(playhead.value)&&track?.isLocked==false)
                        TextLayerTouchOverlay(selected,settings,{(playhead.value-selected.placement.timelineIn).toSeconds()},
                            onTouchActive={if(it&&lockedNeedsDraft==null)lockedNeedsDraft=calculatedNeedsDraft;previewTouchActive=it},
                            onApplyToAllSubtitles={if(selected.captionBatchId!=null)viewModel.applySubtitleStyleToAll(selected.id,it)})
                    if(!autoCaptions&&!playing&&!fullscreen&&section==StudioSection.Edit&&selected!=null&&track?.trackType==TrackType.Video&&!track.isLocked) {
                        val end=project.duration()
                        val at=if(end>TimeRational.ZERO&&playhead.value>=end)end-TimeRational.fromSeconds(.000001)else playhead.value
                        val asset=project.assets.firstOrNull {it.id==selected.assetId}
                        if(project.visibleVideoAt(at)?.id==selected.id&&asset!=null)
                            PreviewTouchOverlay(selected,asset,settings,{(playhead.value-selected.placement.timelineIn).toSeconds().coerceIn(0.0,selected.duration().toSeconds())},cropEditing,
                                onGraph={if(commit()){viewModel.pause();requestedTool="Curves";section=StudioSection.Motion;inspectorOpen=true}},onTouchActive={if(it){if(lockedNeedsDraft==null)lockedNeedsDraft=calculatedNeedsDraft;gestureBase=settings.value};previewTouchActive=it})
                    }
                })
        }
        val timeline:@Composable (Modifier)->Unit={timelineModifier->
            MultitrackTimelineView(project,selectedId,viewModel.rippleMode.collectAsStateWithLifecycle().value,
                {id->if(commit()){viewModel.pause();viewModel.selectClip(id)
                    subtitleListOpen=false
                    inspectorOpen=false
                }},viewModel::scrubTo,viewModel::trimClipOut,viewModel::trimClipIn,
                viewModel::splitClip,viewModel::removeClip,viewModel::toggleRippleMode,modifier=timelineModifier,
                onToggleTrackLock=viewModel::toggleTrackLock,onToggleTrackMute=viewModel::toggleTrackMute,onMoveClip=viewModel::moveClip,onAddTrack=viewModel::addTrack,
                onExtractAudio={selectedId?.let(viewModel::extractAudio)},onAddAdjustment=viewModel::addAdjustmentLayer,onRemoveTrack=viewModel::removeTrack,
                onRenameTrack=viewModel::renameTrack,onDuplicateTrack=viewModel::duplicateTrack,
                renderCacheEnabled=project.smartRenderCache,renderCacheProgress=if(matching) cache.fraction else 0f,
                renderCacheReady=matching&&cache.ready,renderCacheActive=matching&&cache.active,compactChrome=true,
                onImport={importOptions=true},onDuplicate={selectedId?.let(viewModel::duplicateClip)},onUndo=::undoLiveEdit,onRedo=::redoLiveEdit,canUndo=canUndo||dirty,canRedo=canRedo&&!dirty,
                generateWaveforms=!playing&&beatScan==null&&!captionGeneration.running&&!rendering,showToolbar=false,scaleOverride=timelineZoom,
                onScaleChange={timelineZoom=it},
                playhead=playhead,onScrubStart=viewModel::beginScrub,onScrubEnd=viewModel::endScrub,
                onDragSelectClip={id->if(commit()){viewModel.pause();viewModel.selectClip(id)}},
                onLongPressClip={id->if(commit()){viewModel.pause();viewModel.selectClip(id);requestedTool="Curves";section=StudioSection.Motion;inspectorOpen=true}},
                onClipAction={id,action->if(!rendering&&commit()){
                    viewModel.pause();viewModel.selectClip(id)
                    when(action){
                        "Curves"->{requestedTool="Curves";section=StudioSection.Motion;inspectorOpen=true}
                        "Split"->viewModel.splitClip(id,playhead.value)
                        "Adjustment layer"->{if(commit())viewModel.addAdjustmentLayer()}
                    "Extract audio"->{if(commit())selectedId?.let(viewModel::extractAudio)}
                    "Duplicate"->viewModel.duplicateClip(id)
                        "Delete"->{viewModel.removeClip(id);viewModel.selectClip(null)}
                    }
                }})
        }
        val inspector:@Composable (Modifier)->Unit={inspectorModifier->
            if(autoCaptions)AutoCaptionsPanel(project,selected,viewModel,inspectorModifier,onSample={captionSample=it},
                onDismiss={autoCaptions=false},onCreated={autoCaptions=false;inspectorOpen=false;section=StudioSection.Edit})
            else if(subtitleListOpen) SubtitleListEditorPanel(project,selectedId,viewModel,inspectorModifier,
                onDismiss={subtitleListOpen=false;inspectorOpen=false;section=StudioSection.Edit})
            else if(section==StudioSection.Export) ExportSettingsPanel(exportState,{config,name->
                exportName=name;if(viewModel.prepareExport(config)) exportPicker.launch("$exportName.mp4")
            },viewModel::cancelExport,project.height>project.width,project.duration().toSeconds(),project.name,inspectorModifier)
            else if(section==StudioSection.Motion&&selected!=null) MotionGraphPanel(project.copy(playheadPosition=playhead.value),selected,settings,inspectorModifier,
                onClose={inspectorOpen=false;section=StudioSection.Edit},onSeek={viewModel.pause();viewModel.seekPlayhead(it)},
                onScrub=viewModel::scrubTo,onScrubStart=viewModel::beginScrub,onScrubEnd=viewModel::endScrub)
            else if(selected?.isTextLayer==true)TextLayerInspector(selected,settings,inspectorModifier,
                requestedTab=requestedTool,
                onCurves={if(commit()){viewModel.pause();requestedTool="Curves";section=StudioSection.Motion;inspectorOpen=true}},
                onNew={if(commit())addText=true},onTiming={start,duration->commit()&&viewModel.setTextTiming(selected.id,start,duration)},
                onApplyToAllSubtitles={viewModel.applySubtitleStyleToAll(selected.id,it)})
            else if(section==StudioSection.Effects&&selected!=null)EffectBrowser(settings,
                onAi={if(commit())viewModel.setActivePanel(ActivePanel.AiStudio)},modifier=inspectorModifier)
            else if(section==StudioSection.Color) {
                val activeClip=selected?:project.tracks.flatMap {it.clips}.firstOrNull()
                if(activeClip!=null) {
                    ColorStudioWorkspace(
                        project=project,
                        clip=activeClip,
                        settings=settings,
                        color=color,
                        playhead=project.playheadPosition,
                        onSeek=viewModel::seekPlayhead,
                        onReset={
                            settings.value=settings.value.copy(curves=ColorCurves(),colorAdjustments=ColorAdjustments(),filter=VideoFilter.None)
                            color.value=ColorGrade()
                        },
                        modifier=inspectorModifier,comparison=showComparison,onCompare={showComparison=!showComparison}
                    )
                } else {
                    StudioPanel("Color Studio",modifier=inspectorModifier) {
                        Text("Select or import a video clip to grade color.",color=TextSecondary,fontSize=12.sp)
                        OutlinedButton(onClick={importOptions=true}) {Text("Import Media")}
                    }
                }
            } else StudioInspector(section,selected,track,playhead.value,settings,speed,volume,color,wide,
                onApply={commit()},onRevert={settings.value=selected?.settings?:ClipSettings();color.value=selected?.color?:ColorGrade();speed.value=selected?.speedMultiplier?:1.0;volume.value=selected?.volume?:1f},dirty=dirty,
                onAi={if(commit()) viewModel.setActivePanel(ActivePanel.AiStudio)},onImport={importOptions=true},onMute={track?.let {viewModel.toggleTrackMute(it.id)}},modifier=inspectorModifier,
                requestedTab=when(requestedTool){"Volume"->"Levels";"Audio FX"->"Effects";else->requestedTool},hideTabs=section==StudioSection.Edit,
                project=project,asset=project.assets.firstOrNull { it.id == selected?.assetId },
                onSetAspectRatio=viewModel::setAspectRatio,beatProgress=beatScan,
                onAnalyzeBeats={id,sensitivity->if(commit())viewModel.analyzeBeats(id,sensitivity)},
                onCancelBeats=viewModel::cancelBeatScan,onClearBeats=viewModel::clearBeats,onBeatSeek=viewModel::seekPlayhead)
        }
        val isSubtitle = selected?.captionBatchId != null
        FocusedEditorShell(project.name,section,if(autoCaptions)"Captions" else if(subtitleListOpen)"Subtitles" else requestedTool,
            autoCaptions||subtitleListOpen||inspectorOpen||section==StudioSection.Export,fullscreen&&!autoCaptions&&!subtitleListOpen,
            selected!=null,!rendering&&!captionGeneration.running,
            onBack={if(commit())viewModel.saveAndClose()},
            onCloseTool={if(!rendering&&commit()){
                if(autoCaptions){autoCaptions=false;viewModel.cancelCaptions()}
                subtitleListOpen=false
                inspectorOpen=false
                section=StudioSection.Edit
                if(active==ActivePanel.Export)viewModel.closePanel()
            }},
            onExport={selectSection(StudioSection.Export)},
            onPlayback={viewModel.setActivePanel(ActivePanel.PlaybackTools)},
            onTool={name->
                when(name){
                    "Media"->{importOptions=true}
                    "Audio"->{audioPicker.launch(arrayOf("audio/*"))}
                    "Text","Add text"->{if(commit()){
                        viewModel.pause()
                        viewModel.selectClip(null)
                        addText=true
                    }}
                    "Edit"->{if(commit()){
                        viewModel.pause()
                        if(selected?.captionBatchId!=null){
                            subtitleListOpen=true
                            inspectorOpen=true
                        }else{
                            requestedTool="Text"
                            section=StudioSection.Edit
                            inspectorOpen=true
                        }
                    }}
                    "Style"->{if(commit()){
                        viewModel.pause()
                        subtitleListOpen=false
                        requestedTool="Style"
                        section=StudioSection.Edit
                        inspectorOpen=true
                    }}
                    "Captions"->{if(commit()){viewModel.pause();viewModel.cancelCaptions();fullscreen=false;autoCaptions=true}}
                    "Split"->{if(commit())selectedId?.let {viewModel.splitClip(it,playhead.value)}}
                    "Adjustment layer"->{if(commit())viewModel.addAdjustmentLayer()}
                    "Extract audio"->{if(commit())selectedId?.let(viewModel::extractAudio)}
                    "Duplicate"->{if(commit())selectedId?.let(viewModel::duplicateClip)}
                    "Delete"->{selectedId?.let(viewModel::removeClip);viewModel.selectClip(null)}
                    "AI"->{if(commit())viewModel.setActivePanel(ActivePanel.AiStudio)}
                    "More"->{if(commit())timelineOptions=true}
                    else->{
                        if(commit()){
                            requestedTool=name
                            if(name in listOf("Crop","Transform","Curves","Effects"))viewModel.pause()
                            section=when(name){"Curves"->StudioSection.Motion;"Color"->StudioSection.Color;"Effects"->StudioSection.Effects;"Volume","Audio FX","Beats"->StudioSection.Audio;else->StudioSection.Edit}
                            inspectorOpen=true
                        }
                    }
                }
            },preview=preview,timeline=timeline,inspector=inspector,audioClip=track?.trackType==TrackType.Audio,textClip=selected?.isTextLayer==true,
            isSubtitle=isSubtitle,adjustmentClip=track?.trackType==TrackType.Adjustment,captionsOpen=autoCaptions||subtitleListOpen)
    }
    if(addText)NewTextLayerDialog(onDismiss={addText=false},onAdd={text->
        if(viewModel.addTextLayer(text)){requestedTool="Text";section=StudioSection.Edit;inspectorOpen=true;true}else false
    })
    if(importOptions) AlertDialog(onDismissRequest={importOptions=false},title={Text("Import Media")},text={Text("Choose video or audio from your device.")},
        confirmButton={TextButton(onClick={importOptions=false;picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))}) {Text("Gallery")}},
        dismissButton={TextButton(onClick={importOptions=false;audioPicker.launch(arrayOf("audio/*"))}) {Text("Audio")}})
    if(timelineOptions)AlertDialog(onDismissRequest={timelineOptions=false},title={Text("Timeline tools")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(onClick={timelineOptions=false;selectedId?.let(viewModel::extractAudio)},enabled=track?.trackType==TrackType.Video){Text("Extract audio")}
            TextButton(onClick={timelineOptions=false;viewModel.addTrack(TrackType.Video)}){Text("Add video track")}
            TextButton(onClick={timelineOptions=false;viewModel.addTrack(TrackType.Audio)}){Text("Add audio track")}
            TextButton(onClick={timelineOptions=false;viewModel.addAdjustmentLayer()}){Text("Add adjustment layer")}
            TextButton(onClick={timelineOptions=false;timelineZoom=(timelineZoom*1.25f).coerceAtMost(300f)}){Text("Zoom timeline in")}
            TextButton(onClick={timelineOptions=false;timelineZoom=(timelineZoom*.8f).coerceAtLeast(8f)}){Text("Zoom timeline out")}
            TextButton(onClick={timelineOptions=false;viewModel.toggleRippleMode()}){Text("Change ripple mode")}
            TextButton(onClick={loop=!loop;timelineOptions=false}){Text(if(loop)"Disable playback loop" else "Loop playback")}
            TextButton(onClick={timelineOptions=false;viewModel.setActivePanel(ActivePanel.PlaybackTools)}){Text("Settings")}
        }
    },confirmButton={TextButton(onClick={timelineOptions=false}){Text("Done")}})
    if(active==ActivePanel.PlaybackTools) PlaybackToolsDialog(viewModel,viewModel::closePanel)
    if(active==ActivePanel.Profiler) {val metrics by viewModel.profilerMetrics.collectAsStateWithLifecycle();PipelineProfilerDialog(metrics,viewModel::closePanel)}
}

@Composable
private fun StudioPreviewMonitor(viewModel:EditorViewModel,project:Project,bitmap:Bitmap?,bitmapMode:Boolean,previewError:String?,original:Bitmap?,compare:Boolean,
    playing:Boolean,fullscreen:Boolean,cacheText:String,cacheReady:Boolean,onCache:()->Unit,volume:Float,onVolume:(Float)->Unit,onFullscreen:()->Unit,onImport:()->Unit,modifier:Modifier,playhead:State<TimeRational>,
    onUndo:()->Unit,onRedo:()->Unit,canUndo:Boolean,canRedo:Boolean,exportPreview:Boolean=false,playbackEnabled:Boolean=true,
    gestureBase:ClipSettings?=null,gestureSettings:ClipSettings=ClipSettings(),gestureTime:()->Double={0.0},cached:Boolean=false,selectedClip:Clip?=null,proxyActivity:CacheActivity=CacheActivity(),touchOverlay:@Composable ()->Unit={}) {
    val fontContext=LocalContext.current
    var split by rememberSaveable {mutableFloatStateOf(.5f)}
    Column(modifier.background(SlateDark)) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
          val aspect=project.width.toFloat()/project.height
          val canvasFit=if(maxWidth/maxHeight>aspect)Modifier.fillMaxHeight().aspectRatio(aspect)else Modifier.fillMaxWidth().aspectRatio(aspect)
          Box(canvasFit.clip(RoundedCornerShape(12.dp)).background(Color.Black),contentAlignment=Alignment.Center) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX=1f;scaleY=1f;rotationZ=0f;translationX=0f;translationY=0f
                if(gestureBase!=null) {
                    val base=gestureBase
                    val localTime=gestureTime()
                    val bz=base.animated(AnimatedProperty.Zoom,localTime,base.zoom).coerceAtLeast(.1f)
                    val ratio=gestureSettings.animated(AnimatedProperty.Zoom,localTime,gestureSettings.zoom)/bz
                    val angle=gestureSettings.animated(AnimatedProperty.Rotation,localTime,gestureSettings.rotation)-base.animated(AnimatedProperty.Rotation,localTime,base.rotation)
                    val radians=Math.toRadians(angle.toDouble());val c=kotlin.math.cos(radians).toFloat();val sn=kotlin.math.sin(radians).toFloat()
                    val bx=base.animated(AnimatedProperty.PositionX,localTime,base.positionX)*size.width
                    val by=base.animated(AnimatedProperty.PositionY,localTime,base.positionY)*size.height
                    scaleX=ratio;scaleY=ratio;rotationZ=angle
                    translationX=gestureSettings.animated(AnimatedProperty.PositionX,localTime,gestureSettings.positionX)*size.width-(bx*c-by*sn)*ratio
                    translationY=gestureSettings.animated(AnimatedProperty.PositionY,localTime,gestureSettings.positionY)*size.height-(bx*sn+by*c)*ratio
                } else if(!cached&&!bitmapMode) {
                    val clip=project.visibleVideoAt(playhead.value)
                    if(clip!=null) {
                        val display=if(!playing&&clip.id==selectedClip?.id)gestureSettings else clip.settings
                        val localSec=(playhead.value-clip.placement.timelineIn).toSeconds()
                        val z=display.animated(AnimatedProperty.Zoom,localSec,display.zoom)
                        val r=display.animated(AnimatedProperty.Rotation,localSec,display.rotation)
                        val px=display.animated(AnimatedProperty.PositionX,localSec,display.positionX)
                        val py=display.animated(AnimatedProperty.PositionY,localSec,display.positionY)
                        scaleX=z;scaleY=z;rotationZ=r
                        translationX=px*size.width;translationY=py*size.height
                    }
                }
            }) {
            if(bitmapMode) {
                if(bitmap!=null) Image(bitmap.asImageBitmap(),"Video preview",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                else if(previewError==null) CircularProgressIndicator(Modifier.size(22.dp),color=AccentAmber,strokeWidth=2.dp)
            } else VideoPreviewSurface(viewModel)
            }
            if(!bitmapMode&&!cached)Canvas(Modifier.fillMaxSize()) {
                val at=if(playhead.value>=project.duration()&&playhead.value>TimeRational.ZERO)playhead.value-TimeRational.fromMicros(1)else playhead.value
                project.textLayersAt(at).forEach {clip->TextOverlayRenderer.draw(fontContext,drawContext.canvas.nativeCanvas,size.width.toInt(),size.height.toInt(),clip.settings,(at-clip.placement.timelineIn).toSeconds(),extraAlpha=clip.layerOpacity)}
            }
            if(!compare)touchOverlay()
            previewError?.let {Text(it,color=TextPrimary,fontSize=11.sp,modifier=Modifier.align(Alignment.BottomCenter).padding(8.dp).background(PanelBackground.copy(alpha=.9f),RoundedCornerShape(8.dp)).padding(10.dp))}
            if(compare&&original!=null) {
                Image(original.asImageBitmap(),"Before color adjustment",Modifier.fillMaxSize().drawWithContent {clipRect(right=size.width*split) {this@drawWithContent.drawContent()}},contentScale=ContentScale.Fit)
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {detectHorizontalDragGestures {change,_->change.consume();split=(change.position.x/size.width).coerceIn(.03f,.97f)}}) {
                    val x=size.width*split
                    val cy=size.height/2f
                    drawLine(Color.White.copy(alpha=0.9f),Offset(x,0f),Offset(x,size.height),1.5.dp.toPx())
                    drawCircle(SlateDark,14.dp.toPx(),Offset(x,cy))
                    drawCircle(Color.White,14.dp.toPx(),Offset(x,cy),style=androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
                    val pLeft=androidx.compose.ui.graphics.Path().apply {
                        moveTo(x-2.5.dp.toPx(),cy-4.dp.toPx())
                        lineTo(x-6.5.dp.toPx(),cy)
                        lineTo(x-2.5.dp.toPx(),cy+4.dp.toPx())
                    }
                    drawPath(pLeft,Color.White,style=androidx.compose.ui.graphics.drawscope.Stroke(1.4.dp.toPx()))
                    val pRight=androidx.compose.ui.graphics.Path().apply {
                        moveTo(x+2.5.dp.toPx(),cy-4.dp.toPx())
                        lineTo(x+6.5.dp.toPx(),cy)
                        lineTo(x+2.5.dp.toPx(),cy+4.dp.toPx())
                    }
                    drawPath(pRight,Color.White,style=androidx.compose.ui.graphics.drawscope.Stroke(1.4.dp.toPx()))
                }
                Text("Before",color=TextPrimary,fontSize=10.sp,modifier=Modifier.align(Alignment.TopStart).padding(7.dp).background(SlateDark.copy(alpha=.8f),RoundedCornerShape(6.dp)).padding(horizontal=8.dp,vertical=4.dp))
                Text("After",color=AccentAmber,fontSize=10.sp,modifier=Modifier.align(Alignment.TopEnd).padding(7.dp).background(SlateDark.copy(alpha=.8f),RoundedCornerShape(6.dp)).padding(horizontal=8.dp,vertical=4.dp))
            } else if(!fullscreen) {
                Row(Modifier.align(Alignment.TopStart).padding(7.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    if(project.useProxies)ProxyPlaybackBadge(project,playhead,proxyActivity,onCache)
                    if(project.smartRenderCache&&!cacheReady)PreviewBadge(cacheText,TextSecondary,onCache)
                }
            }
            if(project.duration()<=TimeRational.ZERO) Button(onClick=onImport) {Text("Import Media")}
          }
        }
        PreviewTransport(viewModel,project,playhead,playing,fullscreen,volume,onVolume,onFullscreen,onUndo,onRedo,canUndo,canRedo,exportPreview,playbackEnabled)
    }
}

@Composable private fun PreviewTransport(viewModel:EditorViewModel,project:Project,playhead:State<TimeRational>,playing:Boolean,fullscreen:Boolean,volume:Float,onVolume:(Float)->Unit,onFullscreen:()->Unit,
    onUndo:()->Unit,onRedo:()->Unit,canUndo:Boolean,canRedo:Boolean,exportPreview:Boolean=false,playbackEnabled:Boolean=true) {
    Column {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=viewModel::togglePlayPause,enabled=playbackEnabled,modifier=Modifier.size(44.dp)) {Icon(if(playing) Icons.Default.Pause else Icons.Default.PlayArrow,if(playing) "Pause" else "Play",Modifier.size(29.dp))}
            Column(Modifier.weight(1f).padding(start=4.dp)) {
                Text(studioTimecode(playhead.value.toSeconds()),color=TextPrimary,fontSize=12.sp,maxLines=1)
                Text(studioTimecode(project.duration().toSeconds()),color=TextSecondary,fontSize=10.sp,maxLines=1)
            }
            if(!exportPreview) {
            IconButton(onClick=onUndo,enabled=canUndo,modifier=Modifier.size(40.dp)){Icon(Icons.Default.Undo,"Undo",Modifier.size(20.dp))}
            IconButton(onClick=onRedo,enabled=canRedo,modifier=Modifier.size(40.dp)){Icon(Icons.Default.Redo,"Redo",Modifier.size(20.dp))}
            Box {
                var menu by remember {mutableStateOf(false)}
                IconButton(onClick={menu=true},modifier=Modifier.size(40.dp)){Icon(Icons.Default.MoreHoriz,"Playback tools",Modifier.size(21.dp))}
                DropdownMenu(menu,{menu=false}) {
                    DropdownMenuItem(text={Text("Previous frame")},onClick={menu=false;viewModel.stepFrames(-1)})
                    DropdownMenuItem(text={Text("Next frame")},onClick={menu=false;viewModel.stepFrames(1)})
                    DropdownMenuItem(text={Text(if(volume>0)"Mute preview" else "Unmute preview")},onClick={menu=false;onVolume(if(volume>0)0f else 1f)})
                }
            }
            IconButton(onClick=onFullscreen,modifier=Modifier.size(40.dp)) {Icon(if(fullscreen)Icons.Default.FullscreenExit else Icons.Default.Fullscreen,"Toggle fullscreen",Modifier.size(20.dp))}
            }
        }
        if(fullscreen) {val end=project.duration().toSeconds().toFloat().coerceAtLeast(.001f);Slider(playhead.value.toSeconds().toFloat().coerceIn(0f,end),{viewModel.scrubTo(TimeRational.fromSeconds(it.toDouble()))},onValueChangeFinished=viewModel::endScrub,valueRange=0f..end,modifier=Modifier.fillMaxWidth().height(24.dp))}
    }
}
@Composable private fun ProxyPlaybackBadge(project:Project,playhead:State<TimeRational>,activity:CacheActivity,onClick:()->Unit) {
    val end=project.duration()
    val at=if(playhead.value>=end&&end>TimeRational.ZERO)end-TimeRational.fromMicros(1)else playhead.value
    val clip=project.visibleVideoAt(at)
    val source=project.assets.firstOrNull {it.id==clip?.assetId}
    val status=source?.proxyStatus?:ProxyStatus.None
    if(status==ProxyStatus.Ready)return
    val label=when(status) {
        ProxyStatus.Ready -> "Proxy Ready"
        ProxyStatus.Generating -> if(activity.message.startsWith("Proxy paused"))"Proxy Paused" else if(activity.running&&activity.message.startsWith("Generating proxy:"))
            "Proxy ${(activity.progress.coerceIn(0f,1f)*100).toInt()}%" else "Proxy Preparing"
        ProxyStatus.Failed -> "Proxy Failed"
        else -> "Proxy Pending"
    }
    PreviewBadge(label,when(status) {ProxyStatus.Ready->SuccessGreen;ProxyStatus.Failed->MaterialTheme.colorScheme.error;else->TextSecondary},onClick)
}

@Composable private fun PreviewBadge(text:String,color:Color,onClick:()->Unit) {
    Text(text,color=color,fontSize=9.sp,modifier=Modifier.background(PanelBackground.copy(alpha=.85f),RoundedCornerShape(6.dp)).border(1.dp,PanelBorder,RoundedCornerShape(6.dp)).clickable(onClick=onClick).padding(horizontal=8.dp,vertical=5.dp))
}
internal fun studioTimecode(seconds:Double):String {val hundredths=(seconds.coerceAtLeast(0.0)*100).toLong();return String.format(java.util.Locale.US,"%02d:%02d.%02d",hundredths/6000,hundredths/100%60,hundredths%100)}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable fun VideoPreviewSurface(viewModel:EditorViewModel) {
    // A TextureView participates in Compose transforms and clipping; the default
    // separate SurfaceView can lag behind the clip outline during touch editing.
    AndroidView(factory={context->(android.view.LayoutInflater.from(context).inflate(R.layout.editor_video_preview,null,false) as PlayerView).apply {player=viewModel.mediaPipeline.initialize()}},
        update={it.player=viewModel.mediaPipeline.initialize()},onRelease={it.player=null},modifier=Modifier.fillMaxSize())
}
