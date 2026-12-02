package com.powerbeats.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.ui.theme.*

enum class StudioSection(val label: String, val icon: ImageVector) {
    Projects("Projects",Icons.Default.FolderOpen), Edit("Edit",Icons.Default.ContentCut),
    Motion("Motion",Icons.Default.DirectionsRun), Color("Color",Icons.Default.FilterVintage),
    Audio("Audio",Icons.Default.GraphicEq), Effects("Effects",Icons.Default.StarOutline), Export("Export",Icons.Default.FileUpload)
}

@Composable fun StudioBrand(compact: Boolean = false) {
    Image(painterResource(com.powerbeats.core.ui.R.drawable.app_logo),"PowerBeats",
        modifier=Modifier.size(width=if(compact)135.dp else 180.dp,height=if(compact)24.dp else 32.dp))
}

@Composable fun StudioNavigation(section: StudioSection, vertical: Boolean, onSelect: (StudioSection)->Unit,
    modifier: Modifier = Modifier, enabled: (StudioSection)->Boolean = {true}) {
    val item: @Composable (StudioSection,Modifier)->Unit = { item, itemModifier ->
        val selected = section == item
        TextButton(onClick={onSelect(item)},enabled=enabled(item),contentPadding=PaddingValues(0.dp),
            modifier=itemModifier.padding(2.dp).border(if(selected) 1.dp else 0.dp,if(selected) AccentAmber else Color.Transparent,RoundedCornerShape(11.dp))
                .background(if(selected) Brush.linearGradient(listOf(AccentAmber.copy(alpha=.24f),AccentAmber.copy(alpha=.03f))) else Brush.linearGradient(listOf(PanelBackground,PanelBackground)),RoundedCornerShape(11.dp))) {
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Icon(item.icon,item.label,modifier=Modifier.size(if(vertical) 23.dp else 21.dp),tint=if(selected) AccentAmber else if(enabled(item)) TextPrimary else TextDisabled)
                Text(item.label,fontSize=9.sp,color=if(selected) AccentAmber else if(enabled(item)) TextPrimary else TextDisabled,maxLines=1)
            }
        }
    }
    if(vertical) BoxWithConstraints(modifier.width(58.dp).fillMaxHeight().background(PanelBackground)) {
        val itemHeight=((maxHeight-36.dp)/7).coerceIn(36.dp,78.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally) {
            IconButton(onClick={onSelect(StudioSection.Projects)},modifier=Modifier.height(36.dp)) {Icon(Icons.Default.Menu,"Projects",tint=TextPrimary)}
            StudioSection.entries.forEach {item(it,Modifier.fillMaxWidth().height(itemHeight))}
        }
    } else Row(modifier.fillMaxWidth().height(59.dp).background(PanelBackground),verticalAlignment=Alignment.CenterVertically) {
        StudioSection.entries.forEach {item(it,Modifier.weight(1f).fillMaxHeight())}
    }
}

@Composable fun StudioPanel(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.()->Unit) {
    Surface(modifier,shape=RoundedCornerShape(13.dp),color=PanelBackground,border=BorderStroke(1.dp,PanelBorder)) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            title?.let {Text(it,color=TextPrimary,fontSize=13.sp,fontWeight=FontWeight.SemiBold)}
            content()
        }
    }
}

@Composable fun BrandExportButton(onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick=onClick, enabled=enabled,
        colors=ButtonDefaults.buttonColors(containerColor=Color.Transparent,contentColor=SlateDark),
        contentPadding=PaddingValues(0.dp), shape=RoundedCornerShape(18.dp),
        modifier=Modifier.height(38.dp)) {
        Box(Modifier.background(Brush.linearGradient(listOf(AccentAmber,BrandPink,BrandOrange)))
            .padding(horizontal=14.dp,vertical=9.dp)) { Text("Export",fontSize=12.sp) }
    }
}
