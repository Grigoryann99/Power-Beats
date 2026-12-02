package com.powerbeats.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.media.PipelineMetrics
import com.powerbeats.core.media.PipelineProfiler
import com.powerbeats.core.ui.theme.*

@Composable
fun PipelineProfilerDialog(
    metrics: PipelineMetrics,
    onClose: () -> Unit
) {

    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Text("Pipeline Profiler · Արագագործություն", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Overall FPS Banner
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = PanelElevated),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Frame Processing", color = TextSecondary, fontSize = 11.sp)
                            Text(
                                String.format("%.0f FPS", metrics.effectiveFps),
                                color = if (metrics.effectiveFps >= 50f) SuccessGreen else if (metrics.effectiveFps >= 24f) WarningOrange else ErrorRed,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Total Frame Latency", color = TextSecondary, fontSize = 11.sp)
                            Text(
                                String.format("%.1f ms", metrics.totalFrameMs),
                                color = TextPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (metrics.droppedFramesCount > 0) {
                                Text("${metrics.droppedFramesCount} drops", color = WarningOrange, fontSize = 10.sp)
                            }
                        }
                    }
                }

                Text("Pipeline Timing Breakdown (Չափումներ)", color = AccentAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)

                MetricRow(
                    label = "1. Frame Decode (Վերծանում)",
                    detail = "MediaCodec / Hardware Extractor",
                    timeMs = metrics.decodeMs,
                    targetMs = 10.0f
                )

                MetricRow(
                    label = "2. Optical Flow (Շարժման վեկտորներ)",
                    detail = "GLES 3 Shaders & Motion Estimation",
                    timeMs = metrics.opticalFlowMs,
                    targetMs = 15.0f
                )

                MetricRow(
                    label = "3. Memory Transfer (GPU ↔ RAM)",
                    detail = if (metrics.zeroCopyGpuActive) "Zero-Copy VRAM active (առանց readback)" else "glReadPixels bus transfer",
                    timeMs = metrics.memTransferMs,
                    targetMs = 3.0f,
                    highlight = metrics.zeroCopyGpuActive
                )

                MetricRow(
                    label = "4. Shaders & AI Effects (Մշակում)",
                    detail = "LUT, Curves, AI Subject Mask, Vignette",
                    timeMs = metrics.shaderEffectsMs,
                    targetMs = 8.0f
                )

                MetricRow(
                    label = "5. Video Encode (Կոդավորում)",
                    detail = "MediaCodec H.264/HEVC Muxer",
                    timeMs = metrics.encodeMs,
                    targetMs = 8.0f
                )

                Spacer(Modifier.height(4.dp))

                // Zero-Copy GPU Architecture Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, if (metrics.zeroCopyGpuActive) AccentAmber else PanelBorder, RoundedCornerShape(8.dp)),
                    colors = CardDefaults.cardColors(containerColor = PanelElevated),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Bolt, null, tint = if (metrics.zeroCopyGpuActive) AccentAmber else TextSecondary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("GPU texture processing", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(if(metrics.zeroCopyGpuActive) "Active" else "Bitmap path", color=TextSecondary, fontSize=11.sp)
                        }
                        Text(
                            "Հասանելի է optical flow-ի և reverse-ի համար՝ առանց լրացուցիչ էֆեկտների։ Վերծանված կադրերը վերբեռնվում են GPU, իսկ մշակված պատկերը փոխանցվում է կոդավորիչին առանց RAM վերադարձնելու։",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                // Chunked Render Cache Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = PanelElevated),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Memory, null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Segmented Chunk Cache (Rust Engine)", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Cache-ը բաժանված է կտորների ըստ clip-երի։ Երբ մեկ clip փոխվում է, միայն նրա cache-ն է ջնջվում. մնացած տեսանյութը մնում է պատրաստ։",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber)
            ) {
                Text("Փակել", color = SlateDark, fontWeight = FontWeight.Bold)
            }
        },
        containerColor = PanelBackground,
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
private fun MetricRow(label: String, detail: String, timeMs: Float, targetMs: Float, highlight: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(PanelElevated, RoundedCornerShape(6.dp))
            .padding(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                String.format("%.1f ms", timeMs),
                color = if (highlight) SuccessGreen else if (timeMs <= targetMs) SuccessGreen else if (timeMs <= targetMs * 1.5f) WarningOrange else ErrorRed,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(detail, color = TextSecondary, fontSize = 10.sp)
        Spacer(Modifier.height(4.dp))
        val fraction = (timeMs / (targetMs * 2f)).coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = if (timeMs <= targetMs) SuccessGreen else if (timeMs <= targetMs * 1.5f) WarningOrange else ErrorRed,
            trackColor = SlateDark
        )
    }
}
