package com.powerbeats.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.components.*
import com.powerbeats.core.ui.theme.*
import kotlin.math.*

@Composable
internal fun StudioInspector(section:StudioSection,clip:Clip?,track:Track?,playhead:TimeRational,
    settings:MutableState<ClipSettings>,speed:MutableState<Double>,volume:MutableState<Float>,color:MutableState<ColorGrade>,wide:Boolean,
    onApply:()->Unit,onRevert:()->Unit,dirty:Boolean,onAi:()->Unit,onImport:()->Unit,onMute:()->Unit,modifier:Modifier,
    requestedTab:String?=null,hideTabs:Boolean=false,
    project:Project?=null,asset:MediaAsset?=null,
    onSetAspectRatio:((String)->Unit)?=null,
    beatProgress:BeatScanProgress?=null,onAnalyzeBeats:(String,Float)->Unit={_,_->},
    onCancelBeats:()->Unit={},onClearBeats:(String)->Unit={},onBeatSeek:(TimeRational)->Unit={}) {
    var tab by rememberSaveable(section) {mutableStateOf(when(section) {StudioSection.Color->"Primary";StudioSection.Audio->"Levels";StudioSection.Motion->"Position";StudioSection.Effects->"Blurs";else->"Transform"})}
    val tabs=when(section) {
        StudioSection.Edit->listOf("Transform","Crop","Speed","Text","Blend")
        StudioSection.Motion->listOf("Position","Scale","Rotation","Volume","Graph")
        StudioSection.Color->listOf("Primary","Curves","Wheels")
        StudioSection.Audio->listOf("Levels","Effects","Beats","Automation")
        StudioSection.Effects->listOf("Blurs","Cinematic","Glitch & Motion","Vignette & Look","AI Studio")
        else->listOf("Transform")
    }
    LaunchedEffect(section,tab) {if(tab !in tabs) tab=tabs.first()}
    LaunchedEffect(requestedTab) {requestedTab?.takeIf {it in tabs}?.let {tab=it}}
    Column(modifier.border(1.dp,PanelBorder,RoundedCornerShape(12.dp)).background(PanelBackground,RoundedCornerShape(12.dp))) {
        if(!hideTabs) ScrollableTabRow(tabs.indexOf(tab).coerceAtLeast(0),containerColor=PanelBackground,edgePadding=5.dp) {
            tabs.forEach {name->Tab(tab==name,{tab=name},text={
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Icon(when(name) {"Transform","Position"->Icons.Default.OpenWith;"Scale"->Icons.Default.AspectRatio;"Rotation"->Icons.Default.RotateRight;"Opacity"->Icons.Default.Opacity;"Speed"->Icons.Default.Speed;"Crop"->Icons.Default.Crop;"Primary"->Icons.Default.WbSunny;"Curves","Graph"->Icons.Default.ShowChart;"Automation"->Icons.Default.Timeline;"Levels"->Icons.Default.VolumeUp;"Effects"->Icons.Default.GraphicEq;"Beats"->Icons.Default.Flag;"Wheels"->Icons.Default.ColorLens;"Voice"->Icons.Default.Mic;"Music"->Icons.Default.MusicNote;"SFX"->Icons.Default.GraphicEq;"Blurs"->Icons.Default.BlurCircular;"Cinematic"->Icons.Default.Movie;"Glitch & Motion"->Icons.Default.FlashOn;"Vignette & Look"->Icons.Default.Palette;"AI Studio"->Icons.Default.AutoAwesome;else->Icons.Default.Tune},null,Modifier.size(14.dp))
                    Text(name,fontSize=12.sp)
                }
            },modifier=Modifier.height(38.dp))}
        }
        val scroll=remember(section,tab,clip?.id) {ScrollState(0)}
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(clip==null) {
                StudioPanel("${section.label} workspace",Modifier.fillMaxWidth()) {Text("Select a clip in the timeline to edit its settings.",color=TextSecondary,fontSize=12.sp);OutlinedButton(onClick=onImport) {Text("Import Media")}}
            } else when(section) {
                StudioSection.Color -> when(tab) {
                    "Primary" -> ColorPrimary(settings,color) {tab="Curves"}
                    "Curves" -> ColorCurvesEditor(settings.value.curves) {settings.value=settings.value.copy(curves=it)}
                    "Wheels" -> StudioPanel("Lift / Gamma / Gain") {ColorToneWheels(settings)}
                    "Scopes" -> Text("Use the live preview to evaluate your grade. Video scopes are not available in this version.",color=TextSecondary,fontSize=12.sp)
                    else -> Text("$tab is not available in this version.",color=TextSecondary,fontSize=12.sp)
                }
                StudioSection.Audio -> if(asset?.hasAudio==false)Text("This clip has no audio.",color=TextSecondary)else when(tab) {
                    "Effects"->AudioEffectControls(clip,settings)
                    "Beats"->AudioBeatControls(clip,playhead,beatProgress,{onAnalyzeBeats(clip.id,it)},onCancelBeats,{onClearBeats(clip.id)},onBeatSeek)
                    else->AudioInspector(clip,track,playhead,settings,volume,onMute,tab)
                }
                StudioSection.Motion -> {
                    if(tab=="Graph") AnimationEditor(settings.value,clip,playhead,track?.trackType?:TrackType.Video) {settings.value=it}
                    else {
                        StudioPanel("${tab} keyframes") {
                            when(tab) {
                                "Position" -> {InspectorSlider("Position X",settings.value.positionX*100,-200f..200f,"%") {settings.value=settings.value.copy(positionX=it/100)};InspectorSlider("Position Y",settings.value.positionY*100,-200f..200f,"%") {settings.value=settings.value.copy(positionY=it/100)}}
                                "Scale" -> InspectorSlider("Scale",settings.value.zoom*100,10f..800f,"%") {settings.value=settings.value.copy(zoom=it/100)}
                                "Rotation" -> InspectorSlider("Rotation",settings.value.rotation,-180f..180f,"°") {settings.value=settings.value.copy(rotation=it)}
                                "Opacity" -> Text("Text opacity can be animated in the graph editor.",color=TextSecondary,fontSize=11.sp)
                                "Volume" -> InspectorSlider("Volume",volume.value*100,0f..400f,"%") {volume.value=it/100}
                            }
                            Button(onClick={tab="Graph"},modifier=Modifier.fillMaxWidth()) {Icon(Icons.Default.ShowChart,null,Modifier.size(17.dp));Spacer(Modifier.width(6.dp));Text("Graph Editor",fontSize=11.sp)}
                        }
                    }
                }
                StudioSection.Effects -> {
                    when (tab) {
                        "Blurs" -> {
                            val blurTypes = listOf(
                                VisualEffectType.None,
                                VisualEffectType.MotionBlur,
                                VisualEffectType.ZoomBlur,
                                VisualEffectType.TiltShift,
                                VisualEffectType.Mosaic,
                                VisualEffectType.BokehLens,
                                VisualEffectType.DirectionalBlur
                            )
                            val blurNames = listOf("Off", "Motion Blur", "Zoom Blur", "Tilt-Shift", "Mosaic", "Bokeh Lens", "Directional")
                            val currentType = settings.value.activeEffect.type
                            val selectedIndex = blurTypes.indexOf(currentType).coerceAtLeast(0)

                            StudioPanel("Blur Suite") {
                                Choice("Blur Style", blurNames, selectedIndex) {
                                    val newType = blurTypes[it]
                                    settings.value = settings.value.copy(
                                        activeEffect = settings.value.activeEffect.copy(type = newType)
                                    )
                                }
                                if (currentType in blurTypes && currentType != VisualEffectType.None) {
                                    InspectorSlider("Intensity", settings.value.activeEffect.intensity * 100, 5f..100f, "%") {
                                        settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(intensity = it / 100f))
                                    }
                                    when (currentType) {
                                        VisualEffectType.MotionBlur, VisualEffectType.DirectionalBlur -> {
                                            InspectorSlider("Angle", settings.value.activeEffect.parameter1 * 360f, 0f..360f, "°") {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 360f))
                                            }
                                        }
                                        VisualEffectType.TiltShift -> {
                                            InspectorSlider("Focus Center Y", settings.value.activeEffect.parameter1 * 100f, 15f..85f, "%") {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 100f))
                                            }
                                            InspectorSlider("Focus Band Width", settings.value.activeEffect.parameter2 * 100f, 10f..40f, "%") {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter2 = it / 100f))
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                                InspectorSlider("Classic Soft Blur", settings.value.blur, 0f..20f, "px") {
                                    settings.value = settings.value.copy(blur = it)
                                }
                            }
                        }
                        "Cinematic" -> {
                            val cineTypes = listOf(
                                VisualEffectType.None,
                                VisualEffectType.FilmGrain,
                                VisualEffectType.RgbSplit,
                                VisualEffectType.GlowBloom,
                                VisualEffectType.LightLeaks,
                                VisualEffectType.Halation
                            )
                            val cineNames = listOf("Off", "Film Grain", "RGB Split", "Glow / Bloom", "Light Leaks", "Halation")
                            val currentType = settings.value.activeEffect.type
                            val selectedIndex = cineTypes.indexOf(currentType).coerceAtLeast(0)

                            StudioPanel("Cinematic & Optical") {
                                Choice("Effect", cineNames, selectedIndex) {
                                    val newType = cineTypes[it]
                                    settings.value = settings.value.copy(
                                        activeEffect = settings.value.activeEffect.copy(type = newType)
                                    )
                                }
                                if (currentType in cineTypes && currentType != VisualEffectType.None) {
                                    InspectorSlider("Intensity", settings.value.activeEffect.intensity * 100, 5f..100f, "%") {
                                        settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(intensity = it / 100f))
                                    }
                                    when (currentType) {
                                        VisualEffectType.RgbSplit -> {
                                            InspectorSlider("Angle", settings.value.activeEffect.parameter1 * 360f, 0f..360f, "°") {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 360f))
                                            }
                                        }
                                        VisualEffectType.GlowBloom -> {
                                            InspectorSlider("Highlight Threshold", settings.value.activeEffect.parameter1 * 100f, 0f..100f, "%") {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 100f))
                                            }
                                        }
                                        VisualEffectType.LightLeaks -> {
                                            Choice("Corner", listOf("Top-Left", "Top-Right", "Bottom-Left", "Bottom-Right"), ((settings.value.activeEffect.parameter1 * 4).toInt() % 4)) {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 4f))
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }
                        "Glitch & Motion" -> {
                            val dynTypes = listOf(
                                VisualEffectType.None,
                                VisualEffectType.CameraShake,
                                VisualEffectType.StrobeFlash,
                                VisualEffectType.GlitchVhs,
                                VisualEffectType.NeonOutline
                            )
                            val dynNames = listOf("Off", "Camera Shake", "Strobe Flash", "VHS Glitch", "Neon Outline")
                            val currentType = settings.value.activeEffect.type
                            val selectedIndex = dynTypes.indexOf(currentType).coerceAtLeast(0)

                            StudioPanel("Motion & Stylistic") {
                                Choice("Effect", dynNames, selectedIndex) {
                                    val newType = dynTypes[it]
                                    settings.value = settings.value.copy(
                                        activeEffect = settings.value.activeEffect.copy(type = newType)
                                    )
                                }
                                if (currentType in dynTypes && currentType != VisualEffectType.None) {
                                    InspectorSlider("Intensity", settings.value.activeEffect.intensity * 100, 5f..100f, "%") {
                                        settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(intensity = it / 100f))
                                    }
                                    when (currentType) {
                                        VisualEffectType.CameraShake, VisualEffectType.StrobeFlash -> {
                                            InspectorSlider("Frequency / Speed", settings.value.activeEffect.parameter1 * 100f, 10f..100f, "%") {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 100f))
                                            }
                                        }
                                        VisualEffectType.NeonOutline -> {
                                            Choice("Neon Color", listOf("Electric Cyan", "Neon Pink", "Acid Lime", "Gold Amber"), ((settings.value.activeEffect.parameter1 * 4).toInt() % 4)) {
                                                settings.value = settings.value.copy(activeEffect = settings.value.activeEffect.copy(parameter1 = it / 4f))
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }
                        "Vignette & Look" -> {
                            StudioPanel("Color Look & Vignette") {
                                Choice("Look Filter", VideoFilter.entries.map { it.name }, settings.value.filter.ordinal) {
                                    settings.value = settings.value.copy(filter = VideoFilter.entries[it])
                                }
                                InspectorSlider("Vignette Mix", settings.value.vignette * 100, 0f..100f, "%") {
                                    settings.value = settings.value.copy(vignette = it / 100)
                                }
                            }
                        }
                        else -> {
                            StudioPanel("AI Studio") {
                                Text("Advanced AI Subject Mask, Sky Cutout & Replacement, Tracking, and Reframe.", color = TextSecondary, fontSize = 12.sp)
                                Spacer(Modifier.height(8.dp))
                                Button(onClick = onAi, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Default.AutoAwesome, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open AI Studio")
                                }
                            }
                        }
                    }
                }
                else -> when(tab) {
                    "Transform" -> TransformControls(settings, project, asset, onSetAspectRatio)
                    "Crop" -> CropControls(settings)
                    "Speed" -> ClipInspectorContent(clip,track?.trackType?:TrackType.Video,playhead,settings,speed,volume,color,"Speed / Audio")
                    "Text" -> ClipInspectorContent(clip,track?.trackType?:TrackType.Video,playhead,settings,speed,volume,color,"Text")
                    "Blend","Opacity" -> LayerBlendControls(settings)
                }
            }
        }
    }
}

@Composable private fun TransformControls(
    settings: MutableState<ClipSettings>,
    project: Project? = null,
    asset: MediaAsset? = null,
    onSetAspectRatio: ((String) -> Unit)? = null
) {
    val mediaAspect = if (asset != null && asset.height > 0) asset.width.toFloat() / asset.height.toFloat() else (16f / 9f)

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(
            onClick = {
                onSetAspectRatio?.invoke("9:16")
                val targetAspect = 9f / 16f
                val fillZoom = if (mediaAspect > targetAspect) {
                    (mediaAspect / targetAspect).coerceIn(1f, 8f)
                } else {
                    (targetAspect / mediaAspect).coerceIn(1f, 8f)
                }
                settings.value = settings.value.copy(zoom = fillZoom, positionX = 0f, positionY = 0f)
            },
            modifier = Modifier.weight(1f).height(36.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = SlateDark)
        ) {
            Icon(Icons.Default.Fullscreen, null, Modifier.size(15.dp))
            Spacer(Modifier.width(3.dp))
            Text("Fill 9:16", fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
        }
        OutlinedButton(
            onClick = {
                settings.value = settings.value.copy(zoom = 1f, positionX = 0f, positionY = 0f)
            },
            modifier = Modifier.weight(1f).height(36.dp),
            contentPadding = PaddingValues(horizontal = 4.dp)
        ) {
            Icon(Icons.Default.FitScreen, null, Modifier.size(15.dp))
            Spacer(Modifier.width(3.dp))
            Text("Fit", fontSize = 11.sp, maxLines = 1)
        }
        OutlinedButton(
            onClick = {
                val next = ((settings.value.rotation + 90f) % 360f).let { if (it > 180f) it - 360f else it }
                settings.value = settings.value.copy(rotation = next)
            },
            modifier = Modifier.weight(1f).height(34.dp),
            contentPadding = PaddingValues(horizontal = 4.dp)
        ) {
            Icon(Icons.Default.RotateRight, null, Modifier.size(14.dp))
            Spacer(Modifier.width(3.dp))
            Text("Rotate 90°", fontSize = 11.sp, maxLines = 1)
        }
        OutlinedButton(
            onClick = {
                settings.value = settings.value.copy(positionX = 0f, positionY = 0f, zoom = 1f, rotation = 0f)
            },
            modifier = Modifier.weight(1f).height(34.dp),
            contentPadding = PaddingValues(horizontal = 4.dp)
        ) {
            Icon(Icons.Default.RestartAlt, null, Modifier.size(14.dp))
            Spacer(Modifier.width(3.dp))
            Text("Reset", fontSize = 11.sp, maxLines = 1)
        }
    }
    Spacer(Modifier.height(4.dp))
    InspectorSlider("Position X",settings.value.positionX*100,-200f..200f,"%") {settings.value=settings.value.copy(positionX=it/100)}
    InspectorSlider("Position Y",settings.value.positionY*100,-200f..200f,"%") {settings.value=settings.value.copy(positionY=it/100)}
    InspectorSlider("Scale",settings.value.zoom*100,10f..800f,"%") {settings.value=settings.value.copy(zoom=it/100)}
    InspectorSlider("Rotation",settings.value.rotation,-180f..180f,"°") {settings.value=settings.value.copy(rotation=it)}
}
@Composable private fun CropControls(settings:MutableState<ClipSettings>) {
    InspectorSlider("Left",settings.value.cropLeft*100,0f..(97-settings.value.cropRight*100).coerceAtLeast(.1f),"%") {settings.value=settings.value.copy(cropLeft=it/100)}
    InspectorSlider("Right",settings.value.cropRight*100,0f..(97-settings.value.cropLeft*100).coerceAtLeast(.1f),"%") {settings.value=settings.value.copy(cropRight=it/100)}
    InspectorSlider("Top",settings.value.cropTop*100,0f..(97-settings.value.cropBottom*100).coerceAtLeast(.1f),"%") {settings.value=settings.value.copy(cropTop=it/100)}
    InspectorSlider("Bottom",settings.value.cropBottom*100,0f..(97-settings.value.cropTop*100).coerceAtLeast(.1f),"%") {settings.value=settings.value.copy(cropBottom=it/100)}
}
@Composable internal fun InspectorSlider(label:String,value:Float,range:ClosedFloatingPointRange<Float>,unit:String,change:(Float)->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    if(maxWidth<230.dp) Column {
        Row(verticalAlignment=Alignment.CenterVertically) {
        Text(label,color=TextSecondary,fontSize=12.sp,modifier=Modifier.weight(1f))
            Text(String.format(java.util.Locale.US,"%.2f %s",value,unit),color=TextPrimary,fontSize=11.sp,modifier=Modifier.border(1.dp,PanelBorder,RoundedCornerShape(5.dp)).padding(horizontal=5.dp,vertical=4.dp))
        }
        Slider(value.coerceIn(range.start,range.endInclusive),change,valueRange=range,modifier=Modifier.fillMaxWidth().height(27.dp))
    } else Row(Modifier.fillMaxWidth().heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Text(label,color=TextSecondary,fontSize=12.sp,modifier=Modifier.widthIn(min=65.dp,max=102.dp).weight(.9f))
        Slider(value.coerceIn(range.start,range.endInclusive),change,valueRange=range,modifier=Modifier.weight(1.6f).height(30.dp))
        Text(String.format(java.util.Locale.US,if(abs(value)<10) "%.2f" else "%.1f",value),color=TextPrimary,fontSize=11.sp,
            modifier=Modifier.width(52.dp).border(1.dp,PanelBorder,RoundedCornerShape(6.dp)).padding(horizontal=5.dp,vertical=6.dp),maxLines=1)
        if(unit.isNotBlank()) Text(unit,color=TextSecondary,fontSize=9.sp,modifier=Modifier.width(17.dp))
    }
    }
}

@Composable private fun ColorPrimary(settings:MutableState<ClipSettings>,color:MutableState<ColorGrade>,onCurves:()->Unit) {
    InspectorSlider("Exposure",color.value.exposure,-2f..2f,"EV") {color.value=color.value.copy(exposure=it)}
    InspectorSlider("Contrast",color.value.contrast*100,-80f..80f,"%") {color.value=color.value.copy(contrast=it/100)}
    InspectorSlider("Saturation",color.value.saturation,-100f..100f,"%") {color.value=color.value.copy(saturation=it)}
    TextButton(onClick={color.value=ColorGrade()}) {Text("Reset color",fontSize=12.sp)}
}
@Composable internal fun ColorToneWheels(settings:MutableState<ClipSettings>) {
    val currentSettingsState by rememberUpdatedState(settings)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        listOf("Lift","Gamma","Gain").forEachIndexed {index,name->
            val tone=listOf(.2f,.5f,.8f)[index]
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                val latest by rememberUpdatedState(settings.value.curves)
                Canvas(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(index) {
                    detectDragGestures {change,_->
                        change.consume();val delta=change.position-Offset(size.width/2f,size.height/2f)
                        val hue=((atan2(delta.y,delta.x)*180/PI).toFloat()+360)%360
                        val saturation=(delta.getDistance()/(size.width/2f)).coerceIn(0f,1f)
                        val rgb=android.graphics.Color.HSVToColor(floatArrayOf(hue,saturation,1f))
                        val r=(rgb shr 16 and 255)/255f;val g=(rgb shr 8 and 255)/255f;val b=(rgb and 255)/255f;val average=(r+g+b)/3
                        fun adjust(points:List<CurvePoint>,offset:Float)= (points.filterNot {abs(it.x-tone)<.03f}+CurvePoint(tone,(tone+offset*.25f).coerceIn(0f,1f))).sortedBy {it.x}
                        currentSettingsState.value=currentSettingsState.value.copy(curves=latest.copy(red=adjust(latest.red,r-average),green=adjust(latest.green,g-average),blue=adjust(latest.blue,b-average)))
                    }
                }) {
                    val colors=listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red)
                    drawCircle(Brush.sweepGradient(colors));drawCircle(PanelBackground,radius=size.minDimension*.38f)
                    val curves=settings.value.curves
                    val r=curves.red.mapColor(tone)-tone;val b=curves.blue.mapColor(tone)-tone
                    drawCircle(TextPrimary,radius=3.dp.toPx(),center=center+Offset(r*size.width,b*size.height))
                }
                Text(name,color=TextSecondary,fontSize=10.sp,modifier=Modifier.padding(top=5.dp))
            }
        }
    }
}

@Composable private fun AudioInspector(clip:Clip,track:Track?,playhead:TimeRational,settings:MutableState<ClipSettings>,volume:MutableState<Float>,onMute:()->Unit,tab:String) {
    if(tab=="Automation") {AnimationEditor(settings.value,clip,playhead,TrackType.Audio) {settings.value=it};return}
    StudioPanel(if(tab=="Mixer") "Track Mixer" else "$tab / ${clip.name}",Modifier.fillMaxWidth()) {
        InspectorSlider("Gain",if(volume.value<=0) -60f else (20*log10(volume.value)).coerceAtLeast(-60f),-60f..12.0412f,"dB") {volume.value=if(it<=-60) 0f else 10f.pow(it/20)}
        InspectorSlider("Fade In",settings.value.fadeInSeconds,0f..minOf(10f,clip.duration().toSeconds().toFloat()),"s") {settings.value=settings.value.copy(fadeInSeconds=it)}
        InspectorSlider("Fade Out",settings.value.fadeOutSeconds,0f..minOf(10f,clip.duration().toSeconds().toFloat()),"s") {settings.value=settings.value.copy(fadeOutSeconds=it)}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(track?.isMuted==true,onMute,label={Text("Mute",fontSize=10.sp)},leadingIcon={Icon(Icons.Default.VolumeOff,null,Modifier.size(15.dp))})

        }
        ToggleSetting("Preserve pitch",settings.value.preservePitch) {settings.value=settings.value.copy(preservePitch=it)}
    }

}

@Composable private fun MotionOverview(settings:ClipSettings,clip:Clip,playhead:TimeRational) {
    StudioPanel("Graph overview",Modifier.fillMaxWidth()) {
        val duration=clip.duration().toSeconds().coerceAtLeast(.001)
        Canvas(Modifier.fillMaxWidth().height(100.dp).background(SlateDark)) {
            repeat(9) {i->val x=size.width*i/8;drawLine(PanelBorder,Offset(x,0f),Offset(x,size.height),1f)}
            repeat(5) {i->val y=size.height*i/4;drawLine(PanelBorder,Offset(0f,y),Offset(size.width,y),1f)}
            listOf(AnimatedProperty.PositionX,AnimatedProperty.PositionY,AnimatedProperty.Zoom).forEachIndexed {index,property->
                val keys=settings.animation.firstOrNull {it.property==property}?.keys.orEmpty()
                if(keys.isNotEmpty()) {
                    val min=minOf(0f,keys.minOf {it.value});val max=maxOf(1f,keys.maxOf {it.value});val path=Path()
                    for(i in 0..100) {val value=keys.evaluate(settings.animationOffsetSeconds+duration*i/100,0f);val x=size.width*i/100;val y=size.height*(1-(value-min)/(max-min));if(i==0) path.moveTo(x,y) else path.lineTo(x,y)}
                    drawPath(path,listOf(Color(0xFFFF5B63),Color(0xFF3BCB74),Color(0xFF7B6DFF))[index],style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                }
            }
            val x=((playhead-clip.placement.timelineIn).toSeconds()/duration).toFloat().coerceIn(0f,1f)*size.width
            drawLine(AccentAmber,Offset(x,0f),Offset(x,size.height),2.dp.toPx())
        }
    }
}
