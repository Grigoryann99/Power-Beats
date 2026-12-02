package com.powerbeats.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.ui.components.StudioSection
import com.powerbeats.core.ui.theme.*

@Composable
internal fun FocusedEditorShell(name:String,section:StudioSection,toolName:String,toolOpen:Boolean,fullscreen:Boolean,
    hasClip:Boolean,enabled:Boolean,onBack:()->Unit,onCloseTool:()->Unit,
    onExport:()->Unit,onPlayback:()->Unit,onTool:(String)->Unit,
    preview: @Composable (Modifier) -> Unit,
    timeline: @Composable (Modifier) -> Unit,
    inspector: @Composable (Modifier) -> Unit,audioClip:Boolean=false,textClip:Boolean=false,isSubtitle:Boolean=false,adjustmentClip:Boolean=false,captionsOpen:Boolean=false) {
    // Move the same preview/timeline composition between layouts instead of recreating players and scroll state.
    val latestPreview by rememberUpdatedState(preview)
    val latestTimeline by rememberUpdatedState(timeline)
    val latestInspector by rememberUpdatedState(inspector)
    val previewContent=remember {movableContentOf<Modifier> {latestPreview(it)}}
    val timelineContent=remember {movableContentOf<Modifier> {latestTimeline(it)}}
    val inspectorContent=remember {movableContentOf<Modifier> {latestInspector(it)}}
    var expanded by remember(toolOpen,section,toolName) {mutableStateOf(false)}
    val basic=when {
        !hasClip->listOf("Media","Audio","Text","Captions","More")
        isSubtitle->listOf("Style","Edit","Transform","Curves","Delete")
        textClip->listOf("Edit","Style","Transform","Curves","Delete")
        audioClip->listOf("Split","Volume","Audio FX","Beats","More")
        adjustmentClip->listOf("Transform","Curves","Color","Effects","More")
        else->listOf("Split","Speed","Text","Captions","More")
    }
    val advanced=when {
        !hasClip->listOf("Media","Audio","Text","Captions")
        isSubtitle->listOf("Style","Edit","Transform","Curves","Timing","Delete")
        audioClip->listOf("Volume","Audio FX","Beats","Curves","Speed")
        textClip->listOf("Edit","Style","Shadow","Transform","Curves","Blend","Timing")
        adjustmentClip->listOf("Transform","Curves","Color","Effects","Blend")
        else->listOf("Transform","Curves","Color","Effects","AI","Captions","Volume","Audio FX","Beats","Blend","Speed","Crop")
    }
    val extras=advanced.filterNot {it in basic}+when {
        isSubtitle->listOf("Add text","Duplicate","Timing","More")
        textClip->listOf("Add text","Split","Duplicate","More")
        audioClip->listOf("Text","Duplicate","Delete","Media")
        hasClip->listOf("Extract audio","Adjustment layer","Duplicate","Delete","Media","Audio")
        else->emptyList()
    }
    val title=when(section) {StudioSection.Motion->"Motion / Curves";StudioSection.Color->"Color correction";StudioSection.Export->"Export";else->toolName}
    val exportPage=section==StudioSection.Export
    BoxWithConstraints(Modifier.fillMaxSize().background(SlateDark)) {
        val wide=maxWidth>maxHeight
        val body=(maxHeight.value-52f-if(!toolOpen&&!fullscreen)64f else 0f).coerceAtLeast(1f)
        val timelineHeight=if(wide) {
            if(expanded)minOf(64f,body*.20f) else (body*.32f).coerceIn(88f,160f)
        } else if(expanded||body<440f)minOf(80f,body*.18f) else (body*.18f).coerceIn(92f,132f)
        val previewHeight=if(captionsOpen)minOf(body*.43f,320f)else if(toolOpen) {
            if(expanded||body<440f)minOf(104f,body*.24f) else (body*.34f).coerceIn(112f,280f)
        } else minOf(body*.70f,(body-132f).coerceAtLeast(body*.5f))
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=if(exportPage)onCloseTool else onBack,enabled=enabled,modifier=Modifier.size(44.dp)){Icon(Icons.Default.ArrowBack,if(exportPage)"Back to editor" else "Projects",Modifier.size(22.dp))}
                Text(if(exportPage)"Export" else name,color=TextPrimary,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f).padding(horizontal=6.dp))
                if(exportPage)Text("MP4",color=TextSecondary,fontSize=12.sp,modifier=Modifier.padding(horizontal=12.dp))
                else {
                IconButton(onClick=onPlayback,modifier=Modifier.size(44.dp)){Icon(Icons.Default.Settings,"Settings",Modifier.size(21.dp))}
                Button(onClick=onExport,enabled=enabled,contentPadding=PaddingValues(0.dp),shape=RoundedCornerShape(12.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=Color.Transparent,contentColor=Color.White),modifier=Modifier.height(36.dp)) {
                    Box(Modifier.background(Brush.horizontalGradient(listOf(AccentAmber,BrandPink))).padding(horizontal=15.dp,vertical=9.dp)) {Text("Export",fontSize=12.sp)}
                }
                }
            }
            if(fullscreen&&!exportPage) previewContent(Modifier.weight(1f).fillMaxWidth())
            else {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if(exportPage) {
                        if(wide)Row(Modifier.fillMaxSize()) {
                            previewContent(Modifier.weight(.42f).fillMaxHeight())
                            inspectorContent(Modifier.weight(.58f).fillMaxHeight())
                        } else {
                            previewContent(Modifier.fillMaxWidth().height((body*.26f).coerceIn(128f,192f).dp))
                            inspectorContent(Modifier.weight(1f).fillMaxWidth())
                        }
                    } else if(wide) {
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            previewContent(Modifier.weight(if(toolOpen).58f else 1f).fillMaxHeight())
                            if(toolOpen)Column(Modifier.weight(.42f).fillMaxHeight().background(PanelBackground)) {
                                if(!captionsOpen)FocusedPanelHeader(title,advanced,onTool,onCloseTool,enabled,expanded,{expanded=!expanded})
                                inspectorContent(Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                        HorizontalDivider(color=PanelBorder.copy(alpha=.45f))
                        timelineContent(Modifier.fillMaxWidth().height(if(captionsOpen)40.dp else timelineHeight.dp))
                    } else if(toolOpen) {
                        previewContent(Modifier.fillMaxWidth().height(previewHeight.dp))
                        timelineContent(Modifier.fillMaxWidth().height(if(captionsOpen)40.dp else timelineHeight.dp))
                        if(!captionsOpen)FocusedPanelHeader(title,advanced,onTool,onCloseTool,enabled,expanded,{expanded=!expanded})
                        inspectorContent(Modifier.weight(1f).fillMaxWidth())
                    } else {
                        previewContent(Modifier.fillMaxWidth().height(previewHeight.dp))
                        HorizontalDivider(color=PanelBorder.copy(alpha=.45f))
                        timelineContent(Modifier.weight(1f).fillMaxWidth())
                    }
                }
                if(!toolOpen) {
                    HorizontalDivider(color=PanelBorder.copy(alpha=.45f))
                    Row(Modifier.fillMaxWidth().height(64.dp).background(PanelBackground),verticalAlignment=Alignment.CenterVertically) {
                        basic.forEach {action->
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                var menu by remember {mutableStateOf(false)}
                                MinimalToolAction(action,toolIcon(action),enabled&&(hasClip||action in listOf("Media","Audio","Text","Captions","More")),
                                    {if(action=="More")menu=true else onTool(action)})
                                if(action=="More")DropdownMenu(menu,{menu=false},modifier=Modifier.heightIn(max=420.dp)) {
                                    extras.distinct().forEach {extra->DropdownMenuItem(text={Text(extra)},leadingIcon={Icon(toolIcon(extra),null,Modifier.size(19.dp))},
                                        onClick={menu=false;onTool(extra)},enabled=enabled)}
                                    HorizontalDivider()
                                    DropdownMenuItem(text={Text("Timeline tools")},onClick={menu=false;onTool("More")})
                                    DropdownMenuItem(text={Text("Settings")},onClick={menu=false;onPlayback()})
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun toolIcon(name:String):ImageVector=when(name) {
    "Split"->Icons.Default.ContentCut;"Volume"->Icons.Default.VolumeUp;"Audio"->Icons.Default.MusicNote
    "Audio FX"->Icons.Default.GraphicEq;"Beats"->Icons.Default.Flag;"Speed"->Icons.Default.Speed
    "Color"->Icons.Default.Palette;"Curves"->Icons.Default.ShowChart
    "Transform"->Icons.Default.OpenWith;"Crop"->Icons.Default.Crop
    "Captions"->Icons.Default.ClosedCaption;"Text"->Icons.Default.TextFields;"Add text"->Icons.Default.PostAdd;"Style"->Icons.Default.TextFormat
    "Edit"->Icons.Default.Edit;"Shadow"->Icons.Default.Tonality;"Timing"->Icons.Default.Schedule
    "Blend"->Icons.Default.Layers;"Duplicate"->Icons.Default.ContentCopy
    "Delete"->Icons.Default.DeleteOutline;"Media"->Icons.Default.VideoLibrary
    "AI"->Icons.Default.AutoAwesome;"More"->Icons.Default.MoreHoriz
    "Effects"->Icons.Default.AutoFixHigh;"Extract audio"->Icons.Default.AudioFile
    "Adjustment layer"->Icons.Default.Tune
    else->Icons.Default.HelpOutline
}

@Composable private fun MinimalToolAction(label:String,icon:ImageVector,enabled:Boolean,click:()->Unit) {
    TextButton(onClick=click,enabled=enabled,modifier=Modifier.fillMaxSize(),shape=RoundedCornerShape(0.dp),contentPadding=PaddingValues(0.dp)) {
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Icon(icon,null,Modifier.size(22.dp),tint=if(enabled)TextPrimary else TextDisabled)
            Text(label,fontSize=11.sp,maxLines=1,color=if(enabled)TextPrimary else TextDisabled)
        }
    }
}

@Composable private fun FocusedPanelHeader(title:String,tools:List<String>,onTool:(String)->Unit,close:()->Unit,enabled:Boolean,
    expanded:Boolean=false,onExpand:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().height(44.dp).background(PanelBackground).padding(start=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            var menu by remember {mutableStateOf(false)}
            TextButton(onClick={menu=true},enabled=enabled,contentPadding=PaddingValues(horizontal=6.dp)) {
                Text(title,color=TextPrimary,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
                Icon(Icons.Default.ExpandMore,null,Modifier.size(18.dp),tint=TextSecondary)
            }
            DropdownMenu(menu,{menu=false}) {tools.forEach {tool->DropdownMenuItem(text={Text(tool)},
                leadingIcon={Icon(toolIcon(tool),null,Modifier.size(19.dp))},onClick={menu=false;onTool(tool)})}}
        }
        if(onExpand!=null)IconButton(onClick=onExpand,modifier=Modifier.size(44.dp)) {
            Icon(if(expanded)Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,if(expanded)"Restore preview size" else "Expand controls",Modifier.size(20.dp))
        }
        IconButton(onClick=close,enabled=enabled,modifier=Modifier.size(44.dp)){Icon(Icons.Default.Check,"Done",Modifier.size(21.dp),tint=AccentAmber)}
    }
}

@Composable internal fun PrecisionDialog(title:String,fields:List<Pair<String,Double>>,onDismiss:()->Unit,onSave:(List<Double>)->Boolean) {
    val text=remember {mutableStateListOf(*fields.map {java.lang.String.format(java.util.Locale.US,"%.3f",it.second)}.toTypedArray())}
    var error by remember {mutableStateOf(false)}
    AlertDialog(onDismissRequest=onDismiss,title={Text(title)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        fields.forEachIndexed {i,field->OutlinedTextField(text[i],{text[i]=it;error=false},label={Text(field.first)},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))}
        if(error)Text("Enter finite values within the allowed range.",color=MaterialTheme.colorScheme.error)
    }},confirmButton={TextButton(onClick={val values=text.map {it.toDoubleOrNull()};if(values.all {it!=null&&it.isFinite()}&&onSave(values.filterNotNull()))onDismiss() else error=true}){Text("Done")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}
