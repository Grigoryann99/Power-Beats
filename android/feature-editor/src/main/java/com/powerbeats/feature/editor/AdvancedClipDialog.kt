package com.powerbeats.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*
import kotlin.math.*

@Composable
internal fun ClipInspectorContent(clip: Clip, type: TrackType, playhead: TimeRational,
    settingsState: MutableState<ClipSettings>, speedState: MutableState<Double>,
    volumeState: MutableState<Float>, colorState: MutableState<ColorGrade>, tab: String) {
    var draft by settingsState
    var speed by speedState
    var volume by volumeState
    var color by colorState
                    when(tab) {
                        "Primary" -> {
                            Text("Primary color",color=AccentAmber,fontSize=18.sp)
                            Text("Adjust the selected clip, then compare with its original settings.",color=TextSecondary,fontSize=12.sp)
                            SettingSlider("Exposure (EV)",color.exposure,-2f..2f) {color=color.copy(exposure=it)}
                            SettingSlider("Contrast (%)",color.contrast*100,-80f..80f) {color=color.copy(contrast=it/100)}
                            SettingSlider("Saturation (%)",color.saturation,-100f..100f) {color=color.copy(saturation=it)}
                            TextButton(onClick={color=ColorGrade()}) {Text("Reset primary color")}
                        }
                        "Transform" -> {
                            SettingSlider("Position X (%)",draft.positionX*100,-200f..200f) { draft=draft.copy(positionX=it/100) }
                            SettingSlider("Position Y (%)",draft.positionY*100,-200f..200f) { draft=draft.copy(positionY=it/100) }
                            SettingSlider("Zoom",draft.zoom,.1f..8f) { draft=draft.copy(zoom=it) }
                            SettingSlider("Rotation (°)",draft.rotation,-180f..180f) { draft=draft.copy(rotation=it) }
                            Text("Crop · each edge (%)",color=TextSecondary)
                            SettingSlider("Left",draft.cropLeft*100,0f..(97-draft.cropRight*100).coerceAtLeast(0.1f)) { draft=draft.copy(cropLeft=it/100) }
                            SettingSlider("Right",draft.cropRight*100,0f..(97-draft.cropLeft*100).coerceAtLeast(0.1f)) { draft=draft.copy(cropRight=it/100) }
                            SettingSlider("Top",draft.cropTop*100,0f..(97-draft.cropBottom*100).coerceAtLeast(0.1f)) { draft=draft.copy(cropTop=it/100) }
                            SettingSlider("Bottom",draft.cropBottom*100,0f..(97-draft.cropTop*100).coerceAtLeast(0.1f)) { draft=draft.copy(cropBottom=it/100) }
                            TextButton(onClick={ draft=draft.copy(positionX=0f,positionY=0f,zoom=1f,rotation=0f,cropLeft=0f,cropRight=0f,cropTop=0f,cropBottom=0f) }) { Text("Reset transform") }
                        }
                        "Text" -> {
                            OutlinedTextField(draft.text,{ draft=draft.copy(text=it.take(1000)) },label={Text("Text")},minLines=3,modifier=Modifier.fillMaxWidth())
                            SettingSlider("Size (% of frame height)",draft.textSize*100,1f..30f) { draft=draft.copy(textSize=it/100) }
                            SettingSlider("Text X (%)",draft.textX*100,0f..100f) { draft=draft.copy(textX=it/100) }
                            SettingSlider("Text Y (%)",draft.textY*100,0f..100f) { draft=draft.copy(textY=it/100) }
                            ToggleSetting("Text background",draft.textBackground) { draft=draft.copy(textBackground=it) }
                            Choice("Color",listOf("White","Black","Red","Yellow","Cyan"),
                                listOf(-1,-16777216,-65536,-256,-16711681).indexOf(draft.textColor).coerceAtLeast(0)) {
                                draft=draft.copy(textColor=listOf(-1,-16777216,-65536,-256,-16711681)[it])
                            }
                        }
                        "AI Tools" -> {
                            Text("AI Subject Mask", color = TextPrimary)
                            ToggleSetting("Enable AI Subject Mask", draft.aiSubjectMask.enabled) {
                                draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(enabled = it))
                            }
                            if (draft.aiSubjectMask.enabled) {
                                Choice("Target", listOf("Person", "Subject", "Sky"), draft.aiSubjectMask.target.ordinal) {
                                    draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(target = AiMaskTarget.entries[it]))
                                }
                                Choice("Mode", listOf("Cutout", "Portrait Bokeh (Blur)", "Text Behind Subject", "Background Desaturate"), draft.aiSubjectMask.mode.ordinal) {
                                    draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(mode = AiSubjectMaskMode.entries[it]))
                                }
                                if (draft.aiSubjectMask.mode == AiSubjectMaskMode.BackgroundBlur) {
                                    SettingSlider("Blur Radius", draft.aiSubjectMask.backgroundBlurRadius, 2f..30f) {
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(backgroundBlurRadius = it))
                                    }
                                }
                                SettingSlider("Feather (%)", draft.aiSubjectMask.feather * 100f, 1f..40f) {
                                    draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(feather = it / 100f))
                                }
                                if (draft.aiSubjectMask.target == AiMaskTarget.Sky) {
                                    SettingSlider("Horizon Level (%)", draft.aiSubjectMask.skyHorizonOffset * 100f, -50f..50f) {
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(skyHorizonOffset = it / 100f))
                                    }
                                    SettingSlider("Sky Sensitivity (%)", draft.aiSubjectMask.skyThreshold * 100f, 10f..100f) {
                                        draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(skyThreshold = it / 100f))
                                    }
                                }
                                ToggleSetting("Invert Mask", draft.aiSubjectMask.invert) {
                                    draft = draft.copy(aiSubjectMask = draft.aiSubjectMask.copy(invert = it))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text("AI Smart Color Mask", color = TextPrimary)
                            ToggleSetting("Enable Smart Mask", draft.aiSmartMask.enabled) {
                                draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(enabled = it))
                            }
                            if (draft.aiSmartMask.enabled) {
                                Choice("Shape", listOf("AI Subject Silhouette", "Ellipse", "Rectangle"), when (draft.aiSmartMask.shape) {
                                    AiMaskShape.SubjectMatte -> 0; AiMaskShape.Ellipse -> 1; else -> 2
                                }) {
                                    val shape = when (it) { 0 -> AiMaskShape.SubjectMatte; 1 -> AiMaskShape.Ellipse; else -> AiMaskShape.Rectangle }
                                    draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(shape = shape))
                                }
                                SettingSlider("Exposure (EV)", draft.aiSmartMask.grade.exposure, -2f..2f) {
                                    draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(grade = draft.aiSmartMask.grade.copy(exposure = it)))
                                }
                                SettingSlider("Contrast", draft.aiSmartMask.grade.contrast, -0.8f..0.8f) {
                                    draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(grade = draft.aiSmartMask.grade.copy(contrast = it)))
                                }
                                SettingSlider("Saturation", draft.aiSmartMask.grade.saturation, -100f..100f) {
                                    draft = draft.copy(aiSmartMask = draft.aiSmartMask.copy(grade = draft.aiSmartMask.grade.copy(saturation = it)))
                                }
                            }
                        }
                        "Effects" -> {
                            Choice("Look",VideoFilter.entries.map { it.name },draft.filter.ordinal) { draft=draft.copy(filter=VideoFilter.entries[it]) }
                            SettingSlider("Soft blur",draft.blur,0f..20f) { draft=draft.copy(blur=it) }
                            SettingSlider("Vignette",draft.vignette,0f..1f) { draft=draft.copy(vignette=it) }
                            TextButton(onClick={ draft=draft.copy(filter=VideoFilter.None,blur=0f,vignette=0f) }) { Text("Reset effects") }
                        }
                        "Speed / Audio" -> {
                            Text(String.format("Speed %.3fx",speed),color=TextPrimary)
                            Slider(log2(speed).toFloat(),{ speed=2.0.pow(it.toDouble()) },valueRange=-3f..3f)
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                listOf(.125,.25,.5,1.0,2.0,4.0,8.0).forEach { value -> TextButton(onClick={speed=value}) { Text("${value}x") } }
                            }
                            ToggleSetting("Reverse",draft.reverse) { draft=draft.copy(reverse=it) }
                            ToggleSetting("Preserve audio pitch",draft.preservePitch) { draft=draft.copy(preservePitch=it) }
                            if (type == TrackType.Video) {
                                Choice("Frame interpolation",listOf("Nearest frame","Optical flow"),draft.interpolation.ordinal) {
                                    draft=draft.copy(interpolation=FrameInterpolation.entries[it])
                                }
                                Text("Optical flow estimates motion between source frames. Use render cache for smoother preview.",fontSize=12.sp,color=TextSecondary)
                            }
                            SettingSlider("Volume (%)",volume*100,0f..400f) { volume=it/100 }
                            SettingSlider("Audio fade in (s)",draft.fadeInSeconds,0f..minOf(10f,(clip.trimRange.duration().toSeconds()/speed).toFloat())) { draft=draft.copy(fadeInSeconds=it) }
                            SettingSlider("Audio fade out (s)",draft.fadeOutSeconds,0f..minOf(10f,(clip.trimRange.duration().toSeconds()/speed).toFloat())) { draft=draft.copy(fadeOutSeconds=it) }
                        }
                        "RGB Curves" -> ColorCurvesEditor(draft.curves) { draft=draft.copy(curves=it) }
                        "Keyframes" -> AnimationEditor(draft,clip,playhead,type) { draft=it }
                    }
}


@Composable internal fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float)->Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=3.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,color=TextPrimary,fontSize=12.sp,modifier=Modifier.weight(1f))
            Text(String.format(java.util.Locale.US,"%.2f",value),color=AccentAmber,fontSize=12.sp,
                modifier=Modifier.border(1.dp,PanelBorder,androidx.compose.foundation.shape.RoundedCornerShape(7.dp)).padding(horizontal=10.dp,vertical=5.dp))
        }
        Slider(value.coerceIn(range.start,range.endInclusive),change,valueRange=range,modifier=Modifier.height(36.dp))
    }
}
@Composable internal fun ToggleSetting(label: String, value: Boolean, change: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,color=TextPrimary,modifier=Modifier.weight(1f),fontSize=13.sp)
        Switch(value,change)
    }
}
@Composable internal fun Choice(label: String, options: List<String>, selected: Int, change: (Int)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick={expanded=true},enabled=options.isNotEmpty(),modifier=Modifier.fillMaxWidth()) { Text("$label: ${options.getOrNull(selected)?:options.firstOrNull().orEmpty()}") }
        DropdownMenu(expanded,{expanded=false}) { options.forEachIndexed { index,name ->
            DropdownMenuItem(text={Text(name)},onClick={expanded=false;change(index)})
        } }
    }
}

@Composable
internal fun ColorCurvesEditor(curves: ColorCurves, change: (ColorCurves)->Unit) {
    var channel by remember { mutableIntStateOf(0) }
    var selected by remember(channel) { mutableIntStateOf(0) }
    val points = listOf(curves.master,curves.red,curves.green,curves.blue)[channel].sortedBy { it.x }
    fun update(next: List<CurvePoint>) = change(when(channel) {
        0 -> curves.copy(master=next); 1 -> curves.copy(red=next); 2 -> curves.copy(green=next); else -> curves.copy(blue=next)
    })
    fun move(index: Int,x: Float,y: Float) {
        val point = points[index]
        val newX = when(index) { 0 -> 0f; points.lastIndex -> 1f; else -> x.coerceIn(points[index-1].x+.001f,points[index+1].x-.001f) }
        update(points.toMutableList().apply { set(index,point.copy(x=newX,y=y.coerceIn(0f,1f))) })
    }
    Choice("Channel",listOf("Master","Red","Green","Blue"),channel) { channel=it }
    Text("Tap to add a control point. Drag points or use the precise controls below.",fontSize=12.sp,color=TextSecondary)
    EditableGraph(points.map { Offset(it.x,it.y) },selected,{selected=it},
        color=listOf(AccentAmber,Color.Red,Color.Green,Color.Cyan)[channel],
        sample={points.mapColor(it)},onMove=::move,onAdd={x,y ->
            val nearest = points.indexOfFirst { abs(it.x-x)<.01f }
            if(nearest>=0) selected=nearest else if(points.size<32) {
                val next=(points+CurvePoint(x.coerceIn(.001f,.999f),y)).sortedBy{it.x};update(next);selected=next.indexOfFirst{abs(it.x-x)<.0011f}
            }
        })
    val index=selected.coerceIn(points.indices)
    SettingSlider("Input",points[index].x,0f..1f) { move(index,it,points[index].y) }
    SettingSlider("Output",points[index].y,0f..1f) { move(index,points[index].x,it) }
    Row {
        TextButton(onClick={update(points.filterIndexed{i,_->i!=index});selected=0},enabled=index!=0&&index!=points.lastIndex) { Text("Remove point") }
        TextButton(onClick={update(ColorCurves.identity());selected=0}) { Text("Reset channel") }
    }
}

@Composable
internal fun AnimationEditor(settings: ClipSettings,clip: Clip,playhead: TimeRational,type: TrackType,change:(ClipSettings)->Unit) {
    val properties = if(type==TrackType.Audio) listOf(AnimatedProperty.Volume) else AnimatedProperty.entries.toList()
    var property by remember(clip.id,type) { mutableStateOf(properties.first()) }
    var selected by remember(clip.id,property) { mutableIntStateOf(0) }
    val curve=settings.animation.firstOrNull{it.property==property}?:AnimationCurve(property)
    val keys=curve.keys.sortedBy{it.seconds}
    val origin=settings.animationOffsetSeconds
    val duration=clip.duration().toSeconds().coerceAtLeast(.001)
    val range=when(property) {
        AnimatedProperty.PositionX,AnimatedProperty.PositionY -> -2f..2f
        AnimatedProperty.Zoom -> .1f..8f
        AnimatedProperty.Rotation -> -360f..360f
        AnimatedProperty.Volume -> 0f..4f
        else -> 0f..1f
    }
    val fallback=when(property) {
        AnimatedProperty.PositionX->settings.positionX;AnimatedProperty.PositionY->settings.positionY
        AnimatedProperty.Zoom->settings.zoom;AnimatedProperty.Rotation->settings.rotation
        AnimatedProperty.Volume->clip.volume;AnimatedProperty.TextOpacity->1f
    }
    fun update(next:List<CurveKey>) = change(settings.withAnimationKeys(property,next))
    fun move(index:Int,x:Float,y:Float) {
        val next=keys.movingKeyframe(index,origin+x*duration,range.start+y*(range.endInclusive-range.start),origin,origin+duration)
        if(next!=keys)update(next)
    }
    fun add(seconds:Double,value:Float) {
        val key=CurveKey(seconds,value)
        val next=(keys.filterNot{abs(it.seconds-seconds)<.00001}+key).sortedBy{it.seconds}
        update(next);selected=next.indexOf(key)
    }
    Choice("Animate",properties.map{it.name},properties.indexOf(property)){property=properties[it]}
    Text("Tap to add keyframes. Select a keyframe to edit its value and the easing toward the next keyframe.",fontSize=12.sp,color=TextSecondary)
    key(clip.id,property) {EditableGraph(keys.map{Offset(((it.seconds-origin)/duration).toFloat().coerceIn(0f,1f),(it.value-range.start)/(range.endInclusive-range.start))},
        selected,{selected=it},AccentAmber,
        sample={(keys.evaluate(origin+it*duration,fallback)-range.start)/(range.endInclusive-range.start)},
        onMove=::move,onAdd={x,y->add(origin+x*duration,range.start+y*(range.endInclusive-range.start))})}
    TextButton(onClick={val time=origin+(playhead-clip.placement.timelineIn).toSeconds().coerceIn(0.0,duration);add(time,keys.evaluate(time,fallback))}) { Text("Add at playhead") }
    if(keys.isNotEmpty()) {
        val index=selected.coerceIn(keys.indices);val key=keys[index]
        SettingSlider("Clip time (s)",(key.seconds-origin).toFloat().coerceIn(0f,duration.toFloat()),0f..duration.toFloat()) {
            move(index,it/duration.toFloat(),(key.value-range.start)/(range.endInclusive-range.start))
        }
        SettingSlider("Value",key.value.coerceIn(range.start,range.endInclusive),range) {
            move(index,((key.seconds-origin)/duration).toFloat(),(it-range.start)/(range.endInclusive-range.start))
        }
        fun edit(next:CurveKey) = update(keys.toMutableList().apply{set(index,next)})
        Choice("Interpolation",CurveInterpolation.entries.map{it.name},key.interpolation.ordinal){edit(key.copy(interpolation=CurveInterpolation.entries[it]))}
        if(key.interpolation==CurveInterpolation.Bezier) {
            val segment=keys.easingSegment(index)
            val presets=listOf(MotionEasing.Linear,MotionEasing.EaseIn,MotionEasing.EaseOut,MotionEasing.EaseInOut,MotionEasing.Custom)
            val current=keys.getOrNull(segment)?.easingPreset()?:MotionEasing.Custom
            Choice("Easing preset",presets.map {it.label},presets.indexOf(current).coerceAtLeast(0)) {
                update(keys.withEasing(index,presets[it]))
            }
            SettingSlider("Bezier control 1 · time",key.outX,0f..1f){edit(key.copy(outX=it.coerceAtMost(key.inX)))}
            SettingSlider("Bezier control 1 · value",key.outgoingValue(keys.getOrElse(index+1){key}).coerceIn(range.start,range.endInclusive),range){edit(key.copy(outValue=it))}
            SettingSlider("Bezier control 2 · time",key.inX,0f..1f){edit(key.copy(inX=it.coerceAtLeast(key.outX)))}
            SettingSlider("Bezier control 2 · value",key.incomingValue(keys.getOrElse(index+1){key}).coerceIn(range.start,range.endInclusive),range){edit(key.copy(inValue=it))}
        }
        TextButton(onClick={update(keys.filterIndexed{i,_->i!=index});selected=0}){Text("Remove keyframe")}
    }
    TextButton(onClick={update(emptyList());selected=0}){Text("Clear this animation")}
}

@Composable
private fun EditableGraph(points:List<Offset>,selected:Int,onSelect:(Int)->Unit,color:Color,sample:(Float)->Float,
    onMove:(Int,Float,Float)->Unit,onAdd:(Float,Float)->Unit) {
    val latestPoints by rememberUpdatedState(points)
    val move by rememberUpdatedState(onMove)
    val add by rememberUpdatedState(onAdd)
    val select by rememberUpdatedState(onSelect)
    var dragging by remember { mutableIntStateOf(-1) }
    Canvas(Modifier.fillMaxWidth().height(190.dp).background(SlateDark)
        .semantics{contentDescription="Editable curve graph"}
        .pointerInput(Unit){detectTapGestures{point->
            val p=Offset((point.x/size.width).coerceIn(0f,1f),(1-point.y/size.height).coerceIn(0f,1f))
            val nearest=latestPoints.indices.minByOrNull{(latestPoints[it]-p).getDistance()}
            if(nearest!=null&&(latestPoints[nearest]-p).getDistance()<.06f)select(nearest) else add(p.x,p.y)
        }}
        .pointerInput(Unit){detectDragGestures(onDragStart={point->
            val p=Offset(point.x/size.width,1-point.y/size.height)
            dragging=latestPoints.indices.minByOrNull{(latestPoints[it]-p).getDistance()}?.takeIf{(latestPoints[it]-p).getDistance()<.15f}?:-1
            if(dragging>=0)select(dragging)
        },onDragEnd={dragging=-1},onDragCancel={dragging=-1}){event,_->
            if(dragging>=0){event.consume();move(dragging,(event.position.x/size.width).coerceIn(0f,1f),(1-event.position.y/size.height).coerceIn(0f,1f))}
        }}) {
        for(i in 0..4){val x=size.width*i/4;val y=size.height*i/4
            drawLine(PanelBorder,Offset(x,0f),Offset(x,size.height));drawLine(PanelBorder,Offset(0f,y),Offset(size.width,y))}
        val path=Path()
        for(i in 0..160){val x=i/160f;val y=sample(x).coerceIn(0f,1f)
            if(i==0)path.moveTo(x*size.width,(1-y)*size.height) else path.lineTo(x*size.width,(1-y)*size.height)}
        drawPath(path,color,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        points.forEachIndexed{i,p->drawCircle(if(i==selected)Color.White else color,if(i==selected)7.dp.toPx() else 5.dp.toPx(),Offset(p.x*size.width,(1-p.y)*size.height))}
    }
}
