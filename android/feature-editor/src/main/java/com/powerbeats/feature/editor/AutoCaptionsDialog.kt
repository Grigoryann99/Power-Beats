package com.powerbeats.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.TextOverlayRenderer
import com.powerbeats.core.ui.theme.*

/** Inline lower panel keeps the same player visible in portrait and landscape. */
@Composable internal fun AutoCaptionsPanel(project:Project,selected:Clip?,viewModel:EditorViewModel,modifier:Modifier,
    onSample:(ClipSettings)->Unit,onDismiss:()->Unit,onCreated:()->Unit) {
    val state by viewModel.captionGeneration.collectAsStateWithLifecycle()
    val sources=remember(project.tracks,project.assets) {project.tracks.filter {it.trackType==TrackType.Video&&!it.isLocked}
        .flatMap {it.clips}.filter {clip->project.assets.any {it.id==clip.assetId&&it.hasAudio}}}
    var sourceId by rememberSaveable(project.id) {mutableStateOf(sources.firstOrNull {it.id==(selected?.parentClipId?:selected?.id)}?.id?:sources.firstOrNull()?.id)}
    val source=sources.firstOrNull {it.id==sourceId}
    var sourceMenu by remember {mutableStateOf(false)}
    var page by rememberSaveable {mutableStateOf("Captions")}
    var style by rememberSaveable {mutableStateOf(CaptionStyle.Clean)}
    var layout by rememberSaveable {mutableStateOf("Single line")}
    var count by rememberSaveable {mutableIntStateOf(5)}
    var uppercase by rememberSaveable {mutableStateOf(false)}
    var punctuation by rememberSaveable {mutableStateOf(false)}
    var replace by rememberSaveable {mutableStateOf(true)}
    var insertWhenReady by rememberSaveable {mutableStateOf(false)}
    var cues by remember(state.result) {mutableStateOf(state.result?.cues.orEmpty())}
    val options=CaptionOptions(if(layout=="Word by word")1 else count,layout=="Two lines",uppercase,punctuation)
    fun formattedCues():List<CaptionCue> {
        val result=state.result?:return emptyList()
        val duration=state.source?.trimRange?.duration()?.toSeconds()?:return result.cues
        return if(result.words.isNotEmpty())captionsFromWords(result.words,duration,options)else result.cues
    }
    fun add(captions:List<CaptionCue>) {if(viewModel.applyCaptions(captions,style,replace))onCreated()}
    LaunchedEffect(style,options) {
        val sample=if(options.uppercase)"MAKE EVERY WORD COUNT"else "Make every word count"
        onSample(style.settings(if(options.multiline)sample.replace("word count","\nword count").replace("WORD COUNT","\nWORD COUNT")else sample))
    }
    LaunchedEffect(state.running,state.status,state.result,state.error) {
        if(!state.running&&insertWhenReady) {
            insertWhenReady=false
            if(state.status=="Ready"&&state.result!=null&&state.error==null)add(formattedCues())
        }
    }
    BackHandler {if(page!="Captions")page="Captions"else {viewModel.cancelCaptions();onDismiss()}}
    Surface(modifier,shape=RoundedCornerShape(topStart=18.dp,topEnd=18.dp),color=PanelBackground) {
        Column(Modifier.fillMaxSize().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Box(Modifier.padding(top=7.dp).size(32.dp,3.dp).background(TextDisabled,RoundedCornerShape(2.dp)).align(Alignment.CenterHorizontally))
            Row(Modifier.fillMaxWidth().height(40.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={if(page!="Captions")page="Captions"else {viewModel.cancelCaptions();onDismiss()}},modifier=Modifier.size(36.dp)){
                    Icon(if(page=="Captions")Icons.Default.Close else Icons.Default.ArrowBack,if(page=="Captions")"Close captions"else "Back",Modifier.size(20.dp))}
                Text(when(page){"Styles"->"Caption styles";"Controls"->"Transcription controls";"Review"->"Edit captions";else->"Captions"},modifier=Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                if(state.result!=null&&!state.running)TextButton(onClick={page="Review";cues=formattedCues()}){Text("Edit",fontSize=12.sp)}
            }
            state.error?.let {Text(it,color=MaterialTheme.colorScheme.error,fontSize=12.sp,modifier=Modifier.padding(vertical=4.dp))}
            if(state.running) {
                Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                    LinearProgressIndicator(progress={state.fraction},modifier=Modifier.fillMaxWidth())
                    Text("${(state.fraction*100).toInt()}% · ${state.status}",fontSize=12.sp,color=TextSecondary,modifier=Modifier.padding(top=10.dp))
                }
                OutlinedButton(onClick={insertWhenReady=false;viewModel.cancelCaptions()},modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)){Text("Cancel")}
            }else {
                when(page) {
                    "Styles"->{
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf("Single line","Two lines","Word by word").forEach {name->FilterChip(layout==name,{layout=name},label={Text(name,fontSize=11.sp)})}
                        }
                        LazyVerticalGrid(columns=GridCells.Fixed(2),modifier=Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(CaptionStyle.entries){item->CaptionStyleTile(item,style==item,options.multiline){style=item}}
                        }
                    }
                    "Controls"->{
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text("Words per caption",fontSize=12.sp,color=TextSecondary)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                listOf(3,4,5,6,8).forEach {value->FilterChip(count==value,{count=value;if(layout=="Word by word")layout="Single line"},label={Text("$value")})}
                            }
                            CaptionToggle("UPPERCASE",uppercase){uppercase=it}
                            CaptionToggle("Hide punctuation",punctuation){punctuation=it}
                            CaptionToggle("Replace previous auto captions",replace){replace=it}
                        }
                    }
                    "Review"->{
                        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(cues){index,cue->
                                Column {
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text(String.format(java.util.Locale.US,"%.2f – %.2f s",cue.start,cue.end),fontSize=11.sp,color=TextSecondary,modifier=Modifier.weight(1f))
                                        IconButton(onClick={cues=cues.filterIndexed {i,_->i!=index}},modifier=Modifier.size(30.dp)){Icon(Icons.Default.DeleteOutline,"Remove caption",Modifier.size(18.dp))}
                                    }
                                    OutlinedTextField(cue.text,{text->cues=cues.toMutableList().apply {set(index,cue.copy(text=text.take(1000)))}},modifier=Modifier.fillMaxWidth(),maxLines=3)
                                }
                            }
                        }
                    }
                    else->{
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Box {
                                CaptionRow(Icons.Default.ClosedCaption,"Generate from",source?.name?:"Choose video",enabled=sources.isNotEmpty()){sourceMenu=true}
                                DropdownMenu(sourceMenu,{sourceMenu=false},modifier=Modifier.heightIn(max=260.dp)) {
                                    sources.forEach {clip->DropdownMenuItem(text={Text(clip.name)},onClick={sourceId=clip.id;sourceMenu=false;viewModel.cancelCaptions()})}
                                }
                            }
                            CaptionRow(Icons.Default.Language,"Spoken language","English",false){}
                            CaptionRow(Icons.Default.TextFormat,"Styles",style.name){page="Styles"}
                            CaptionRow(Icons.Default.Tune,"Transcription controls",""){page="Controls"}
                            if(state.result!=null)CaptionRow(Icons.Default.Edit,"Edit completed captions","${state.result?.cues?.size}"){cues=formattedCues();page="Review"}
                        }
                    }
                }
                Button(onClick={if(state.result!=null)add(if(page=="Review")cues else formattedCues())else {sourceId?.let {insertWhenReady=true;page="Captions";viewModel.generateCaptions(it)}}},
                    enabled=source!=null&&(state.result==null||page!="Review"||cues.isNotEmpty()&&cues.all {it.text.isNotBlank()}),
                    modifier=Modifier.fillMaxWidth().padding(top=4.dp,bottom=8.dp),shape=RoundedCornerShape(10.dp)) {
                    Text(if(state.result!=null)"Add captions"else "Generate captions",fontSize=13.sp)
                }
            }
        }
    }
}

@Composable private fun CaptionRow(icon:ImageVector,title:String,value:String,enabled:Boolean=true,click:()->Unit) {
    Row(Modifier.fillMaxWidth().height(45.dp).clickable(enabled=enabled,onClick=click),verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,Modifier.size(19.dp),tint=TextSecondary)
        Text(title,fontSize=12.sp,modifier=Modifier.padding(start=10.dp).weight(1f))
        Text(value,fontSize=11.sp,color=TextSecondary,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=110.dp))
        if(enabled)Icon(Icons.Default.ChevronRight,null,Modifier.size(18.dp),tint=TextSecondary)
    }
}
@Composable private fun CaptionToggle(text:String,value:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(text,fontSize=12.sp,modifier=Modifier.weight(1f));Switch(value,onChange)
    }
}
@Composable private fun CaptionStyleTile(style:CaptionStyle,selected:Boolean,multiline:Boolean,click:()->Unit) {
    val context=LocalContext.current
    val sample=remember(style,multiline){style.settings(if(multiline)"Pick a\nstyle"else "Pick a style").copy(textSize=.23f,textY=.5f,
        textAppearance=style.settings("").textAppearance.copy(strokeWidth=.004f))}
    Column(Modifier.height(84.dp).background(SlateDark,RoundedCornerShape(10.dp)).border(if(selected)2.dp else 1.dp,
        if(selected)AccentAmber else PanelBorder,RoundedCornerShape(10.dp)).clickable(onClick=click)) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            TextOverlayRenderer.draw(context,drawContext.canvas.nativeCanvas,size.width.toInt(),size.height.toInt(),sample,0.0)
        }
        Text(style.name,fontSize=10.sp,color=TextSecondary,modifier=Modifier.align(Alignment.CenterHorizontally).padding(bottom=5.dp))
    }
}
