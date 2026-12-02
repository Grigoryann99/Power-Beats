package com.powerbeats.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*

@Composable internal fun NewTextLayerDialog(onDismiss:()->Unit,onAdd:(String)->Boolean) {
    var text by rememberSaveable {mutableStateOf("")}
    AlertDialog(onDismissRequest=onDismiss,title={Text("Add text")},text={
        OutlinedTextField(text,{text=it.take(1000)},placeholder={Text("Your text")},minLines=3,modifier=Modifier.fillMaxWidth())
    },confirmButton={TextButton(onClick={if(onAdd(text))onDismiss()},enabled=text.isNotBlank()){Text("Add text")}},
        dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable internal fun TextLayerInspector(
    clip: Clip,
    settings: MutableState<ClipSettings>,
    modifier: Modifier,
    onCurves: () -> Unit,
    onNew: () -> Unit,
    onTiming: (TimeRational, TimeRational) -> Boolean,
    requestedTab: String = "Text",
    onApplyToAllSubtitles: ((ClipSettings) -> Unit)? = null
) {
    var tab by rememberSaveable(clip.id){mutableStateOf("Text")}
    LaunchedEffect(requestedTab){if(requestedTab in listOf("Text","Transform","Style","Shadow","Timing","Blend"))tab=requestedTab}
    var timing by remember {mutableStateOf(false)}
    val isSubtitle = clip.captionBatchId != null
    var applyToAll by rememberSaveable(clip.id){mutableStateOf(isSubtitle)}
    val s = settings.value
    val style = s.textAppearance

    fun updateSettings(next: ClipSettings) {
        settings.value = next
        if (isSubtitle && applyToAll) {
            onApplyToAllSubtitles?.invoke(next)
        }
    }

    fun appearance(next: TextAppearance) {
        updateSettings(settings.value.copy(textAppearance = next))
    }

    Column(modifier.background(PanelBackground)) {
        val tabs = listOf("Text","Style","Shadow","Transform","Blend","Timing")
        Row(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                var menu by remember {mutableStateOf(false)}
                TextButton(onClick={menu=true}){
                    Text(tab,fontSize=12.sp)
                    Icon(Icons.Default.ExpandMore,null,Modifier.size(18.dp))
                }
                DropdownMenu(menu,{menu=false}){
                    tabs.forEach {name->DropdownMenuItem(text={Text(name)},onClick={tab=name;menu=false})}
                }
            }
            if (isSubtitle) {
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 6.dp)) {
                    Text("All to apply", fontSize = 11.sp, color = if(applyToAll) Color(0xFF00BCD4) else TextSecondary)
                    Switch(
                        checked = applyToAll,
                        onCheckedChange = {
                            applyToAll = it
                            if(it) onApplyToAllSubtitles?.invoke(settings.value)
                        },
                        modifier = Modifier.scale(0.7f)
                    )
                    IconButton(onClick = { onApplyToAllSubtitles?.invoke(settings.value) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.DoneAll, "Apply to all subtitles", tint = Color(0xFF00BCD4), modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (isSubtitle) {
            Surface(
                color = Color(0xFF00BCD4).copy(alpha = 0.12f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ClosedCaption, "Subtitle layer", tint = Color(0xFF00BCD4), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Subtitle Track · All to apply", color = Color(0xFF00BCD4), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(
                        onClick = { onApplyToAllSubtitles?.invoke(settings.value) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(24.dp)
                    ) {
                        Text("Apply to all", fontSize = 11.sp, color = Color(0xFF00BCD4))
                    }
                }
            }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            when(tab) {
                "Text"->{
                    OutlinedTextField(s.text,{updateSettings(s.copy(text=it.take(1000)))},label={Text("Text")},minLines=3,modifier=Modifier.fillMaxWidth())
                    InspectorSlider("Size",s.textSize*100,1f..50f,"%"){updateSettings(s.copy(textSize=it/100))}
                    if (isSubtitle) {
                        OutlinedButton(onClick = { onApplyToAllSubtitles?.invoke(settings.value) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp), tint = Color(0xFF00BCD4))
                            Spacer(Modifier.width(6.dp))
                            Text("Apply this style to all subtitles", color = Color(0xFF00BCD4))
                        }
                    }
                    TextButton(onClick=onNew){Icon(Icons.Default.Add,null,Modifier.size(18.dp));Text("Add more text")}
                }
                "Style"->{
                    TextFontPickerButton(style){appearance(style.copy(font=it))}
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        FilterChip(style.bold,{appearance(style.copy(bold=!style.bold))},label={Text("Bold")})
                        FilterChip(style.italic,{appearance(style.copy(italic=!style.italic))},label={Text("Italic")})
                    }
                    Choice("Alignment",listOf("Left","Center","Right"),listOf("Left","Center","Right").indexOf(style.alignment).coerceAtLeast(0)){appearance(style.copy(alignment=listOf("Left","Center","Right")[it]))}
                    TextColorPicker("Text color",s.textColor){updateSettings(s.copy(textColor=it))}
                    InspectorSlider("Opacity",style.opacity*100,0f..100f,"%"){appearance(style.copy(opacity=it/100))}
                    ToggleSetting("Background",s.textBackground){updateSettings(s.copy(textBackground=it))}
                    if(s.textBackground)TextColorPicker("Background color",style.backgroundColor){appearance(style.copy(backgroundColor=it))}
                    InspectorSlider("Stroke",style.strokeWidth*100,0f..5f,"%"){appearance(style.copy(strokeWidth=it/100))}
                    if(style.strokeWidth>0)TextColorPicker("Stroke color",style.strokeColor){appearance(style.copy(strokeColor=it))}
                    ToggleSetting("Shadow",style.shadow){appearance(style.copy(shadow=it))}
                    if(style.shadow)TextButton(onClick={tab="Shadow"}){Text("Shadow settings")}
                    InspectorSlider("Letter spacing",style.letterSpacing*100,-10f..100f,"%"){appearance(style.copy(letterSpacing=it/100))}
                    InspectorSlider("Line spacing",style.lineSpacing*100,0f..200f,"%"){appearance(style.copy(lineSpacing=it/100))}
                    if (isSubtitle) {
                        OutlinedButton(onClick = { onApplyToAllSubtitles?.invoke(settings.value) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp), tint = Color(0xFF00BCD4))
                            Spacer(Modifier.width(6.dp))
                            Text("Apply this style to all subtitles", color = Color(0xFF00BCD4))
                        }
                    }
                }
                "Transform"->{
                    InspectorSlider("Position X",s.positionX*100,-200f..200f,"%"){updateSettings(s.copy(positionX=it/100))}
                    InspectorSlider("Position Y",s.positionY*100,-200f..200f,"%"){updateSettings(s.copy(positionY=it/100))}
                    InspectorSlider("Scale",s.zoom*100,10f..800f,"%"){updateSettings(s.copy(zoom=it/100))}
                    InspectorSlider("Rotation",s.rotation,-180f..180f,"°"){updateSettings(s.copy(rotation=it))}
                    if (isSubtitle) {
                        OutlinedButton(onClick = { onApplyToAllSubtitles?.invoke(settings.value) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp), tint = Color(0xFF00BCD4))
                            Spacer(Modifier.width(6.dp))
                            Text("Apply position & size to all subtitles", color = Color(0xFF00BCD4))
                        }
                    }
                    OutlinedButton(onClick=onCurves,modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.ShowChart,null,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Keyframes & curves")}
                }
                "Shadow"->TextShadowControls(settings)
                "Blend"->LayerBlendControls(settings)
                "Timing"->{
                    Text("Start: ${studioTimecode(clip.placement.timelineIn.toSeconds())}",color=TextPrimary,fontSize=13.sp)
                    Text("Duration: ${studioTimecode(clip.duration().toSeconds())}",color=TextSecondary,fontSize=13.sp)
                    OutlinedButton(onClick={timing=true}){Text("Edit timing")}
                }
            }
        }
    }
    if(timing)PrecisionDialog("Text timing",listOf("Start, seconds" to clip.placement.timelineIn.toSeconds(),"Duration, seconds" to clip.duration().toSeconds()),{timing=false}){
        onTiming(TimeRational.fromSeconds(it[0]),TimeRational.fromSeconds(it[1]))
    }
}

@Composable internal fun TextColorPicker(label:String,color:Int,onChange:(Int)->Unit) {
    var custom by remember {mutableStateOf(false)}
    Text(label,color=TextSecondary,fontSize=12.sp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf(-1,0xFF000000.toInt(),0xFF00BCD4.toInt(),0xFF57DFFF.toInt(),0xFF9D64FF.toInt(),0xFFFF4BC8.toInt(),0xFFFFA64D.toInt(),0xFF66E2A5.toInt()).forEach {c->
            Box(Modifier.size(32.dp).background(Color(c),CircleShape).border(if(c==color)3.dp else 1.dp,if(c==color)BrandCyan else PanelBorder,CircleShape).clickable {onChange(c)})
        }
        TextColorWheelButton {custom=true}
    }
    if(custom)TextColorWheelDialog(label,color,{custom=false}) {onChange(it);custom=false}
}

@Composable internal fun TextLayerTouchOverlay(
    clip: Clip,
    settings: MutableState<ClipSettings>,
    local: () -> Double,
    onTouchActive: (Boolean) -> Unit,
    onApplyToAllSubtitles: ((ClipSettings) -> Unit)? = null
) {
    val current by rememberUpdatedState(settings)
    val time by rememberUpdatedState(local)
    val active by rememberUpdatedState(onTouchActive)
    val isSubtitle = clip.captionBatchId != null
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var alignment by remember(clip.id) { mutableStateOf<SpatialSnapResult?>(null) }
    var touching by remember(clip.id) { mutableStateOf(false) }

    DisposableEffect(clip.id) {
        onDispose {
            active(false)
            touching = false
            alignment = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(clip.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        active(true)
                        touching = true
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.any { it.pressed }
                                if (!pressed) break
                            }
                        } finally {
                            active(false)
                            touching = false
                            alignment = null
                            if (isSubtitle) {
                                onApplyToAllSubtitles?.invoke(current.value)
                            }
                        }
                    }
                }
                .pointerInput(clip.id) {
                    val snap = SpatialSnapState()
                    detectTransformGestures { _, pan, zoom, angle ->
                        val t = time()
                        val s = current.value
                        val raw = s.touchTransform(
                            t, 0f, 0f,
                            pan.x / size.width.coerceAtLeast(1),
                            pan.y / size.height.coerceAtLeast(1),
                            zoom, angle,
                            size.width.toFloat() / size.height.coerceAtLeast(1)
                        )
                        // Gentle, subtle snap so it doesn't fight or overpower user movement
                        val tolX = 3.dp.toPx() / size.width.coerceAtLeast(1)
                        val tolY = (if (isSubtitle) 2.dp else 3.dp).toPx() / size.height.coerceAtLeast(1)
                        val result = snap.apply(raw, t, tolX, tolY)
                        alignment = result
                        current.value = result.settings
                        if (result.entered) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                }
        ) {
            val s = current.value
            val t = time()
            val themeColor = if (isSubtitle) Color(0xFF00BCD4) else AccentAmber

            // 1. Safe-Area Alignment & Guides
            if (touching) {
                val w = size.width
                val h = size.height

                // 10% Title/Action Safe-Area Boundary
                val safeMarginX = w * 0.1f
                val safeMarginY = h * 0.1f
                val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                drawRect(
                    Color.White.copy(alpha = 0.18f),
                    Offset(safeMarginX, safeMarginY),
                    Size(w - 2 * safeMarginX, h - 2 * safeMarginY),
                    style = Stroke(1.dp.toPx(), pathEffect = dash)
                )

                // Subtitle standard baseline guide (matching s.textY)
                if (isSubtitle) {
                    val baselineY = h * s.textY
                    drawLine(
                        Color(0xFF00BCD4).copy(alpha = 0.45f),
                        Offset(safeMarginX, baselineY),
                        Offset(w - safeMarginX, baselineY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                }

                // Center Snapping Crosshairs
                if (alignment?.x == true) {
                    drawLine(themeColor, Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 1.5.dp.toPx())
                }
                if (alignment?.y == true) {
                    val guideY = if (isSubtitle) h * s.textY else h / 2f
                    drawLine(themeColor, Offset(0f, guideY), Offset(w, guideY), strokeWidth = 1.5.dp.toPx())
                }
            }

            // 2. Bounding Box & Corner Anchor Handles
            val posX = s.animated(AnimatedProperty.PositionX, t, s.positionX)
            val posY = s.animated(AnimatedProperty.PositionY, t, s.positionY)
            val z = s.animated(AnimatedProperty.Zoom, t, s.zoom)
            val angle = s.animated(AnimatedProperty.Rotation, t, s.rotation)

            // Measure accurate text layout bounds matching TextOverlayRenderer
            val paint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size.height * s.textSize
                typeface = com.powerbeats.core.media.TextFontRepository.resolve(context, s.textAppearance)
                letterSpacing = s.textAppearance.letterSpacing
            }
            val layoutWidth = (size.width * 0.9f).roundToInt().coerceAtLeast(1)
            val alignmentType = when (s.textAppearance.alignment) {
                "Left" -> android.text.Layout.Alignment.ALIGN_NORMAL
                "Right" -> android.text.Layout.Alignment.ALIGN_OPPOSITE
                else -> android.text.Layout.Alignment.ALIGN_CENTER
            }
            val layout = if (s.text.isNotBlank()) {
                android.text.StaticLayout.Builder.obtain(s.text, 0, s.text.length, paint, layoutWidth)
                    .setAlignment(alignmentType)
                    .setIncludePad(false)
                    .setMaxLines(20)
                    .setLineSpacing(s.textAppearance.lineSpacing * paint.textSize, 1f)
                    .build()
            } else null

            val textWidth = if (layout != null) {
                (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: (paint.textSize * 3f)
            } else (paint.textSize * 3f)
            val textHeight = layout?.height?.toFloat() ?: (paint.textSize * 1.2f)

            val padX = paint.textSize * 0.35f
            val padY = paint.textSize * 0.25f
            val boxW = (textWidth + padX * 2f).coerceIn(60f, size.width * 0.96f)
            val boxH = (textHeight + padY * 2f).coerceIn(28f, size.height * 0.85f)

            val centerOffsetX = when (s.textAppearance.alignment) {
                "Left" -> (textWidth - layoutWidth) / 2f
                "Right" -> (layoutWidth - textWidth) / 2f
                else -> 0f
            }
            // Position exactly at the rendered text coordinates (s.textX + posX, s.textY + posY)
            val centerX = size.width * (s.textX + posX) + centerOffsetX
            val centerY = size.height * (s.textY + posY)
            val boxRect = Rect(centerX - boxW / 2f, centerY - boxH / 2f, centerX + boxW / 2f, centerY + boxH / 2f)

            withTransform({
                translate(centerX, centerY)
                rotate(angle)
                scale(z, z)
                translate(-centerX, -centerY)
            }) {
                drawRect(
                    themeColor,
                    boxRect.topLeft,
                    boxRect.size,
                    style = Stroke(if (touching) 1.5.dp.toPx() / z else 1.dp.toPx() / z)
                )
                listOf(boxRect.topLeft, boxRect.topRight, boxRect.bottomLeft, boxRect.bottomRight).forEach { corner ->
                    drawCircle(themeColor, 5.dp.toPx() / z, corner)
                    drawCircle(Color.White, 5.dp.toPx() / z, corner, style = Stroke(1.dp.toPx() / z))
                }
                drawCircle(themeColor, 3.dp.toPx() / z, Offset(centerX, centerY))
            }
        }

        // 3. Telemetry HUD (Readout)
        if (touching) {
            val s = current.value
            val t = time()
            val posX = s.animated(AnimatedProperty.PositionX, t, s.positionX) * 100
            val posY = s.animated(AnimatedProperty.PositionY, t, s.positionY) * 100
            val angle = s.animated(AnimatedProperty.Rotation, t, s.rotation)
            val zoom = s.animated(AnimatedProperty.Zoom, t, s.zoom)
            val subtitleTag = if (isSubtitle) "Sub · " else "Text · "
            val centerTag = if (alignment?.x == true && alignment?.y == true) " · Centered"
                            else if (alignment?.x == true) " · Center X"
                            else if (alignment?.y == true) " · Center Y" else ""

            Surface(
                color = SlateDark.copy(alpha = 0.82f),
                shape = RoundedCornerShape(4.dp),
                border = BorderStroke(0.5.dp, PanelBorder),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)
            ) {
                Text(
                    text = String.format(java.util.Locale.US, "%sX %.0f%% · Y %.0f%% · %.1f° · %.2f×%s", subtitleTag, posX, posY, angle, zoom, centerTag),
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
