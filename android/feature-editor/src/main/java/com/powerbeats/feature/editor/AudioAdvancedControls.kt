package com.powerbeats.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*
import kotlin.math.*

@Composable
internal fun AudioEffectControls(clip:Clip,settings:MutableState<ClipSettings>) {
    var effect by rememberSaveable(clip.id){mutableStateOf("Reverb")}
    val fx=settings.value.audioEffects
    fun update(value:AudioEffectsSettings){settings.value=settings.value.copy(audioEffects=value)}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text("Audio FX",color=TextPrimary,modifier=Modifier.weight(1f))
        TextButton(onClick={update(AudioEffectsSettings())}){Text("Reset")}
        Switch(checked=!fx.bypass,onCheckedChange={update(fx.copy(bypass=!it))})
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        listOf("Reverb","Echo","High-pass","Low-pass").forEach {name->
            val enabled=when(name){"Reverb"->fx.reverbEnabled;"Echo"->fx.echoEnabled;"High-pass"->fx.highPassEnabled;else->fx.lowPassEnabled}
            FilterChip(effect==name,{effect=name},label={Text(name,fontSize=12.sp)},
                leadingIcon=if(enabled){{Icon(Icons.Default.Check,null,Modifier.size(14.dp),tint=BrandCyan)}}else null)
        }
    }
    val enabled=when(effect){"Reverb"->fx.reverbEnabled;"Echo"->fx.echoEnabled;"High-pass"->fx.highPassEnabled;else->fx.lowPassEnabled}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(effect,color=TextPrimary,modifier=Modifier.weight(1f))
        Switch(enabled,onCheckedChange={on->update(when(effect){
            "Reverb"->fx.copy(reverbEnabled=on)
            "Echo"->fx.copy(echoEnabled=on)
            "High-pass"->fx.copy(highPassEnabled=on,highPassHz=if(on&&fx.lowPassEnabled)min(fx.highPassHz,fx.lowPassHz-1)else fx.highPassHz)
            else->fx.copy(lowPassEnabled=on,lowPassHz=if(on&&fx.highPassEnabled)max(fx.lowPassHz,fx.highPassHz+1)else fx.lowPassHz)
        })})
    }
    if(enabled)when(effect) {
        "Reverb"->{
            AudioValue("Room size",fx.reverbRoomSize*100,0f..100f,"%") {update(fx.copy(reverbRoomSize=it/100))}
            AudioValue("Decay",fx.reverbDecaySeconds,.2f..6f,"s") {update(fx.copy(reverbDecaySeconds=it))}
            AudioValue("Damping",fx.reverbDamping*100,0f..95f,"%") {update(fx.copy(reverbDamping=it/100))}
            AudioValue("Pre-delay",fx.reverbPreDelayMs,0f..150f,"ms") {update(fx.copy(reverbPreDelayMs=it))}
            AudioValue("Wet mix",fx.reverbMix*100,0f..100f,"%") {update(fx.copy(reverbMix=it/100))}
        }
        "Echo"->{
            AudioValue("Delay",fx.echoDelayMs,20f..1500f,"ms") {update(fx.copy(echoDelayMs=it))}
            AudioValue("Feedback",fx.echoFeedback*100,0f..90f,"%") {update(fx.copy(echoFeedback=it/100))}
            AudioValue("Wet mix",fx.echoMix*100,0f..100f,"%") {update(fx.copy(echoMix=it/100))}
        }
        else->{
            val high=effect=="High-pass"
            val range=if(high)20f..(if(fx.lowPassEnabled)min(19999f,fx.lowPassHz-1)else 19999f)
                else (if(fx.highPassEnabled)max(21f,fx.highPassHz+1)else 21f)..20000f
            AudioValue("Cutoff",if(high)fx.highPassHz else fx.lowPassHz,range,"Hz",logarithmic=true) {
                update(if(high)fx.copy(highPassHz=it)else fx.copy(lowPassHz=it))
            }
            AudioValue("Resonance Q",if(high)fx.highPassQ else fx.lowPassQ,.3f..2f,"") {
                update(if(high)fx.copy(highPassQ=it)else fx.copy(lowPassQ=it))
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Slope",color=TextSecondary,fontSize=12.sp)
                listOf(12,24).forEach {db->FilterChip(fx.filterSlopeDb==db,{update(fx.copy(filterSlopeDb=db))},label={Text("$db dB/oct",fontSize=12.sp)})}
            }
        }
    }
}

/** Log frequency slider plus direct numeric entry; compact enough for either orientation. */
@Composable private fun AudioValue(label:String,value:Float,range:ClosedFloatingPointRange<Float>,unit:String,
    logarithmic:Boolean=false,onChange:(Float)->Unit) {
    var precision by remember {mutableStateOf(false)}
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(label,color=TextSecondary,fontSize=12.sp,modifier=Modifier.weight(1f))
            TextButton(onClick={precision=true},contentPadding=PaddingValues(horizontal=8.dp,vertical=0.dp),modifier=Modifier.height(30.dp)) {
                Text(String.format(java.util.Locale.US,if(unit=="Hz"||unit=="ms")"%.0f %s" else "%.2f %s",value,unit),fontSize=12.sp)
            }
        }
        val start=if(logarithmic)log10(range.start)else range.start
        val end=if(logarithmic)log10(range.endInclusive)else range.endInclusive
        Slider(if(end<=start)0f else if(logarithmic)log10(value.coerceIn(range.start,range.endInclusive))else value.coerceIn(range.start,range.endInclusive),
            onValueChange={onChange((if(logarithmic)10f.pow(it)else it).coerceIn(range.start,range.endInclusive))},enabled=end>start,
            valueRange=if(end>start)start..end else 0f..1f,modifier=Modifier.fillMaxWidth().height(28.dp))
    }
    if(precision)PrecisionDialog("$label $unit",listOf(label to value.toDouble()),{precision=false}) {values->
        val entered=values.single().toFloat()
        if(entered.isFinite()&&entered in range){onChange(entered);precision=false;true}else false
    }
}

@Composable
internal fun AudioBeatControls(clip:Clip,playhead:TimeRational,progress:BeatScanProgress?,onAnalyze:(Float)->Unit,
    onCancel:()->Unit,onClear:()->Unit,onSeek:(TimeRational)->Unit) {
    var sensitivity by rememberSaveable(clip.id){mutableFloatStateOf(.5f)}
    val beats=remember(clip.beatAnalysis,clip.trimRange,clip.settings.reverse,clip.speedMultiplier,clip.placement){clip.beatTimelineSeconds()}
    Text("Auto Beat",color=TextPrimary)
    if(progress==null)AudioValue("Sensitivity",sensitivity*100,0f..100f,"%") {sensitivity=it/100}
    if(progress!=null) {
        Text(if(progress.clipId==clip.id)"Analyzing ${(progress.fraction*100).toInt()}%" else "Analyzing another clip",color=TextSecondary,fontSize=12.sp)
        LinearProgressIndicator(progress={progress.fraction},modifier=Modifier.fillMaxWidth())
        OutlinedButton(onClick=onCancel,modifier=Modifier.fillMaxWidth()){Text("Cancel analysis")}
    }else Button(onClick={onAnalyze(sensitivity)},modifier=Modifier.fillMaxWidth()) {
        Icon(Icons.Default.GraphicEq,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp))
        Text(if(clip.beatAnalysis==null)"Detect beats"else "Analyze again")
    }
    clip.beatAnalysis?.let {result->
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("${beats.size} marks",color=BrandCyan,modifier=Modifier.weight(1f))
            result.bpm?.let {Text("≈ ${(it*clip.speedMultiplier).roundToInt()} BPM",color=TextSecondary,fontSize=12.sp)}
        }
        if(beats.isEmpty())Text("No clear beats found. Try a more rhythmic section or higher sensitivity.",color=TextSecondary,fontSize=12.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val previous=beats.lastOrNull {it<playhead.toSeconds()-.025}
            val next=beats.firstOrNull {it>playhead.toSeconds()+.025}
            OutlinedButton(onClick={previous?.let {onSeek(TimeRational.fromSeconds(it))}},enabled=previous!=null,modifier=Modifier.weight(1f)){Text("Previous",fontSize=12.sp)}
            OutlinedButton(onClick={next?.let {onSeek(TimeRational.fromSeconds(it))}},enabled=next!=null,modifier=Modifier.weight(1f)){Text("Next",fontSize=12.sp)}
            IconButton(onClick=onClear,enabled=progress==null){Icon(Icons.Default.DeleteOutline,"Clear beat marks")}
        }
    }
}
