package com.powerbeats.feature.projects

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.StatFs
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.powerbeats.core.jni.*
import com.powerbeats.core.storage.ProjectEntity
import com.powerbeats.core.ui.components.*
import com.powerbeats.core.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ProjectsListScreen(projects:List<ProjectEntity>,onOpenProject:(String)->Unit,onCreateNewProject:()->Unit,
    modifier:Modifier=Modifier,onRenameProject:(String,String)->Unit={_,_->},onDuplicateProject:(String)->Unit={},
    onDeleteProject:(String)->Unit={},onImportMedia:()->Unit={},busy:Boolean=false) {
    val context=LocalContext.current
    var search by rememberSaveable {mutableStateOf("")}
    var searchOpen by rememberSaveable {mutableStateOf(false)}
    var sortByName by rememberSaveable {mutableStateOf(false)}
    var manage by remember {mutableStateOf<ProjectEntity?>(null)}
    var action by remember {mutableStateOf("")}
    var name by remember {mutableStateOf("")}
    var showSettings by remember {mutableStateOf(false)}
    val snapping=rememberTimelineSnapping()
    val metadata by produceState<Map<String,Project>>(emptyMap(),projects) {
        value=withContext(Dispatchers.IO) {projects.mapNotNull {entity->
            runCatching {entity.id to Gson().fromJson(File(entity.projectFilePath).readText(),Project::class.java)}.getOrNull()
        }.toMap()}
    }
    val imported=remember(metadata,search) {metadata.values.flatMap {it.assets}.distinctBy {it.uri}.filter {it.displayName.contains(search,true)}}
    val filtered=remember(projects,search,sortByName) {
        projects.filter {it.name.contains(search,true)}.let {if(sortByName)it.sortedBy {p->p.name.lowercase()}else it.sortedByDescending {p->p.modifiedAt}}
    }
    val storage=remember(showSettings,projects) {StatFs(context.filesDir.absolutePath)}
    val used=storage.totalBytes-storage.availableBytes
    fun gb(bytes:Long)=String.format(java.util.Locale.US,"%.1f",bytes/1_073_741_824.0)
    manage?.let {project->AlertDialog(onDismissRequest={manage=null},title={Text(if(action=="delete")"Delete project?" else "Rename project")},text={
        if(action=="delete")Text("Delete “${project.name}”? Original media files are kept.")
        else OutlinedTextField(name,{name=it},singleLine=true,label={Text("Project name")})
    },confirmButton={TextButton(onClick={if(action=="delete")onDeleteProject(project.id)else onRenameProject(project.id,name.trim());manage=null},
        enabled=!busy&&(action=="delete"||name.isNotBlank()&&name.trim().length<=100)){Text(if(action=="delete")"Delete" else "Save")}},
        dismissButton={TextButton(onClick={manage=null}){Text("Cancel")}})}
    if(showSettings)AlertDialog(onDismissRequest={showSettings=false},title={Text("Settings")},text={
        Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            TimelineSnappingSetting(snapping.value){snapping.value=it}
            Text("Sort projects",fontWeight=FontWeight.SemiBold)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(!sortByName,{sortByName=false},label={Text("Last edited")})
                FilterChip(sortByName,{sortByName=true},label={Text("Name")})
            }
            HorizontalDivider(color=PanelBorder)
            Text("Storage",fontWeight=FontWeight.SemiBold)
            Text("${gb(used)} GB of ${gb(storage.totalBytes)} GB used",color=TextSecondary,fontSize=12.sp)
            LinearProgressIndicator(progress={(used.toDouble()/storage.totalBytes.coerceAtLeast(1)).toFloat()},modifier=Modifier.fillMaxWidth().height(4.dp))
            Text("${projects.size} local projects",color=TextSecondary,fontSize=12.sp)
        }
    },confirmButton={TextButton(onClick={showSettings=false}){Text("Done")}})
    BoxWithConstraints(modifier.fillMaxSize().background(SlateDark).safeDrawingPadding()) {
        val wide=maxWidth>maxHeight
        Column(Modifier.fillMaxSize().padding(horizontal=20.dp)) {
            Row(Modifier.fillMaxWidth().height(64.dp),verticalAlignment=Alignment.CenterVertically) {
                StudioBrand()
                Spacer(Modifier.weight(1f))
                IconButton(onClick={searchOpen=!searchOpen;if(!searchOpen)search=""}){Icon(if(searchOpen)Icons.Default.Close else Icons.Default.Search,"Search projects and media",Modifier.size(23.dp))}
                IconButton(onClick={showSettings=true}){Icon(Icons.Default.Settings,"Settings",Modifier.size(22.dp))}
            }
            if(searchOpen)OutlinedTextField(search,{search=it},singleLine=true,placeholder={Text("Search projects and media",fontSize=13.sp)},
                modifier=Modifier.fillMaxWidth().padding(bottom=10.dp),leadingIcon={Icon(Icons.Default.Search,null,Modifier.size(20.dp))})
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            val projectHeader:@Composable ()->Unit={
                Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Projects",color=TextPrimary,fontSize=23.sp,fontWeight=FontWeight.SemiBold)
                        Text("${filtered.size} ${if(filtered.size==1)"project" else "projects"}",color=TextSecondary,fontSize=12.sp)
                    }
                    Button(onClick=onCreateNewProject,enabled=!busy,contentPadding=PaddingValues(horizontal=14.dp),modifier=Modifier.height(40.dp)) {
                        Icon(Icons.Default.Add,null,Modifier.size(18.dp));Spacer(Modifier.width(5.dp));Text("New project",fontSize=12.sp)
                    }
                }
            }
            val projectRow:@Composable (ProjectEntity)->Unit={entity->
                CompactProjectRow(entity,metadata[entity.id],!busy,{onOpenProject(entity.id)},
                    {manage=entity;action="rename";name=entity.name},{onDuplicateProject(entity.id)},{manage=entity;action="delete"})
            }
            val emptyProjects:@Composable ()->Unit={
                Text(if(search.isNotBlank())"No matching projects" else "Your projects will appear here",color=TextSecondary,fontSize=13.sp,
                    modifier=Modifier.fillMaxWidth().padding(vertical=22.dp))
            }
            if(wide)Row(Modifier.weight(1f).fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(22.dp)) {
                LazyColumn(Modifier.weight(.56f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
                    item("project-header"){projectHeader()}
                    if(filtered.isEmpty())item("empty-projects"){emptyProjects()}
                    items(filtered,key={"project:${it.id}"}){projectRow(it)}
                }
                LazyColumn(Modifier.weight(.44f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=12.dp,bottom=24.dp)) {
                    mediaRows(imported,!busy,onImportMedia)
                }
            } else LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
                item("project-header"){projectHeader()}
                if(filtered.isEmpty())item("empty-projects"){emptyProjects()}
                items(filtered,key={"project:${it.id}"}){projectRow(it)}
                item("media-spacing"){Spacer(Modifier.height(4.dp))}
                mediaRows(imported,!busy,onImportMedia)
            }
        }
    }
}

private fun LazyListScope.mediaRows(assets:List<MediaAsset>,enabled:Boolean,onImport:()->Unit) {
    item("media-header") {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("Media",color=TextPrimary,fontSize=21.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
            TextButton(onClick=onImport,enabled=enabled) {Icon(Icons.Default.FileDownload,null,Modifier.size(19.dp));Spacer(Modifier.width(5.dp));Text("Import",fontSize=12.sp)}
        }
    }
    if(assets.isEmpty())item("empty-media"){Text("No media yet",color=TextSecondary,fontSize=13.sp,modifier=Modifier.padding(vertical=12.dp))}
    items(assets.chunked(2),key={"media:${it.first().uri}"}) {row->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            row.forEach {asset->Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                AssetThumbnail(asset,Modifier.fillMaxWidth().aspectRatio(1.4f).clip(RoundedCornerShape(10.dp)))
                Text(asset.displayName,color=TextPrimary,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }}
            if(row.size==1)Spacer(Modifier.weight(1f))
        }
    }
}

@Composable private fun CompactProjectRow(entity:ProjectEntity,project:Project?,enabled:Boolean,onOpen:()->Unit,onRename:()->Unit,onDuplicate:()->Unit,onDelete:()->Unit) {
    var menu by remember(entity.id){mutableStateOf(false)}
    Surface(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=onOpen),color=PanelBackground,shape=RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().height(104.dp).padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(78.dp).clip(RoundedCornerShape(8.dp)),contentAlignment=Alignment.Center) {
                AssetThumbnail(project?.assets?.firstOrNull {it.width>0},Modifier.fillMaxSize())
                if(entity.durationMicros>0)Text(String.format(java.util.Locale.US,"%02d:%02d",entity.durationMicros/60_000_000,entity.durationMicros/1_000_000%60),
                    color=TextPrimary,fontSize=10.sp,modifier=Modifier.align(Alignment.BottomStart).padding(4.dp).background(SlateDark.copy(alpha=.8f),RoundedCornerShape(4.dp)).padding(3.dp))
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(entity.name,color=TextPrimary,fontWeight=FontWeight.SemiBold,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text("Draft",color=TextSecondary,fontSize=12.sp)
                fun gcd(a:Int,b:Int):Int=if(b==0)a else gcd(b,a%b)
                val divisor=gcd(entity.width.coerceAtLeast(1),entity.height.coerceAtLeast(1))
                Text("${entity.width/divisor}:${entity.height/divisor} · ${entity.width} × ${entity.height}",color=TextSecondary,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick={menu=true},enabled=enabled,modifier=Modifier.size(36.dp)){Icon(Icons.Default.MoreVert,"Project actions",Modifier.size(20.dp))}
                DropdownMenu(menu,{menu=false}) {
                    DropdownMenuItem(text={Text("Rename")},onClick={menu=false;onRename()})
                    DropdownMenuItem(text={Text("Duplicate")},onClick={menu=false;onDuplicate()})
                    DropdownMenuItem(text={Text("Delete")},onClick={menu=false;onDelete()})
                }
            }
        }
    }
}

private val thumbnails=android.util.LruCache<String,Bitmap>(40)
@Composable private fun AssetThumbnail(asset:MediaAsset?,modifier:Modifier) {
    val context=LocalContext.current
    val image by produceState<Bitmap?>(asset?.let {thumbnails.get(it.uri)},asset?.uri) {
        if(value==null&&asset!=null&&asset.width>0) value=withContext(Dispatchers.IO) {
            val reader=MediaMetadataRetriever()
            try {reader.setDataSource(context,Uri.parse(asset.uri));reader.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,160,90)?.also {thumbnails.put(asset.uri,it)}} catch(_:Exception) {null} finally {runCatching {reader.release()}}
        }
    }
    Box(modifier.background(PanelElevated),contentAlignment=Alignment.Center) {image?.let {Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}?:Icon(if(asset?.width==0) Icons.Default.AudioFile else Icons.Default.Movie,null,tint=TextDisabled)}
}
