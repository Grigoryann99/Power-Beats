package com.powerbeats.feature.color

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.ui.theme.*

data class PrimaryColorParams(
    var exposure: Float = 0.0f,
    var contrast: Float = 1.0f,
    var temperature: Float = 0.0f,
    var tint: Float = 0.0f,
    var highlights: Float = 0.0f,
    var shadows: Float = 0.0f,
    var saturation: Float = 1.0f,
    var vibrance: Float = 0.0f
)

@Composable
fun ColorStudioScreen(
    clipName: String = "Selected Clip",
    onClose: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(0) }
    val tabs = listOf("Primary", "Color Wheels", "Curves", "LUTs")

    var params by remember { mutableStateOf(PrimaryColorParams()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SlateDark)
            .border(1.dp, PanelBorder)
    ) {
        // Studio Header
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
                    text = "Color Studio: $clipName",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(16.dp))

                TabRow(
                    selectedTabIndex = selectedTab,
                    modifier = Modifier.width(360.dp),
                    containerColor = PanelElevated,
                    contentColor = AccentAmber
                ) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            text = { Text(title, fontSize = 11.sp) }
                        )
                    }
                }
            }

            Row {
                IconButton(
                    onClick = { params = PrimaryColorParams() },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reset Color", tint = TextPrimary)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Color Studio", tint = TextPrimary)
                }
            }
        }

        // Tab Content
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            when (selectedTab) {
                0 -> PrimarySlidersPanel(params = params, onParamsChange = { params = it })
                1 -> ColorWheelsPanel()
                2 -> CurvesPlaceholderPanel()
                3 -> LutImportPanel()
            }
        }
    }
}

@Composable
fun PrimarySlidersPanel(
    params: PrimaryColorParams,
    onParamsChange: (PrimaryColorParams) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ColorSliderRow(
            label = "Exposure",
            value = params.exposure,
            range = -2.0f..2.0f,
            format = "%.2f EV",
            onValueChange = { onParamsChange(params.copy(exposure = it)) }
        )
        ColorSliderRow(
            label = "Contrast",
            value = params.contrast,
            range = 0.5f..1.5f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(contrast = it)) }
        )
        ColorSliderRow(
            label = "Temperature",
            value = params.temperature,
            range = -1.0f..1.0f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(temperature = it)) }
        )
        ColorSliderRow(
            label = "Tint",
            value = params.tint,
            range = -1.0f..1.0f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(tint = it)) }
        )
        ColorSliderRow(
            label = "Highlights",
            value = params.highlights,
            range = -1.0f..1.0f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(highlights = it)) }
        )
        ColorSliderRow(
            label = "Shadows",
            value = params.shadows,
            range = -1.0f..1.0f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(shadows = it)) }
        )
        ColorSliderRow(
            label = "Saturation",
            value = params.saturation,
            range = 0.0f..2.0f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(saturation = it)) }
        )
        ColorSliderRow(
            label = "Vibrance",
            value = params.vibrance,
            range = -1.0f..1.0f,
            format = "%.2f",
            onValueChange = { onParamsChange(params.copy(vibrance = it)) }
        )
    }
}

@Composable
fun ColorSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: String,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.width(100.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = AccentAmber,
                activeTrackColor = AccentAmber,
                inactiveTrackColor = PanelElevated
            )
        )
        Text(
            text = String.format(format, value),
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(60.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

@Composable
fun ColorWheelsPanel() {
    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ColorWheelItem("Lift (Shadows)")
        ColorWheelItem("Gamma (Midtones)")
        ColorWheelItem("Gain (Highlights)")
        ColorWheelItem("Offset")
    }
}

@Composable
fun ColorWheelItem(name: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

        // Radial Hue/Saturation Pad
        Box(
            modifier = Modifier
                .size(110.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color.White, Color.Cyan, Color.Magenta, Color.Yellow, Color.Red),
                        radius = 110f
                    )
                )
                .border(2.dp, PanelBorder, CircleShape)
        ) {
            // Center reticle
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .align(Alignment.Center)
                    .background(Color.Black, CircleShape)
                    .border(1.5.dp, Color.White, CircleShape)
            )
        }

        // Master Master Wheel Fader
        Slider(
            value = 0.0f,
            onValueChange = {},
            valueRange = -1f..1f,
            modifier = Modifier.width(100.dp)
        )
    }
}

@Composable
fun CurvesPlaceholderPanel() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("RGB & Luma Spline Curves Editor (Rec.709)", color = TextSecondary)
    }
}

@Composable
fun LutImportPanel() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Import .cube 3D LUT (17x17x17, 33x33x33)", color = TextPrimary, fontWeight = FontWeight.Bold)
        Button(onClick = { /* File picker for .cube */ }) {
            Text("Select .cube File")
        }
        Text("Bypass / Intensity Slider:", color = TextSecondary)
        Slider(value = 1.0f, onValueChange = {}, valueRange = 0f..1f)
    }
}
