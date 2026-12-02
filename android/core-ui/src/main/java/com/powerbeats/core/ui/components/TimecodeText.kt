package com.powerbeats.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.TimeRational
import com.powerbeats.core.ui.theme.PanelElevated
import com.powerbeats.core.ui.theme.TextPrimary

@Composable
fun TimecodeText(
    time: TimeRational,
    frameRate: Double = 30.0,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val totalSecs = time.toSeconds()
    val hours = (totalSecs / 3600.0).toInt()
    val minutes = ((totalSecs % 3600.0) / 60.0).toInt()
    val seconds = (totalSecs % 60.0).toInt()
    val frames = (((totalSecs % 1.0) * frameRate).toInt()).coerceIn(0, (frameRate - 1).toInt())

    val timecodeString = String.format("%02d:%02d:%02d:%02d", hours, minutes, seconds, frames)

    Text(
        text = timecodeString,
        color = TextPrimary,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        modifier = modifier
            .background(PanelElevated, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
    )
}
