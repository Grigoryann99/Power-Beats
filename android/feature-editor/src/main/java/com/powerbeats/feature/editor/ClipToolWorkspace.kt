package com.powerbeats.feature.editor

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.FrameBitmapPool
import com.powerbeats.core.media.ProjectFrameRenderer
import com.powerbeats.core.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate

/** Shared portrait/landscape workspace for transform, motion, color, audio, text and effects. */
@Composable
internal fun ClipToolWorkspace(clip: Clip, viewModel: EditorViewModel, settings: ClipSettings,
    speed: Double, volume: Float, color: ColorGrade, tabs: List<String>, selected: String,
    onTab: (String) -> Unit, onApply: () -> Unit, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val project by viewModel.projectState.collectAsStateWithLifecycle()
    val playing by viewModel.isPlaying.collectAsStateWithLifecycle()
    var compare by remember { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    DisposableEffect(clip.id) {
        viewModel.pause()
        if (project.playheadPosition < clip.placement.timelineIn || project.playheadPosition >= clip.placement.timelineOut) viewModel.seekPlayhead(clip.placement.timelineIn)
        onDispose { viewModel.pause() }
    }
    val draftProject = remember(project.tracks, project.assets, project.width, project.height, settings, speed, volume, color, compare) {
        project.copy(playheadPosition = TimeRational.ZERO, tracks = project.tracks.map { track -> track.copy(clips = track.clips.map {
            if (it.id == clip.id && !compare) it.copy(settings = settings, speedMultiplier = speed, volume = volume, color = color) else it
        }) })
    }
    val bitmap by rememberToolFrame(draftProject, project.playheadPosition)
    Column(Modifier.fillMaxSize().background(SlateDark).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Back to editor") }
            Column(Modifier.weight(1f)) {
                Text("PowerBeats Studio", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = AccentAmber)
                Text(clip.name, fontSize = 11.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("Draft", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(12.dp))
        }
        ScrollableTabRow(tabs.indexOf(selected).coerceAtLeast(0), containerColor = PanelBackground, edgePadding = 8.dp) {
            tabs.forEach { name -> Tab(selected == name, { onTab(name) }, text = { Text(name, fontSize = 12.sp) }) }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth > maxHeight
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier.padding(12.dp)) {
                    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Color.Black).border(1.dp, PanelBorder, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                        bitmap?.let { Image(it.asImageBitmap(), "Draft visual preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                            ?: Text("Preparing preview…", color = TextSecondary, fontSize = 12.sp)
                    }
                    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(String.format(java.util.Locale.US, "%02d:%05.2f", project.playheadPosition.toSeconds().toInt()/60, project.playheadPosition.toSeconds()%60), color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { viewModel.stepFrames(-1) }) { Icon(Icons.Default.SkipPrevious, "Previous frame") }
                        IconButton(onClick = viewModel::togglePlayPause) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = AccentAmber) }
                        IconButton(onClick = { viewModel.stepFrames(1) }) { Icon(Icons.Default.SkipNext, "Next frame") }
                    }
                    val end = project.duration().toSeconds().toFloat().coerceAtLeast(.001f)
                    Slider(project.playheadPosition.toSeconds().toFloat().coerceIn(0f,end), {
                        viewModel.pause(); viewModel.seekPlayhead(TimeRational.fromSeconds(it.toDouble()))
                    }, valueRange = 0f..end, modifier = Modifier.height(24.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (compare) "Original settings" else "Visual preview", color = TextSecondary, fontSize = 10.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = { compare = !compare }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Icon(Icons.Default.Compare, null, Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(if (compare) "Show changes" else "Compare original", fontSize = 10.sp)
                        }
                    }
                }
            }
            val settingsPanel: @Composable (Modifier) -> Unit = { modifier ->
                key(selected) {
                    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(PanelElevated).border(1.dp, PanelBorder, RoundedCornerShape(16.dp)).padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
            if (wide) Row { preview(Modifier.weight(1f).fillMaxHeight()); settingsPanel(Modifier.weight(1f).fillMaxHeight()) }
            else Column { preview(Modifier.fillMaxWidth().weight(.47f)); HorizontalDivider(color = PanelBorder); settingsPanel(Modifier.fillMaxWidth().weight(.53f)) }
        }
        HorizontalDivider(color = PanelBorder)
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f).height(48.dp)) { Text("Cancel") }
            Button(onClick = onApply, modifier = Modifier.weight(1.4f).height(48.dp)) { Text("Apply changes") }
        }
    }
}

@Composable
internal fun rememberToolFrame(project: Project, time: TimeRational): State<Bitmap?> {
    val frames=rememberLivePreviewFrames(project,time)
    return remember(frames) {derivedStateOf {frames.value.after}}
}
