package com.powerbeats.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.powerbeats.core.ui.theme.*

@Composable
fun PlaybackControls(
    isPlaying: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onTogglePlay: () -> Unit,
    onStepBackward: () -> Unit,
    onStepForward: () -> Unit,
    onJumpToStart: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Undo / Redo
        IconButton(
            onClick = onUndo,
            enabled = canUndo,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.Undo,
                contentDescription = "Undo",
                tint = if (canUndo) TextPrimary else TextDisabled
            )
        }

        IconButton(
            onClick = onRedo,
            enabled = canRedo,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.Redo,
                contentDescription = "Redo",
                tint = if (canRedo) TextPrimary else TextDisabled
            )
        }

        // Jump to Start
        IconButton(
            onClick = onJumpToStart,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.SkipPrevious,
                contentDescription = "Jump to Start",
                tint = TextPrimary
            )
        }

        // Step 1 Frame Backward
        IconButton(
            onClick = onStepBackward,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.NavigateBefore,
                contentDescription = "Step 1 Frame Back",
                tint = TextPrimary
            )
        }

        // Play / Pause Main Button
        FilledIconButton(
            onClick = onTogglePlay,
            modifier = Modifier.size(44.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = AccentAmber,
                contentColor = SlateDark
            )
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play"
            )
        }

        // Step 1 Frame Forward
        IconButton(
            onClick = onStepForward,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                Icons.Default.NavigateNext,
                contentDescription = "Step 1 Frame Forward",
                tint = TextPrimary
            )
        }
    }
}
