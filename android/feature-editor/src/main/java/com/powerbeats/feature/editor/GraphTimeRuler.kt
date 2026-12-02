package com.powerbeats.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*

/** A dedicated scrub target keeps playhead gestures separate from curve keys and handles. */
@Composable internal fun GraphTimeRuler(clip:Clip,localSeconds:Double,onSeek:(TimeRational)->Unit,
    onScrub:(TimeRational)->Unit,onScrubStart:()->Unit,onScrubEnd:()->Unit) {
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val start by rememberUpdatedState(onScrubStart)
    val end by rememberUpdatedState(onScrubEnd)
    var dragging by remember {mutableStateOf(false)}
    val duration=clip.duration().toSeconds().coerceAtLeast(.001)
    DisposableEffect(clip.id){onDispose {if(dragging)end()}}
    Canvas(Modifier.fillMaxWidth().height(44.dp).background(PanelBackground)
        .semantics {contentDescription="Graph timeline. Drag to scrub."}
        .pointerInput(clip.id,duration){detectTapGestures {p->
            val w=(size.width-48.dp.toPx()).coerceAtLeast(1f)
            seek(clip.placement.timelineIn+TimeRational.fromSeconds(((p.x-40.dp.toPx())/w).coerceIn(0f,1f)*duration))
        }}
        .pointerInput(clip.id,duration){
            fun move(x:Float){val w=(size.width-48.dp.toPx()).coerceAtLeast(1f)
                scrub(clip.placement.timelineIn+TimeRational.fromSeconds(((x-40.dp.toPx())/w).coerceIn(0f,1f)*duration))}
            detectHorizontalDragGestures(onDragStart={dragging=true;start();move(it.x)},
                onDragEnd={if(dragging)end();dragging=false},onDragCancel={if(dragging)end();dragging=false}){change,_->change.consume();move(change.position.x)}
        }) {
        val left=40.dp.toPx();val w=(size.width-left-8.dp.toPx()).coerceAtLeast(1f)
        val count=(w/64.dp.toPx()).toInt().coerceIn(2,8)
        val paint=android.graphics.Paint().apply {color=android.graphics.Color.LTGRAY;textSize=10.sp.toPx();isAntiAlias=true}
        for(i in 0..count){val x=left+w*i/count
            drawLine(PanelBorder,Offset(x,size.height-12.dp.toPx()),Offset(x,size.height))
            val text=studioTimecode(duration*i/count)
            drawContext.canvas.nativeCanvas.drawText(text,(x-paint.measureText(text)/2).coerceIn(0f,(size.width-paint.measureText(text)).coerceAtLeast(0f)),15.dp.toPx(),paint)
        }
        val x=left+w*(localSeconds/duration).toFloat().coerceIn(0f,1f)
        drawLine(BrandCyan,Offset(x,18.dp.toPx()),Offset(x,size.height),2.dp.toPx())
        val marker=Path().apply {moveTo(x-6.dp.toPx(),size.height-10.dp.toPx());lineTo(x+6.dp.toPx(),size.height-10.dp.toPx());lineTo(x,size.height);close()}
        drawPath(marker,BrandCyan)
    }
}
