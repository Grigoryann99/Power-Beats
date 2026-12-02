package com.powerbeats.feature.editor

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*

@Composable internal fun LayerBlendControls(settings:MutableState<ClipSettings>) {
    var menu by remember {mutableStateOf(false)}
    val s=settings.value
    Text("Blend",color=TextPrimary,fontSize=14.sp)
    Box {
        OutlinedButton(onClick={menu=true},modifier=Modifier.fillMaxWidth()){Text("Blend mode · ${s.blendMode.label}")}
        DropdownMenu(menu,{menu=false},modifier=Modifier.heightIn(max=320.dp)) {
            LayerBlendMode.entries.forEach {mode->DropdownMenuItem(text={Text(mode.label,color=if(s.blendMode==mode)BrandCyan else TextPrimary)},
                onClick={settings.value=settings.value.copy(blendMode=mode);menu=false})}
        }
    }
    InspectorSlider("Layer opacity",s.blendOpacity*100,0f..100f,"%") {settings.value=settings.value.copy(blendOpacity=it/100)}
    TextButton(onClick={settings.value=settings.value.copy(blendMode=LayerBlendMode.Normal,blendOpacity=1f)}) {
        Icon(Icons.Default.RestartAlt,null,Modifier.size(16.dp));Spacer(Modifier.width(5.dp));Text("Reset blend")
    }
}
