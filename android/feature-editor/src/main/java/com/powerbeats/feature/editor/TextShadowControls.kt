package com.powerbeats.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*

@Composable internal fun TextShadowControls(settings:MutableState<ClipSettings>) {
    val style=settings.value.textAppearance
    val s=style.shadowSettings
    var precision by remember {mutableStateOf(false)}
    fun update(value:TextShadowSettings){settings.value=settings.value.copy(textAppearance=style.copy(shadowSettings=value))}
    ToggleSetting("Shadow",style.shadow){settings.value=settings.value.copy(textAppearance=style.copy(shadow=it))}
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        listOf("Soft","Hard","Glow").forEach {name->
            OutlinedButton(onClick={
                val next=when(name) {
                    "Soft"->TextShadowSettings(opacity=.6f,blur=.2f,distance=.08f,angle=60f)
                    "Hard"->TextShadowSettings(opacity=.85f,blur=0f,distance=.15f,angle=45f)
                    else->TextShadowSettings(color=0xFF57DFFF.toInt(),opacity=.8f,blur=.3f,distance=0f,angle=0f,spread=.06f)
                }
                settings.value=settings.value.copy(textAppearance=style.copy(shadow=true,shadowSettings=next))
            }){Text(name,fontSize=12.sp)}
        }
    }
    if(style.shadow) {
        TextColorPicker("Shadow color",s.color){update(s.copy(color=it))}
        InspectorSlider("Opacity",s.opacity*100,0f..100f,"%"){update(s.copy(opacity=it/100))}
        InspectorSlider("Angle",s.angle,-180f..180f,"°"){update(s.copy(angle=it))}
        InspectorSlider("Distance",s.distance*100,0f..200f,"%"){update(s.copy(distance=it/100))}
        InspectorSlider("Softness",s.blur*100,0f..150f,"%"){update(s.copy(blur=it/100))}
        InspectorSlider("Spread",s.spread*100,0f..50f,"%"){update(s.copy(spread=it/100))}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={precision=true}){Text("Exact values",fontSize=12.sp)}
            TextButton(onClick={update(TextShadowSettings())}){Text("Reset shadow",fontSize=12.sp)}
        }
    }
    if(precision)PrecisionDialog("Shadow",listOf("Opacity, %" to s.opacity*100.0,"Angle, degrees" to s.angle.toDouble(),
        "Distance, %" to s.distance*100.0,"Softness, %" to s.blur*100.0,"Spread, %" to s.spread*100.0),{precision=false}) {values->
        val next=s.copy(opacity=(values[0]/100).toFloat(),angle=values[1].toFloat(),distance=(values[2]/100).toFloat(),
            blur=(values[3]/100).toFloat(),spread=(values[4]/100).toFloat())
        if(runCatching {next.validate()}.isSuccess){update(next);precision=false;true}else false
    }
}
