package com.powerbeats.feature.export

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MimeTypes
import com.powerbeats.core.media.*
import com.powerbeats.core.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ExportSettingsPanel(exportState:ExportState,onStart:(ExportConfiguration,String)->Unit,
    onCancel:()->Unit,portrait:Boolean,duration:Double,projectName:String,modifier:Modifier=Modifier) {
    var resolution by rememberSaveable {mutableStateOf("1080p")}
    var fps by rememberSaveable {mutableIntStateOf(30)}
    var bitrate by rememberSaveable {mutableFloatStateOf(12f)}
    var codec by rememberSaveable {mutableStateOf("H.264")}
    var ratio by rememberSaveable {mutableStateOf(if(portrait)"9:16" else "16:9")}
    var fileName by rememberSaveable {mutableStateOf(projectName)}
    var advanced by rememberSaveable {mutableStateOf(false)}
    val dimensions=when(resolution){"720p"->1280 to 720;"1440p"->2560 to 1440;"4K"->3840 to 2160;else->1920 to 1080}
    val output=when(ratio){"9:16"->dimensions.second to dimensions.first;"1:1"->dimensions.second to dimensions.second;"4:5"->dimensions.second to dimensions.second*5/4;else->dimensions}
    val config=ExportConfiguration(output.first,output.second,fps.toDouble(),bitrate.roundToInt()*1_000_000,if(codec=="HEVC")MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
    var validated by remember {mutableStateOf<Pair<ExportConfiguration,String?>?>(null)}
    LaunchedEffect(config) {
        delay(150)
        val issue=withContext(Dispatchers.Default){config.encodingError()}
        validated=config to issue
    }
    val checking=validated?.first!=config
    val issue=validated?.takeIf {it.first==config}?.second
    val running=exportState is ExportState.Progress||exportState is ExportState.Saving
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("${output.first} × ${output.second} · ≈ ${String.format(java.util.Locale.US,"%.0f",(bitrate+.192f)*duration/8)} MB",color=TextSecondary,fontSize=12.sp)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            ExportChoice("Resolution",resolution,listOf("720p","1080p","1440p","4K"),!running,Modifier.weight(1f)){resolution=it}
            ExportChoice("Frame rate","$fps fps",listOf(24,25,30,50,60).map {"$it fps"},!running,Modifier.weight(1f)){fps=it.substringBefore(" ").toInt()}
        }
        Column {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("Bitrate",color=TextPrimary,fontSize=13.sp,modifier=Modifier.weight(1f))
                Text("${bitrate.roundToInt()} Mbps",color=AccentAmber,fontSize=13.sp)
            }
            Slider(bitrate,{bitrate=it},valueRange=1f..120f,steps=118,enabled=!running,modifier=Modifier.fillMaxWidth().height(36.dp))
        }
        OutlinedTextField(fileName,{fileName=it.take(100)},label={Text("File name",fontSize=12.sp)},suffix={Text(".mp4",fontSize=12.sp)},singleLine=true,enabled=!running,modifier=Modifier.fillMaxWidth())
        TextButton(onClick={advanced=!advanced},contentPadding=PaddingValues(0.dp),modifier=Modifier.fillMaxWidth()) {
            Text("Advanced",color=TextPrimary,fontSize=13.sp,modifier=Modifier.weight(1f))
            Icon(if(advanced)Icons.Default.ExpandMore else Icons.Default.ChevronRight,null,Modifier.size(20.dp))
        }
        if(advanced) {
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                ExportChoice("Aspect ratio",ratio,listOf("9:16","16:9","1:1","4:5"),!running,Modifier.weight(1f)){ratio=it}
                ExportChoice("Codec",codec,listOf("H.264","HEVC"),!running,Modifier.weight(1f)){codec=it}
            }
            Text("MP4 · AAC audio",color=TextSecondary,fontSize=12.sp)
        }
        if(!running) {
            issue?.let {Text(it,color=MaterialTheme.colorScheme.error,fontSize=12.sp)}
            when(exportState) {
                is ExportState.Error->Text(exportState.message,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
                is ExportState.Completed->Text("Saved",color=SuccessGreen,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                ExportState.Cancelled->Text("Export cancelled",color=TextSecondary,fontSize=12.sp)
                else->Unit
            }
            Button(onClick={onStart(config,fileName.trim().ifBlank {"PowerBeats"})},enabled=!checking&&issue==null,
                modifier=Modifier.fillMaxWidth().height(48.dp)) {
                Text(if(checking)"Checking…" else if(exportState is ExportState.Completed)"Export again" else "Export video")
            }
        } else when(exportState) {
            is ExportState.Progress->{
                LinearProgressIndicator(progress={exportState.progressPercent.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text("${(exportState.progressPercent.coerceIn(0f,1f)*100).toInt()}%",fontSize=13.sp,color=AccentAmber,modifier=Modifier.weight(1f))
                    TextButton(onClick=onCancel){Text("Cancel")}
                }
            }
            ExportState.Saving->{LinearProgressIndicator(Modifier.fillMaxWidth());Text("Saving…",color=TextSecondary,fontSize=12.sp)}
            else->Unit
        }
    }
}

@Composable private fun ExportChoice(label:String,selected:String,options:List<String>,enabled:Boolean,modifier:Modifier=Modifier,onSelect:(String)->Unit) {
    var expanded by remember {mutableStateOf(false)}
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(label,color=TextSecondary,fontSize=12.sp)
        Box {
            OutlinedButton(onClick={expanded=true},enabled=enabled,modifier=Modifier.fillMaxWidth().height(44.dp),contentPadding=PaddingValues(horizontal=12.dp)) {
                Text(selected,fontSize=13.sp,modifier=Modifier.weight(1f))
                Icon(Icons.Default.ExpandMore,null,Modifier.size(18.dp))
            }
            DropdownMenu(expanded,{expanded=false}){options.forEach {option->DropdownMenuItem(text={Text(option)},onClick={onSelect(option);expanded=false})}}
        }
    }
}
