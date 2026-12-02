package com.powerbeats.feature.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.Track
import com.powerbeats.core.jni.TrackType
import com.powerbeats.core.ui.theme.*

@Composable
fun TrackHeader(
    track: Track,
    onToggleLock: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    modifier: Modifier = Modifier,
    onRename: (String) -> Unit = {}, onDuplicate: () -> Unit = {}, onDelete: () -> Unit = {}, compact: Boolean = false
) {
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    var name by remember(track.name) { mutableStateOf(track.name) }
    if (rename) AlertDialog(onDismissRequest = { rename = false },title = { Text("Rename track") },
        text = { OutlinedTextField(name,{ name = it },singleLine = true,label = { Text("Track name") }) },
        confirmButton = { TextButton(onClick = { onRename(name); rename = false },enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel") } })
    if (delete) AlertDialog(onDismissRequest = { delete = false },title = { Text("Delete track?") },
        text = { Text("Delete “${track.name}” and its ${track.clips.size} clips? Undo can restore this edit.") },
        confirmButton = { TextButton(onClick = { onDelete(); delete = false }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { delete = false }) { Text("Cancel") } })
    val isSubtitleTrack = track.id == "subtitles" || track.name == "Subtitles" || track.name == "Captions"
    val trackTypeColor = if(isSubtitleTrack) androidx.compose.ui.graphics.Color(0xFF00BCD4) else when(track.trackType){TrackType.Text->androidx.compose.ui.graphics.Color(0xFF9D64FF);TrackType.Adjustment->WarningOrange;TrackType.Video->VideoTrackColor;else->AudioTrackColor}

    if(compact) {
        Column(modifier.background(PanelBackground).border(.5.dp,PanelBorder).padding(4.dp),verticalArrangement=Arrangement.Center) {
            Text(track.name,color=if(track.isMuted) TextDisabled else if(isSubtitleTrack) androidx.compose.ui.graphics.Color(0xFF00BCD4) else TextPrimary,fontSize=10.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            Row {
                IconButton(onClick=onToggleMute,modifier=Modifier.size(22.dp)) {Icon(if(track.isMuted) Icons.Default.VolumeOff else Icons.Default.Visibility,"Toggle track visibility or mute",Modifier.size(14.dp),tint=if(track.isMuted) TextDisabled else TextPrimary)}
                IconButton(onClick=onToggleLock,modifier=Modifier.size(22.dp)) {Icon(if(track.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,"Lock Track",Modifier.size(13.dp),tint=if(track.isLocked) AccentAmber else TextDisabled)}
                Box {
                    IconButton(onClick={menu=true},modifier=Modifier.size(22.dp)) {Icon(Icons.Default.MoreVert,"Track actions",Modifier.size(14.dp))}
                    DropdownMenu(menu,{menu=false}) {
                        DropdownMenuItem(text={Text("Rename")},onClick={menu=false;rename=true})
                        DropdownMenuItem(text={Text("Duplicate track")},onClick={menu=false;onDuplicate()})
                        DropdownMenuItem(text={Text(if(track.isMuted) "Unmute track" else "Mute track")},onClick={menu=false;onToggleMute()})
                        DropdownMenuItem(text={Text("Delete track")},onClick={menu=false;delete=true},enabled=!track.isLocked)
                    }
                }
            }
        }
        return
    }

    Row(
        modifier = modifier
            .background(PanelBackground)
            .border(0.5.dp, PanelBorder)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp, 24.dp)
                    .background(trackTypeColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = track.name,
                color = if(track.isMuted) TextDisabled else TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Box {
                IconButton(onClick = { menu = true },modifier = Modifier.size(24.dp)) {
                    Icon(Icons.Default.MoreVert,"Track actions",tint = TextSecondary,modifier = Modifier.size(16.dp))
                }
                DropdownMenu(menu,{ menu = false }) {
                    DropdownMenuItem(text = { Text("Rename") },onClick = { menu = false; rename = true })
                    DropdownMenuItem(text = { Text("Duplicate track") },onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text(if(track.isMuted) "Unmute track" else "Mute track") },onClick = { menu = false; onToggleMute() })
                    DropdownMenuItem(text = { Text("Delete track") },onClick = { menu = false; delete = true },enabled = !track.isLocked)
                }
            }
            // Lock toggle
            IconButton(
                onClick = onToggleLock,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    if (track.isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = "Lock Track",
                    tint = if (track.isLocked) WarningOrange else TextDisabled,
                    modifier = Modifier.size(14.dp)
                )
            }

        }
    }
}
