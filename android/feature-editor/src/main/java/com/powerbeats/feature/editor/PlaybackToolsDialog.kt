package com.powerbeats.feature.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VideoSettings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*
import com.powerbeats.core.ui.components.*

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PlaybackToolsDialog(viewModel: EditorViewModel,onClose:()->Unit) {
    val snapping = rememberTimelineSnapping()
    val project by viewModel.workspaceProject.collectAsState()
    val activity by viewModel.cacheActivity.collectAsState()
    val budgets = listOf(512L,1024L,2048L,4096L)
    var selected by remember { mutableIntStateOf(budgets.indexOf(viewModel.mediaCache.budgetBytes/1024/1024).coerceAtLeast(0)) }
    ModalBottomSheet(onDismissRequest=onClose,containerColor=PanelBackground,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().heightIn(max=600.dp).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Icon(Icons.Default.VideoSettings,null,tint=AccentAmber)
            Text("Settings",color=TextPrimary,fontSize=23.sp)
            TimelineSnappingSetting(snapping.value) {snapping.value=it}
            Text("Aspect ratio",color=TextPrimary,fontSize=15.sp)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                listOf("9:16","16:9","1:1","4:5").forEach {ratio->
                    FilterChip(selected=project.canvasAspect==ratio,onClick={viewModel.setAspectRatio(ratio)},label={Text(ratio,fontSize=12.sp)})
                }
            }
            TextButton(onClick={viewModel.setAspectRatio("Original")}){Text("Use original aspect ratio")}
            Text("Proxy & smart render cache",color=TextSecondary,fontSize=13.sp)
            ToggleSetting("Use proxies",project.useProxies){viewModel.setPlaybackTools(it,project.smartRenderCache)}
            ToggleSetting("Smart render cache",project.smartRenderCache){viewModel.setPlaybackTools(project.useProxies,it)}
            Text("Proxies and cached renders speed up preview. Final export always uses your original media.",fontSize=12.sp,color=TextSecondary)
            Text("${activity.readyProxies} proxies ready · ${activity.bytes/1024/1024} MB cached",fontSize=12.sp)
            Text(activity.message,fontSize=12.sp)
            if(activity.running) {
                Text("Preparing ${(activity.progress.coerceIn(0f,1f)*100).toInt()}%",color=AccentAmber,fontSize=13.sp)
                LinearProgressIndicator(progress={activity.progress.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
            }
            Choice("Cache limit",listOf("512 MB","1 GB","2 GB","4 GB"),selected){selected=it;viewModel.setCacheBudget(budgets[it]*1024*1024)}
            Row {
                TextButton(onClick=viewModel::retryCache){Text("Retry")}
                TextButton(onClick=viewModel::clearCache){Text("Clear cache")}
            }
            Button(onClick=onClose,modifier=Modifier.fillMaxWidth().height(48.dp)) {Text("Done")}
            Spacer(Modifier.height(12.dp))
        }
    }
}
