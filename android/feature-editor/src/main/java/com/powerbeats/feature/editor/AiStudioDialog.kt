package com.powerbeats.feature.editor

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.FrameBitmapPool
import com.powerbeats.core.media.ProjectFrameRenderer
import com.powerbeats.core.ui.theme.*
import com.powerbeats.core.ui.components.StudioBrand
import com.powerbeats.core.ui.components.BrandExportButton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate
import kotlin.math.*

private val StudioBackground = SlateDark
private val StudioCard = PanelBackground
private val StudioLine = PanelBorder
private val StudioShape = RoundedCornerShape(16.dp)
private val studioTabs = listOf("Mask", "Track", "Reframe", "Color")

/** A workspace, rather than a modal covering the player's surface. All edits stay local until Apply. */
@Composable
fun AiStudioDialog(clip: Clip, viewModel: EditorViewModel, onClose: () -> Unit) {
    val project by viewModel.projectState.collectAsStateWithLifecycle()
    val playing by viewModel.isPlaying.collectAsStateWithLifecycle()
    val offCanvas = abs(clip.settings.positionX) > .5f+clip.settings.zoom/2 || abs(clip.settings.positionY) > .5f+clip.settings.zoom/2
    var draft by remember(clip.id) { mutableStateOf(if(offCanvas) clip.settings.copy(positionX=0f,positionY=0f,
        animation=clip.settings.animation.filterNot {it.property==AnimatedProperty.PositionX||it.property==AnimatedProperty.PositionY}) else clip.settings) }
    var tab by remember(clip.id) { mutableIntStateOf(0) }
    var compare by remember { mutableStateOf(false) }
    var maskDisplay by remember { mutableIntStateOf(0) }
    var advanced by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(TrackingTarget()) }
    var smoothing by remember { mutableFloatStateOf(0.5f) }
    var margin by remember { mutableFloatStateOf(0.1f) }
    var trackingMode by remember { mutableIntStateOf(0) }
    var stabilize by remember { mutableStateOf(true) }
    var verticalReady by remember { mutableStateOf(false) }
    var motionPrepared by remember { mutableStateOf(false) }
    var split by remember { mutableFloatStateOf(.5f) }
    var status by remember { mutableStateOf<String?>(if(offCanvas) "The clip was outside the canvas. Position was reset in this draft; Cancel keeps the original." else null) }
    var analysisProgress by remember { mutableStateOf<Float?>(null) }
    var analysisJob by remember { mutableStateOf<Job?>(null) }
    var analysisError by remember {mutableStateOf<String?>(null)}
    var analysisFrame by remember(clip.id) {mutableStateOf<MotionAnalysisPreview?>(null)}
    var partialMotion by remember {mutableStateOf<List<AnimationCurve>>(emptyList())}
    var partialReframe by remember {mutableStateOf(false)}
    var maskAnalysisDone by remember(clip.id) { mutableStateOf(false) }
    var analyzedMaskInfo by remember(clip.id) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running = analysisProgress != null
    val dirty = draft != clip.settings
    DisposableEffect(dirty,running) {
        viewModel.setInteractiveEditing(dirty||running)
        onDispose {viewModel.setInteractiveEditing(false)}
    }
    fun close() {if(running)analysisJob?.cancel() else {viewModel.pause();onClose()}}
    BackHandler { close() }
    DisposableEffect(clip.id) {
        viewModel.pause()
        // The selected clip must be at the playhead for its changes to be visible.
        if (project.playheadPosition < clip.placement.timelineIn || project.playheadPosition >= clip.placement.timelineOut) {
            viewModel.seekPlayhead(clip.placement.timelineIn)
        }
        onDispose { viewModel.pause() }
    }

    val showMatte = (tab == 0 || tab == 3) && maskDisplay > 0
    val verticalSize = (minOf(project.width,project.height)/2*2).coerceAtLeast(360).let { it to (it*16/9/2*2) }
    val semanticPreview=showMatte&&(tab==0||draft.aiSmartMask.shape==AiMaskShape.SubjectMatte||draft.aiSmartMask.shape==AiMaskShape.Sky)
    val draftProject = remember(project.tracks, project.assets, project.width, project.height, draft, semanticPreview,verticalReady,tab,motionPrepared) {
        val previewSettings = if((tab==1||tab==2)&&!motionPrepared)draft.copy(positionX=0f,positionY=0f,zoom=1f,rotation=0f,
            cropLeft=0f,cropRight=0f,cropTop=0f,cropBottom=0f,aiSubjectMask=AiSubjectMaskSettings(),aiSmartMask=AiSmartMaskSettings(),
            animation=draft.animation.filter {it.property==AnimatedProperty.Volume||it.property==AnimatedProperty.TextOpacity})
        else if (semanticPreview) draft.copy(text = "",
            aiSubjectMask = draft.aiSubjectMask.copy(enabled = true, mode = AiSubjectMaskMode.Cutout, backgroundColor = 0,
                target=if(tab==3) {if(draft.aiSmartMask.shape==AiMaskShape.Sky) AiMaskTarget.Sky else AiMaskTarget.Person} else draft.aiSubjectMask.target,
                feather=if(tab==3)draft.aiSmartMask.feather else draft.aiSubjectMask.feather,
                invert=if(tab==3)draft.aiSmartMask.invert else draft.aiSubjectMask.invert),
            aiSmartMask = draft.aiSmartMask.copy(enabled = false)) else draft
        project.copy(width=if(verticalReady)verticalSize.first else project.width,height=if(verticalReady)verticalSize.second else project.height,
            playheadPosition = TimeRational.ZERO, tracks = project.tracks.map { track ->
            track.copy(clips = track.clips.map { if (it.id == clip.id) it.copy(settings = previewSettings) else it })
        })
    }
    val baseline=remember(draftProject,compare) {if(compare)draftProject.copy(tracks=draftProject.tracks.map {track->track.copy(clips=track.clips.map {
        if(it.id==clip.id)it.copy(settings=it.settings.copy(aiSubjectMask=AiSubjectMaskSettings(),aiSmartMask=AiSmartMaskSettings())) else it
    })}) else null}
    val live by rememberLivePreviewFrames(draftProject,project.playheadPosition,baseline,enabled=!running)
    val trackingPreview=analysisFrame?.takeIf {running||analysisError!=null}
    val previewTime=trackingPreview?.let {clip.placement.timelineIn+TimeRational.fromSeconds(it.seconds)}?:project.playheadPosition
    val rendering=live.updating
    val previewError=live.error
    val preview by produceState<Bitmap?>(live.after,live.after,showMatte,maskDisplay,draft.aiSmartMask) {
        val source=live.after
        val beforeBmp = live.before
        value=if(source==null||!showMatte||(maskDisplay==1&&semanticPreview)) source else withContext(Dispatchers.Default) {
            val pixels=IntArray(source.width*source.height)
            source.getPixels(pixels,0,source.width,0,0,source.width,source.height)
            val geometry=if(tab==3&&!semanticPreview)com.powerbeats.core.media.AiVisionEngine.createSmartMaskBitmap(source.width,source.height,draft.aiSmartMask) else null
            val maskPixels=geometry?.let {IntArray(pixels.size).also {values->it.getPixels(values,0,source.width,0,0,source.width,source.height)}}
            val tint=when(maskDisplay) {2->0x00FF4545;3->0x0041D782;else->0x00FFFFFF}
            val beforePixels = if ((maskDisplay == 2 || maskDisplay == 3) && beforeBmp != null && beforeBmp.width == source.width && beforeBmp.height == source.height) {
                IntArray(pixels.size).also { beforeBmp.getPixels(it, 0, source.width, 0, 0, source.width, source.height) }
            } else null
            for(i in pixels.indices) {
                val alpha=(maskPixels?.get(i)?:pixels[i]) ushr 24
                if(maskDisplay==1){
                    pixels[i]=(pixels[i] and 0xFFFFFF) or (alpha shl 24)
                    continue
                }
                if (maskDisplay == 4) {
                    pixels[i] = (0xFF shl 24) or (alpha shl 16) or (alpha shl 8) or alpha
                    continue
                }
                if ((maskDisplay == 2 || maskDisplay == 3) && beforePixels != null) {
                    val orig = beforePixels[i]
                    val or = orig shr 16 and 255
                    val og = orig shr 8 and 255
                    val ob = orig and 255
                    val tr = tint shr 16 and 255
                    val tg = tint shr 8 and 255
                    val tb = tint and 255
                    val bgFactor = ((255 - alpha) * 0.65f) / 255f
                    val nr = (or * (1f - bgFactor) + tr * bgFactor).roundToInt().coerceIn(0, 255)
                    val ng = (og * (1f - bgFactor) + tg * bgFactor).roundToInt().coerceIn(0, 255)
                    val nb = (ob * (1f - bgFactor) + tb * bgFactor).roundToInt().coerceIn(0, 255)
                    pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
                    continue
                }
                val r=(tint shr 16 and 255)*alpha/255;val g=(tint shr 8 and 255)*alpha/255;val blue=(tint and 255)*alpha/255
                pixels[i]=(0xFF shl 24) or (r shl 16) or (g shl 8) or blue
            }
            geometry?.recycle()
            Bitmap.createBitmap(pixels,source.width,source.height,Bitmap.Config.ARGB_8888)
        }
    }

    fun analyzeMask() {
        viewModel.pause()
        analysisFrame=null
        status = null
        analysisError = null
        analysisProgress = 0f
        val currentTarget = draft.aiSubjectMask.target
        val currentFeather = draft.aiSubjectMask.feather
        val currentInvert = draft.aiSubjectMask.invert
        val currentHorizonOffset = draft.aiSubjectMask.skyHorizonOffset
        val currentSkyThreshold = draft.aiSubjectMask.skyThreshold
        analysisJob = scope.launch {
            try {
                val result = analyzeSubjectMask(
                    context, project, clip.copy(settings = draft),
                    currentTarget, currentFeather, currentInvert,
                    currentHorizonOffset, currentSkyThreshold
                ) {
                    withContext(Dispatchers.Main) { analysisProgress = it }
                }
                maskAnalysisDone = true
                analyzedMaskInfo = result.summary
                status = result.summary
                draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(enabled = true))
            } catch (cancelled: CancellationException) {
                status = "Mask analysis cancelled. Settings unchanged."
                throw cancelled
            } catch (error: Exception) {
                analysisError = error.message ?: "Could not analyze mask for this clip."
                status = analysisError
            } finally {
                analysisProgress = null
                analysisJob = null
            }
        }
    }

    fun analyze(reframe: Boolean) {
        viewModel.pause()
        status = null
        analysisError=null;partialMotion=emptyList();partialReframe=reframe
        analysisFrame=null;compare=false
        analysisProgress = 0f
        val selectedTarget = target
        val selectedSmoothing = smoothing
        val selectedMargin = margin
        analysisJob = scope.launch {
            try {
                val result = analyzeStudioMotion(context, project, clip.copy(settings = draft), selectedTarget, selectedSmoothing, selectedMargin, reframe,
                    anchorSeconds=(project.playheadPosition-clip.placement.timelineIn).toSeconds(),
                    sampleRate=listOf(8.0,12.0,4.0)[trackingMode],stabilize=stabilize,
                    onFrame={frame->withContext(Dispatchers.Main){analysisFrame=frame}}) {
                    withContext(Dispatchers.Main) { analysisProgress = it }
                }
                val properties = result.map { it.property }.toSet()
                draft = draft.copy(positionX=0f,positionY=0f,rotation=0f,cropLeft=0f,cropRight=0f,cropTop=0f,cropBottom=0f,
                    animation = draft.animation.filterNot { it.property in properties || it.property==AnimatedProperty.Rotation } + result)
                verticalReady=reframe
                motionPrepared=true
                viewModel.seekPlayhead(clip.placement.timelineIn)
                status = if (reframe) "9:16 project framing prepared. Apply changes the project canvas as well as this clip." else "Motion analyzed from the selected frame. Framing keyframes replaced in this draft. Review, then Apply."
            } catch (cancelled: CancellationException) { status = "Analysis cancelled. Your settings are unchanged."; throw cancelled }
            catch (error: MotionAnalysisFailure) {partialMotion=error.partial;analysisError=error.message;status=error.message}
            catch (error: Exception) {analysisError=error.message?:"Could not analyze this clip. Check that its source is available.";status=analysisError}
            catch(error:OutOfMemoryError){analysisError="Not enough memory to analyze this clip. Select a shorter range and try again.";status=analysisError}
            finally { analysisProgress = null; analysisJob = null;if(analysisError==null)analysisFrame=null }
        }
    }

    Column(Modifier.fillMaxSize().background(StudioBackground).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { close() }) { Icon(Icons.Default.ArrowBack, "Back to editor", tint = TextPrimary) }
            Box(Modifier.weight(1f)) { StudioBrand(compact=true) }
            BrandExportButton(onClick = {
                if ((!dirty&&!verticalReady) || viewModel.configureClip(clip.id, draft, clip.speedMultiplier, clip.volume,canvasSize=if(verticalReady)verticalSize else null)) {
                    viewModel.pause()
                    viewModel.setActivePanel(ActivePanel.Export)
                }
            }, enabled = !running)
        }

        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth > maxHeight && maxWidth>=540.dp
            val portraitPreviewHeight=(maxWidth*.65f+100.dp).coerceIn(270.dp,420.dp).coerceAtMost(maxHeight * .48f)
            val previewContent: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier.padding(10.dp)) {
                    StudioPreview(trackingPreview?.bitmap?:preview, if(trackingPreview==null)live.before else null,compare&&trackingPreview==null,split,{split=it},
                        if(trackingPreview==null)previewError else null, rendering&&trackingPreview==null, tab, trackingPreview?.target?:target,
                        if(trackingPreview!=null)project.width.toFloat()/project.height else draftProject.width.toFloat()/draftProject.height,
                        enabled = !running&&!verticalReady&&trackingPreview==null,
                        onTarget = { viewModel.pause();target = it }, modifier = Modifier.weight(1f).fillMaxWidth(),
                        analysisFrame=trackingPreview!=null,targetMatched=trackingPreview?.matched?:true)
                    Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(studioTime(previewTime.toSeconds()), color = BrandCyan, fontSize = 12.sp)
                        Text(" / ${studioTime(project.duration().toSeconds())}", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { viewModel.stepFrames(-1) }, enabled = !running) { Icon(Icons.Default.SkipPrevious, "Previous frame", tint = TextPrimary) }
                        IconButton(onClick = viewModel::togglePlayPause, enabled = !running) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = TextPrimary) }
                        IconButton(onClick = { viewModel.stepFrames(1) }, enabled = !running) { Icon(Icons.Default.SkipNext, "Next frame", tint = TextPrimary) }
                    }
                    Slider(value = previewTime.toSeconds().toFloat().coerceIn(0f, project.duration().toSeconds().toFloat().coerceAtLeast(.001f)),
                        onValueChange = { viewModel.pause(); viewModel.seekPlayhead(TimeRational.fromSeconds(it.toDouble())) },
                        valueRange = 0f..project.duration().toSeconds().toFloat().coerceAtLeast(.001f), enabled = !running,
                        modifier = Modifier.fillMaxWidth().height(24.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Spacer(Modifier.weight(1f))
                        if(trackingPreview!=null)Text(if(trackingPreview.matched)"Tracking frame" else if(running)"Retrying smaller steps" else "Target lost",
                            color=if(trackingPreview.matched)BrandCyan else Color(0xFFFFB454),fontSize=11.sp)
                        TextButton(onClick = { compare = !compare }, enabled=!running&&trackingPreview==null, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(32.dp)) {
                            Icon(Icons.Default.Compare, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(5.dp))
                            Text(if (compare) "After" else "Compare", fontSize = 10.sp)
                        }
                    }
                }
            }
            val settingsContent: @Composable (Modifier) -> Unit = { modifier ->
                key(tab) {
                    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome,null,tint=AccentAmber,modifier=Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp)); Text("AI Studio",color=TextPrimary,fontWeight=FontWeight.Medium)
                        }
                        TabRow(selectedTabIndex=tab,containerColor=StudioCard,contentColor=AccentAmber) {
                            studioTabs.forEachIndexed { index,name ->
                                Tab(selected=tab==index,enabled=!running,onClick={tab=index;advanced=false},text={Text(name,fontSize=12.sp,maxLines=1)})
                            }
                        }
                        when (tab) {
                            0 -> {
                                StudioCard {
                                    StudioToggle("Mask", draft.aiSubjectMask.enabled, !running) {
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(enabled = it))
                                    }
                                }
                                StudioCard {
                                    Text("Mask Target", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    StudioSegments(listOf("Person", "Subject", "Sky"), draft.aiSubjectMask.target.ordinal) {
                                        val newTarget = AiMaskTarget.entries[it]
                                        val isSwitchingToSky = newTarget == AiMaskTarget.Sky && draft.aiSubjectMask.target != AiMaskTarget.Sky
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(
                                            enabled = true,
                                            target = newTarget,
                                            invert = if (isSwitchingToSky) true else draft.aiSubjectMask.invert
                                        ))
                                        maskAnalysisDone = false
                                        analyzedMaskInfo = null
                                    }
                                    Choice("Effect", listOf("Background Cutout", "Portrait Blur", "Text Behind Subject", "Background Desaturate"), draft.aiSubjectMask.mode.ordinal) {
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(enabled = true, mode = AiSubjectMaskMode.entries[it]))
                                    }
                                    if (draft.aiSubjectMask.mode == AiSubjectMaskMode.BackgroundBlur) {
                                        StudioSlider("Blur radius", draft.aiSubjectMask.backgroundBlurRadius, 2f..30f, "px") {
                                            draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(backgroundBlurRadius = it))
                                        }
                                    }
                                    StudioSlider("Edge feather", draft.aiSubjectMask.feather * 100, 0f..40f, "%") {
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(feather = it / 100))
                                    }
                                    if (draft.aiSubjectMask.target == AiMaskTarget.Sky) {
                                        StudioSegments(listOf("Cut sky (keep ground)", "Keep sky (cut ground)"), if (draft.aiSubjectMask.invert) 0 else 1) {
                                            draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(invert = it == 0))
                                        }
                                        StudioSlider("Horizon level", draft.aiSubjectMask.skyHorizonOffset * 100, -50f..50f, "%") {
                                            draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(skyHorizonOffset = it / 100))
                                        }
                                        StudioSlider("Sky sensitivity", draft.aiSubjectMask.skyThreshold * 100, 10f..100f, "%") {
                                            draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(skyThreshold = it / 100))
                                        }
                                        StudioHint("Use Horizon level to raise/lower the boundary. Sensitivity tunes cloud & haze detection.")
                                    } else {
                                        StudioSegments(listOf("Subject only", "Invert mask"), if (draft.aiSubjectMask.invert) 1 else 0) {
                                            draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(invert = it == 1))
                                        }
                                    }
                                    if (draft.aiSubjectMask.mode == AiSubjectMaskMode.Cutout) {
                                        Choice("Backdrop", listOf("Transparent", "Green", "Black", "Blue"), when(draft.aiSubjectMask.backgroundColor) { 0 -> 0; -16711936 -> 1; -16777216 -> 2; else -> 3 }) {
                                            draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(backgroundColor = listOf(0, -16711936, -16777216, -16776961)[it]))
                                        }
                                    }
                                    if (draft.aiSubjectMask.mode == AiSubjectMaskMode.TextBehindSubject && draft.text.isBlank()) {
                                        StudioHint("Add text in Edit → Text.")
                                    }
                                }
                                StudioCard {
                                    Button(
                                        onClick = { analyzeMask() },
                                        enabled = !running,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (maskAnalysisDone) "Re-analyze" else "Analyze")
                                    }
                                    if (maskAnalysisDone && analyzedMaskInfo != null) {
                                        Row(
                                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF1B382B)).padding(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.CheckCircle, null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(analyzedMaskInfo ?: "", color = Color(0xFFB5EAD7), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                                StudioCard {
                                    Choice("Preview", listOf("Effect", "Subject", "Red overlay", "Green overlay", "Mask"), maskDisplay) { maskDisplay = it }
                                }
                            }
                            1 -> {
                                StudioCard {
                                    StudioSegments(listOf("Standard", "Precise", "Fast"),trackingMode){trackingMode=it}
                                    Choice("Mode",listOf("Follow", "Stabilize"),if(stabilize)1 else 0){stabilize=it==1}
                                    StudioSlider("Motion smoothing", smoothing * 100, 0f..100f, "%") { smoothing = it / 100 }
                                    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide target coordinates" else "Target coordinates") }
                                    if (advanced) {
                                        StudioSlider("Center X", target.x * 100, target.w * 50..100 - target.w * 50, "%") { target = target.copy(x = it / 100) }
                                        StudioSlider("Center Y", target.y * 100, target.h * 50..100 - target.h * 50, "%") { target = target.copy(y = it / 100) }
                                        StudioSlider("Width", target.w * 100, 10f..80f, "%") { target = target.copy(w = it / 100).bounded() }
                                        StudioSlider("Height", target.h * 100, 10f..80f, "%") { target = target.copy(h = it / 100).bounded() }
                                    }
                                }
                                Button(onClick = { analyze(false) }, enabled = !running, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                                    Icon(Icons.Default.TrackChanges, null); Spacer(Modifier.width(8.dp)); Text("Track")
                                }
                            }
                            2 -> {
                                StudioCard {
                                    StudioSlider("Motion smoothing", smoothing * 100, 0f..100f, "%") { smoothing = it / 100 }
                                    StudioSlider("Safe margin", margin * 100, 0f..30f, "%") { margin = it / 100 }
                                }
                                Button(onClick = { analyze(true) }, enabled = !running, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                                    Icon(Icons.Default.CropPortrait, null); Spacer(Modifier.width(8.dp)); Text("Reframe 9:16")
                                }
                                OutlinedButton(onClick = {
                                    val framing = setOf(AnimatedProperty.PositionX, AnimatedProperty.PositionY, AnimatedProperty.Zoom)
                                    draft = draft.copy(animation = draft.animation.filterNot { it.property in framing } + clip.settings.animation.filter { it.property in framing }, zoom = clip.settings.zoom, positionX = clip.settings.positionX, positionY = clip.settings.positionY)
                                    verticalReady=false
                                    motionPrepared=false
                                    status = "Reframe draft reset."
                                }, enabled = !running, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.RestartAlt, null); Spacer(Modifier.width(8.dp)); Text("Reset") }
                            }
                            3 -> {
                                StudioCard { StudioToggle("Color mask", draft.aiSmartMask.enabled, !running) { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(enabled = it)) } }
                                StudioCard {
                                    StudioSegments(listOf("Inside mask", "Outside mask"), if (draft.aiSmartMask.invert) 1 else 0) { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(invert = it == 1)) }
                                    Choice("Mask target", listOf("Person", "Sky", "Ellipse", "Rectangle"), listOf(AiMaskShape.SubjectMatte,AiMaskShape.Sky,AiMaskShape.Ellipse,AiMaskShape.Rectangle).indexOf(draft.aiSmartMask.shape)) {
                                        draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(enabled=true,shape = listOf(AiMaskShape.SubjectMatte,AiMaskShape.Sky,AiMaskShape.Ellipse,AiMaskShape.Rectangle)[it]))
                                    }
                                    StudioSlider("Exposure", draft.aiSmartMask.grade.exposure, -2f..2f, "EV") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(enabled=true,grade = draft.aiSmartMask.grade.copy(exposure = it))) }
                                    StudioSlider("Contrast", draft.aiSmartMask.grade.contrast * 100, -80f..80f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(enabled=true,grade = draft.aiSmartMask.grade.copy(contrast = it / 100))) }
                                    StudioSlider("Saturation", draft.aiSmartMask.grade.saturation, -100f..100f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(enabled=true,grade = draft.aiSmartMask.grade.copy(saturation = it))) }
                                    StudioSlider("Mask feather", draft.aiSmartMask.feather * 100, 5f..60f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(feather = it / 100)) }
                                    if (draft.aiSmartMask.shape == AiMaskShape.Ellipse || draft.aiSmartMask.shape==AiMaskShape.Rectangle) {
                                        TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide mask geometry" else "Mask geometry") }
                                        if (advanced) {
                                            StudioSlider("Center X", draft.aiSmartMask.centerX * 100, 0f..100f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(centerX = it / 100)) }
                                            StudioSlider("Center Y", draft.aiSmartMask.centerY * 100, 0f..100f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(centerY = it / 100)) }
                                            StudioSlider("Radius X", draft.aiSmartMask.radiusX * 100, 5f..50f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(radiusX = it / 100)) }
                                            StudioSlider("Radius Y", draft.aiSmartMask.radiusY * 100, 5f..50f, "%") { draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(radiusY = it / 100)) }
                                        }
                                    }
                                }
                                StudioCard {StudioToggle("Preview mask",maskDisplay>0,!running){maskDisplay=if(it)4 else 0}}
                            }
                        }
                        status?.let { StudioHint(it) }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            if (wide) Row(Modifier.fillMaxSize()) {
                previewContent(Modifier.weight(1f).fillMaxHeight())
                settingsContent(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                previewContent(Modifier.fillMaxWidth().height(portraitPreviewHeight))
                HorizontalDivider(color = StudioLine)
                settingsContent(Modifier.fillMaxWidth().weight(1f))
            }
        }
        HorizontalDivider(color = StudioLine)
        analysisProgress?.let {progress->Column(Modifier.fillMaxWidth().padding(horizontal=12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically){Text("Analyzing ${(progress*100).toInt()}%",color=AccentAmber,modifier=Modifier.weight(1f));TextButton(onClick={analysisJob?.cancel()}){Text("Stop")}}
            LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
        }}
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { close() }, modifier = Modifier.weight(.8f).height(48.dp), shape = RoundedCornerShape(13.dp)) { Text(if(running)"Stop" else "Cancel") }
            Button(onClick = {
                if (viewModel.configureClip(clip.id, draft, clip.speedMultiplier, clip.volume,canvasSize=if(verticalReady)verticalSize else null)) close()
            }, enabled = !running, modifier = Modifier.weight(1.4f).height(48.dp), shape = RoundedCornerShape(13.dp)) { Text("Apply", fontWeight = FontWeight.SemiBold) }
        }
    }
    analysisError?.let {message->AlertDialog(onDismissRequest={analysisError=null},title={Text("Analysis interrupted")},
        text={Text(message+if(partialMotion.isNotEmpty())" You can keep the analyzed keyframes; other frames hold the nearest tracked position." else " Your clip settings are unchanged.")},
        confirmButton={TextButton(onClick={
            analysisFrame?.let {frame->
                target=frame.target.bounded();motionPrepared=false;verticalReady=false
                viewModel.seekPlayhead(clip.placement.timelineIn+TimeRational.fromSeconds(frame.seconds))
            }
            analysisFrame=null;analysisError=null
        }){Text("Review target")}},
        dismissButton={if(partialMotion.isNotEmpty())TextButton(onClick={
            val properties=partialMotion.map {it.property}.toSet()
            draft=draft.copy(positionX=0f,positionY=0f,rotation=0f,animation=draft.animation.filterNot {it.property in properties}+partialMotion)
            motionPrepared=true;verticalReady=partialReframe;partialMotion=emptyList();analysisError=null;analysisFrame=null
            status="Partial tracking only. Review the untracked frames before applying."
        }){Text("Keep partial result")}})}
}

@Composable
private fun StudioPreview(bitmap: Bitmap?,before:Bitmap?,compare:Boolean,split:Float,onSplit:(Float)->Unit,
    error: String?, rendering: Boolean, tab: Int, target: TrackingTarget,
    aspect: Float, enabled: Boolean, onTarget: (TrackingTarget) -> Unit, modifier: Modifier,
    analysisFrame:Boolean=false,targetMatched:Boolean=true) {
    BoxWithConstraints(modifier.clip(StudioShape).background(Color.Black).border(1.dp, StudioLine, StudioShape), contentAlignment = Alignment.Center) {
        val frameAspect = if(analysisFrame)aspect else bitmap?.let { it.width.toFloat() / it.height } ?: aspect
        val fit = if (maxWidth / maxHeight > frameAspect) Modifier.fillMaxHeight().aspectRatio(frameAspect) else Modifier.fillMaxWidth().aspectRatio(frameAspect)
        Box(fit) {
            Canvas(Modifier.fillMaxSize()) {
                if(analysisFrame)return@Canvas
                val cell = 12.dp.toPx()
                for (y in 0..(size.height / cell).toInt()) for (x in 0..(size.width / cell).toInt()) {
                    drawRect(if ((x+y)%2 == 0) Color(0xFF22262A) else Color(0xFF303438), Offset(x*cell, y*cell), Size(cell, cell))
                }
            }
            bitmap?.let { Image(it.asImageBitmap(), "AI draft video preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            if(compare&&before!=null) {
                Image(before.asImageBitmap(),"Before AI settings",Modifier.fillMaxSize().drawWithContent {
                    clipRect(right=size.width*split){this@drawWithContent.drawContent()}
                },contentScale=ContentScale.Fit)
                val latestSplit by rememberUpdatedState(split)
                val latestSplitChange by rememberUpdatedState(onSplit)
                Canvas(Modifier.fillMaxSize().pointerInput(Unit){detectDragGestures {change,delta->
                    change.consume();latestSplitChange((latestSplit+delta.x/size.width).coerceIn(.1f,.9f))
                }}) {
                    val x=size.width*split
                    drawLine(Color.White,Offset(x,0f),Offset(x,size.height),2.dp.toPx())
                    drawCircle(StudioCard,14.dp.toPx(),Offset(x,size.height/2))
                    drawCircle(Color.White,14.dp.toPx(),Offset(x,size.height/2),style=Stroke(1.dp.toPx()))
                }
                Text("Before",color=TextPrimary,fontSize=11.sp,modifier=Modifier.align(Alignment.TopStart).padding(8.dp).background(StudioCard).padding(5.dp))
                Text("After",color=TextPrimary,fontSize=11.sp,modifier=Modifier.align(Alignment.TopEnd).padding(8.dp).background(StudioCard).padding(5.dp))
            }
            if ((tab == 1 || tab == 2) && !compare) {
                var resizing by remember { mutableStateOf(false) }
                val latestTarget by rememberUpdatedState(target)
                val latestChange by rememberUpdatedState(onTarget)
                Canvas(Modifier.fillMaxSize().pointerInput(tab, enabled) {
                    if (enabled && !compare) detectDragGestures(onDragStart = { p ->
                        val t = latestTarget
                        resizing = abs(p.x / size.width - (t.x+t.w/2)) < .1f && abs(p.y / size.height - (t.y+t.h/2)) < .1f
                    }) { change, delta ->
                        change.consume()
                        val t = latestTarget
                        latestChange(if (resizing) t.copy(w = t.w + delta.x / size.width * 2, h = t.h + delta.y / size.height * 2).bounded()
                            else t.copy(x = t.x + delta.x / size.width, y = t.y + delta.y / size.height).bounded())
                    }
                }) {
                    val ratio = min(1f, (9f/16f) / frameAspect)
                    val left = if (tab == 1) (target.x-target.w/2)*size.width else (1-ratio)*size.width/2
                    val top = if (tab == 1) (target.y-target.h/2)*size.height else 0f
                    val w = if (tab == 1) target.w*size.width else ratio*size.width
                    val h = if (tab == 1) target.h*size.height else size.height
                    if (tab == 2 && aspect > .7f) {
                        drawRect(Color.Black.copy(alpha=.55f), size=Size(left,size.height))
                        drawRect(Color.Black.copy(alpha=.55f), Offset(left+w,0f), Size((size.width-left-w).coerceAtLeast(0f),size.height))
                    }
                    val targetColor=if(targetMatched)BrandCyan else Color(0xFFFFB454)
                    drawRect(targetColor, Offset(left,top), Size(w,h), style=Stroke(2.dp.toPx()))
                    if(tab==2)drawRect(BrandCyan.copy(alpha=.7f),Offset((target.x-target.w/2)*size.width,(target.y-target.h/2)*size.height),Size(target.w*size.width,target.h*size.height),style=Stroke(1.dp.toPx()))
                    listOf(Offset(left,top), Offset(left+w,top), Offset(left,top+h), Offset(left+w,top+h)).forEach { drawRect(targetColor, it-Offset(4.dp.toPx(),4.dp.toPx()), Size(8.dp.toPx(),8.dp.toPx())) }
                }
            }
        }
        if (bitmap == null && error == null) CircularProgressIndicator(color = AccentAmber, modifier = Modifier.size(26.dp))
        error?.let { Text(it, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.background(StudioCard).padding(12.dp)) }
        if (rendering && bitmap != null) CircularProgressIndicator(color = AccentAmber, strokeWidth = 2.dp, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(16.dp))
        if (tab == 2) Text("9:16 guide", color = AccentAmber, fontSize = 10.sp, modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(StudioBackground, RoundedCornerShape(5.dp)).padding(5.dp))
    }
}

@Composable
private fun StudioCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable private fun StudioHint(text: String) { Text(text, color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp) }

@Composable
private fun StudioToggle(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

        }
        Switch(checked, change, enabled = enabled,colors=SwitchDefaults.colors(checkedThumbColor=AccentAmber,
            checkedTrackColor=AccentAmber.copy(alpha=.25f),uncheckedTrackColor=StudioBackground))
    }
}

@Composable
private fun StudioSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, change: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(title, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.width(84.dp))
            Slider(value.coerceIn(range.start, range.endInclusive), change, valueRange = range, modifier = Modifier.weight(1f).height(40.dp))
            Text(if (unit == "EV") String.format(java.util.Locale.US, "%.2f %s", value, unit) else "${value.toInt()} $unit", color = TextPrimary, fontSize = 11.sp,
                modifier = Modifier.width(66.dp).border(1.dp, StudioLine, RoundedCornerShape(7.dp)).padding(horizontal = 7.dp, vertical = 8.dp))
    }
}

@Composable
private fun StudioSegments(labels: List<String>, selected: Int, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            FilterChip(selected == index, { change(index) }, label = { Text(label, fontSize = 11.sp,maxLines=1) }, modifier = Modifier.weight(1f),
                colors=FilterChipDefaults.filterChipColors(selectedContainerColor=AccentAmber.copy(alpha=.18f),selectedLabelColor=AccentAmber,
                    containerColor=StudioBackground,labelColor=TextSecondary))
        }
    }
}

private fun studioTime(seconds: Double): String {
    val total = (seconds.coerceAtLeast(0.0) * 100).toLong()
    return String.format(java.util.Locale.US, "%02d:%02d.%02d", total / 6000, total / 100 % 60, total % 100)
}
