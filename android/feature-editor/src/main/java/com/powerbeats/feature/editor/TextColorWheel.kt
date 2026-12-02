package com.powerbeats.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.powerbeats.core.ui.theme.*
import kotlin.math.*

private val wheelColors=listOf(Color.Red,Color.Yellow,Color.Green,Color.Cyan,Color.Blue,Color.Magenta,Color.Red)
private val hueBrush=Brush.sweepGradient(wheelColors)

@Composable internal fun TextColorWheelButton(onClick:()->Unit) {
    Canvas(Modifier.size(32.dp).semantics {contentDescription="Choose custom color"}.clickable(onClick=onClick)) {
        drawCircle(hueBrush)
        drawCircle(Brush.radialGradient(listOf(Color.White,Color.Transparent),radius=size.minDimension/2))
        drawCircle(PanelBorder,style=Stroke(1.dp.toPx()))
    }
}

@Composable internal fun TextColorWheelDialog(label:String,initial:Int,onClose:()->Unit,onApply:(Int)->Unit) {
    val hsv=remember(initial){FloatArray(3).also {android.graphics.Color.colorToHSV(initial,it)}}
    var hue by remember {mutableFloatStateOf(hsv[0])}
    var saturation by remember {mutableFloatStateOf(hsv[1])}
    var brightness by remember {mutableFloatStateOf(hsv[2])}
    var alpha by remember {mutableFloatStateOf(android.graphics.Color.alpha(initial)/255f)}
    val chosen=android.graphics.Color.HSVToColor((alpha*255).roundToInt(),floatArrayOf(hue,saturation,brightness))
    var hex by remember {mutableStateOf("%08X".format(initial))}
    val parsed=hex.toLongOrNull(16)?.takeIf {hex.length==6||hex.length==8}
    fun syncHex() {hex="%08X".format(android.graphics.Color.HSVToColor((alpha*255).roundToInt(),floatArrayOf(hue,saturation,brightness)))}
    fun setHex(value:String) {
        hex=value.removePrefix("#").filter {it in '0'..'9'||it.lowercaseChar() in 'a'..'f'}.take(8)
        val number=hex.toLongOrNull(16)?:return
        if(hex.length!=6&&hex.length!=8)return
        val argb=if(hex.length==6)(number or 0xFF000000L).toInt()else number.toInt()
        val next=FloatArray(3);android.graphics.Color.colorToHSV(argb,next)
        // Grey/black have no defined hue; retain the last chosen hue for further adjustments.
        if(next[1]>0f&&next[2]>0f)hue=next[0]
        saturation=next[1];brightness=next[2];alpha=android.graphics.Color.alpha(argb)/255f
    }
    AlertDialog(onDismissRequest=onClose,title={Text(label)},text={
        Column(Modifier.fillMaxWidth().heightIn(max=410.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).semantics {contentDescription="Hue and saturation wheel"}
                .pointerInput(Unit) {
                    fun select(point:Offset) {
                        val delta=point-Offset(size.width/2f,size.height/2f)
                        val radius=(minOf(size.width,size.height)/2f-8.dp.toPx()).coerceAtLeast(1f)
                        if(delta.getDistance()>0.5f)hue=((atan2(delta.y,delta.x)*180f/PI.toFloat())+360f)%360f
                        saturation=(delta.getDistance()/radius).coerceIn(0f,1f)
                        syncHex()
                    }
                    awaitEachGesture {
                        val down=awaitFirstDown();down.consume();select(down.position)
                        val pointer=down.id
                        do {
                            val event=awaitPointerEvent()
                            val change=event.changes.firstOrNull {it.id==pointer}?:break
                            if(change.pressed)select(change.position)
                            event.changes.forEach {it.consume()}
                        } while(change.pressed)
                    }
                }) {
                val radius=(size.minDimension/2-8.dp.toPx()).coerceAtLeast(1f)
                drawCircle(hueBrush,radius)
                drawCircle(Brush.radialGradient(listOf(Color.White,Color.Transparent),radius=radius),radius)
                drawCircle(Color.Black.copy(alpha=1f-brightness),radius)
                val angle=hue*PI.toFloat()/180f
                val point=center+Offset(cos(angle),sin(angle))*radius*saturation
                drawCircle(Color.Black,9.dp.toPx(),point,style=Stroke(3.dp.toPx()))
                drawCircle(Color.White,9.dp.toPx(),point,style=Stroke(1.5.dp.toPx()))
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).background(Color(chosen),CircleShape).border(1.dp,PanelBorder,CircleShape))
                OutlinedTextField(hex,::setHex,label={Text("Hex · RRGGBB / AARRGGBB")},singleLine=true,
                    isError=parsed==null,modifier=Modifier.weight(1f))
            }
            Text("Brightness · ${(brightness*100).roundToInt()}%",color=TextSecondary)
            Slider(brightness,{brightness=it;syncHex()},valueRange=0f..1f)
            Text("Opacity · ${(alpha*100).roundToInt()}%",color=TextSecondary)
            Slider(alpha,{alpha=it;syncHex()},valueRange=0f..1f)
        }
    },confirmButton={TextButton(onClick={
        parsed?.let {onApply(if(hex.length==6)(it or 0xFF000000L).toInt()else it.toInt())}
    },enabled=parsed!=null){Text("Apply")}},dismissButton={TextButton(onClick=onClose){Text("Cancel")}})
}
