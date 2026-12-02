package com.powerbeats.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*

private val SubtitleCyan = Color(0xFF00BCD4)

@Composable
internal fun SubtitleListEditorPanel(
    project: Project,
    selectedClipId: String?,
    viewModel: EditorViewModel,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit
) {
    BackHandler { onDismiss() }

    val subtitles = remember(project) {
        project.tracks.flatMap { it.clips }
            .filter { it.captionBatchId != null }
            .sortedBy { it.placement.timelineIn }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(PanelBackground)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(SlateDark)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.ClosedCaption,
                contentDescription = null,
                tint = SubtitleCyan,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Edit Subtitles",
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SubtitleCyan.copy(alpha = 0.2f)
            ) {
                Text(
                    text = "${subtitles.size}",
                    color = SubtitleCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }

            Spacer(Modifier.weight(1f))

            // Add Cue Button
            FilledTonalButton(
                onClick = { viewModel.addSubtitleCue() },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFF2B3342),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add cue", fontSize = 12.sp)
            }

            Spacer(Modifier.width(8.dp))

            // Confirm / Close Button (Checkmark)
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(34.dp)
                    .background(SubtitleCyan, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Done",
                    tint = Color.Black,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        HorizontalDivider(color = PanelBorder.copy(alpha = 0.4f))

        // Cues List
        if (subtitles.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.ClosedCaption,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("No subtitles in this project", color = TextSecondary, fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = { viewModel.addSubtitleCue() },
                        colors = ButtonDefaults.buttonColors(containerColor = SubtitleCyan, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add first subtitle", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(subtitles, key = { it.id }) { cue ->
                    SubtitleCueItem(
                        cue = cue,
                        isSelected = cue.id == selectedClipId,
                        onSelect = {
                            viewModel.selectClip(cue.id)
                            viewModel.seekPlayhead(cue.placement.timelineIn)
                        },
                        onTextChange = { newText ->
                            viewModel.updateSubtitleText(cue.id, newText)
                        },
                        onDelete = {
                            viewModel.removeClip(cue.id)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SubtitleCueItem(
    cue: Clip,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onTextChange: (String) -> Unit,
    onDelete: () -> Unit
) {
    var textState by remember(cue.id, cue.settings.text) { mutableStateOf(cue.settings.text) }

    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) Color(0xFF1E2836) else Color(0xFF1A1D24)
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) SubtitleCyan else Color(0xFF282D38)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            // Timecode & Delete header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (isSelected) SubtitleCyan.copy(alpha = 0.25f) else Color(0xFF262C38),
                    modifier = Modifier.clickable { onSelect() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = if (isSelected) SubtitleCyan else TextSecondary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "${formatTimestamp(cue.placement.timelineIn)} - ${formatTimestamp(cue.placement.timelineOut)}",
                            color = if (isSelected) SubtitleCyan else TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete cue",
                        tint = Color(0xFFFF5252).copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // Editable Text Field
            OutlinedTextField(
                value = textState,
                onValueChange = {
                    textState = it
                    onTextChange(it)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        if (it.isFocused) {
                            onSelect()
                        }
                    },
                textStyle = TextStyle(
                    color = Color.White,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                ),
                minLines = 1,
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SubtitleCyan.copy(alpha = 0.7f),
                    unfocusedBorderColor = Color(0xFF333A48),
                    focusedContainerColor = Color(0xFF13161C),
                    unfocusedContainerColor = Color(0xFF13161C)
                ),
                shape = RoundedCornerShape(6.dp)
            )
        }
    }
}

private fun formatTimestamp(time: TimeRational): String {
    val totalSecs = time.toSeconds().coerceAtLeast(0.0)
    val mins = (totalSecs / 60).toInt()
    val secs = (totalSecs % 60).toInt()
    val tenths = ((totalSecs % 1.0) * 10).toInt()
    return String.format("%02d:%02d.%d", mins, secs, tenths)
}

