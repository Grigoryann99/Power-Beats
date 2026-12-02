package com.powerbeats.feature.graph

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.ui.theme.*

data class UiKeyframe(
    val id: String,
    var timeSec: Float,
    var value: Float,
    var handleInX: Float = -0.2f,
    var handleInY: Float = 0.0f,
    var handleOutX: Float = 0.2f,
    var handleOutY: Float = 0.0f
)

@Composable
fun GraphEditorScreen(
    clipName: String = "Clip A",
    onClose: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedParam by remember { mutableStateOf("Opacity") }
    val parameters = listOf("Opacity", "Scale", "Rotation", "Speed", "Volume")

    val keyframes = remember {
        mutableStateListOf(
            UiKeyframe("kf1", 0.0f, 0.0f, handleOutX = 0.3f, handleOutY = 0.1f),
            UiKeyframe("kf2", 2.0f, 1.0f, handleInX = -0.3f, handleInY = -0.1f)
        )
    }
    var selectedKfIndex by remember { mutableStateOf<Int?>(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SlateDark)
            .border(1.dp, PanelBorder)
    ) {
        // Top Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(PanelElevated)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Graph Editor: $clipName",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(12.dp))

                // Parameter Selector
                parameters.forEach { param ->
                    FilterChip(
                        selected = selectedParam == param,
                        onClick = { selectedParam = param },
                        label = { Text(param, fontSize = 11.sp) },
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }

            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close Graph", tint = TextPrimary)
            }
        }

        // Main Bézier Curve Canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .background(PanelBackground, RoundedCornerShape(8.dp))
                .border(1.dp, PanelBorder, RoundedCornerShape(8.dp))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val selIdx = selectedKfIndex
                            if (selIdx != null && selIdx in keyframes.indices) {
                                val kf = keyframes[selIdx]
                                val dt = dragAmount.x / size.width.toFloat() * 4.0f
                                val dv = -dragAmount.y / size.height.toFloat()
                                kf.timeSec = (kf.timeSec + dt).coerceIn(0f, 4f)
                                kf.value = (kf.value + dv).coerceIn(0f, 1f)
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height

                // Draw background grid lines (horizontal & vertical)
                for (i in 0..4) {
                    val y = h * (i / 4f)
                    drawLine(color = PanelBorder.copy(alpha = 0.5f), start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f)
                    val x = w * (i / 4f)
                    drawLine(color = PanelBorder.copy(alpha = 0.5f), start = Offset(x, 0f), end = Offset(x, h), strokeWidth = 1f)
                }

                // Render Bézier curve connecting keyframes
                if (keyframes.size >= 2) {
                    val path = Path()
                    val p0 = Offset(keyframes[0].timeSec / 4f * w, h - (keyframes[0].value * h))
                    path.moveTo(p0.x, p0.y)

                    for (i in 0 until keyframes.size - 1) {
                        val k0 = keyframes[i]
                        val k1 = keyframes[i + 1]

                        val start = Offset(k0.timeSec / 4f * w, h - (k0.value * h))
                        val end = Offset(k1.timeSec / 4f * w, h - (k1.value * h))

                        val cp1 = start + Offset(k0.handleOutX * w, -k0.handleOutY * h)
                        val cp2 = end + Offset(k1.handleInX * w, -k1.handleInY * h)

                        path.cubicTo(cp1.x, cp1.y, cp2.x, cp2.y, end.x, end.y)

                        // Draw Tangent Handle lines
                        drawLine(color = AccentAmber.copy(alpha = 0.6f), start = start, end = cp1, strokeWidth = 1.5f)
                        drawLine(color = AccentAmber.copy(alpha = 0.6f), start = end, end = cp2, strokeWidth = 1.5f)
                        drawCircle(color = AccentAmber, radius = 4.dp.toPx(), center = cp1)
                        drawCircle(color = AccentAmber, radius = 4.dp.toPx(), center = cp2)
                    }

                    drawPath(
                        path = path,
                        color = AccentAmber,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }

                // Render Keyframe Control Points
                keyframes.forEachIndexed { index, kf ->
                    val pt = Offset(kf.timeSec / 4f * w, h - (kf.value * h))
                    val isSel = index == selectedKfIndex
                    drawCircle(
                        color = if (isSel) PlayheadRed else Color.White,
                        radius = (if (isSel) 7.dp else 5.dp).toPx(),
                        center = pt
                    )
                }
            }
        }

        // Bottom Easing Presets Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(PanelElevated)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Presets:", color = TextSecondary, fontSize = 11.sp)

            Button(
                onClick = {
                    if (keyframes.size >= 2) {
                        keyframes[0].handleOutX = 0.0f; keyframes[0].handleOutY = 0.0f
                        keyframes[1].handleInX = 0.0f; keyframes[1].handleInY = 0.0f
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Linear", fontSize = 11.sp)
            }

            Button(
                onClick = {
                    if (keyframes.size >= 2) {
                        keyframes[0].handleOutX = 0.42f; keyframes[0].handleOutY = 0.0f
                        keyframes[1].handleInX = 0.0f; keyframes[1].handleInY = 0.0f
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Ease In", fontSize = 11.sp)
            }

            Button(
                onClick = {
                    if (keyframes.size >= 2) {
                        keyframes[0].handleOutX = 0.0f; keyframes[0].handleOutY = 0.0f
                        keyframes[1].handleInX = -0.58f; keyframes[1].handleInY = 0.0f
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Ease Out", fontSize = 11.sp)
            }

            Button(
                onClick = {
                    if (keyframes.size >= 2) {
                        keyframes[0].handleOutX = 0.42f; keyframes[0].handleOutY = 0.0f
                        keyframes[1].handleInX = -0.42f; keyframes[1].handleInY = 0.0f
                    }
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Text("Ease In/Out", fontSize = 11.sp)
            }
        }
    }
}
