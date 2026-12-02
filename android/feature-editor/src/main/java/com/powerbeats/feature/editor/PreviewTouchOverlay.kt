package com.powerbeats.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.AccentAmber
import kotlin.math.min

@Composable internal fun PreviewTouchOverlay(clip:Clip,asset:MediaAsset,settings:MutableState<ClipSettings>,
    localSeconds:()->Double,crop:Boolean,onGraph:()->Unit,onTouchActive:(Boolean)->Unit) {
    val current by rememberUpdatedState(settings)
    val time by rememberUpdatedState(localSeconds)
    val openGraph by rememberUpdatedState(onGraph)
    val touchActive by rememberUpdatedState(onTouchActive)
    val haptics=LocalHapticFeedback.current
    var alignment by remember(clip.id) {mutableStateOf<SpatialSnapResult?>(null)}
    val sourceAspect=asset.width.coerceAtLeast(1).toFloat()/asset.height.coerceAtLeast(1)
    fun sourceRect(width:Float,height:Float):Rect {
        val w=min(width,height*sourceAspect);val h=w/sourceAspect
        return Rect((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2)
    }
    fun cropRect(source:Rect,s:ClipSettings)=Rect(source.left+source.width*s.cropLeft,source.top+source.height*s.cropTop,
        source.right-source.width*s.cropRight,source.bottom-source.height*s.cropBottom)
    Box(Modifier.fillMaxSize().pointerInput(clip.id,crop) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed=false)
            touchActive(true)
            try {while(true){val event=awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                if(event.changes.none {it.pressed})break}} finally {touchActive(false)}
        }
    }) {
        if(!crop) { Canvas(Modifier.fillMaxSize()
            .pointerInput(clip.id) {
                awaitEachGesture {
                    val down=awaitFirstDown(requireUnconsumed=false)
                    var raw=current.value
                    val snap=SpatialSnapState()
                    val t=time()
                    fun center(s:ClipSettings)=Offset((.5f+s.animated(AnimatedProperty.PositionX,t,s.positionX))*size.width,
                        (.5f+s.animated(AnimatedProperty.PositionY,t,s.positionY))*size.height)
                    val c=center(raw)
                    val source=sourceRect(size.width.toFloat(),size.height.toFloat())
                    val z=raw.animated(AnimatedProperty.Zoom,t,raw.zoom)
                    val radians=Math.toRadians(raw.animated(AnimatedProperty.Rotation,t,raw.rotation).toDouble())
                    val cs=kotlin.math.cos(radians).toFloat();val sn=kotlin.math.sin(radians).toFloat()
                    val corners=listOf(Offset(-source.width/2,-source.height/2),Offset(source.width/2,-source.height/2),
                        Offset(-source.width/2,source.height/2),Offset(source.width/2,source.height/2)).map {c+Offset((it.x*cs-it.y*sn)*z,(it.x*sn+it.y*cs)*z)}
                    val handle=corners.any {(down.position-it).getDistance()<26.dp.toPx()}
                    var moved=false;var multi=false;var distance=0f
                    var twist=0f;var zoomMotion=1f
                    do {
                        val event=awaitPointerEvent()
                        val pressed=event.changes.count {it.pressed}
                        multi=multi||pressed>1
                        val pan=event.calculatePan();val zoom=event.calculateZoom()
                        var rotation=event.calculateRotation()
                        if(handle&&pressed==1) {
                            val change=event.changes.first {it.pressed}
                            val pivot=center(raw);val before=change.previousPosition-pivot;val after=change.position-pivot
                            rotation=Math.toDegrees((kotlin.math.atan2(after.y.toDouble(),after.x.toDouble())-kotlin.math.atan2(before.y.toDouble(),before.x.toDouble()))).toFloat()
                            rotation=(rotation+540f)%360f-180f
                        }
                        distance+=pan.getDistance();twist+=rotation;zoomMotion*=zoom
                        if(distance>viewConfiguration.touchSlop||kotlin.math.abs(twist)>1f||kotlin.math.abs(zoomMotion-1f)>.01f)moved=true
                        if(moved&&event.changes.any {it.positionChanged()}) {
                            val centroid=if(handle&&pressed==1)center(raw) else event.calculateCentroid(useCurrent=false)
                            if(centroid.x.isFinite()&&centroid.y.isFinite()) {
                                raw=raw.touchTransform(t,centroid.x/size.width-.5f,centroid.y/size.height-.5f,
                                    if(handle&&pressed==1)0f else pan.x/size.width,if(handle&&pressed==1)0f else pan.y/size.height,
                                    zoom,rotation,size.width.toFloat()/size.height)
                                val result=snap.apply(raw,t,8.dp.toPx()/size.width,8.dp.toPx()/size.height)
                                alignment=result;current.value=result.settings
                                if(result.entered)haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            event.changes.forEach {if(it.positionChanged())it.consume()}
                        }
                    } while(event.changes.any {it.pressed})
                    if(!moved&&!multi&&!handle&&android.os.SystemClock.uptimeMillis()-down.uptimeMillis>=viewConfiguration.longPressTimeoutMillis)openGraph()
                    alignment=null
                }
            }) {
                val s=current.value;val t=time()
                val z=s.animated(AnimatedProperty.Zoom,t,s.zoom)
                val x=s.animated(AnimatedProperty.PositionX,t,s.positionX);val y=s.animated(AnimatedProperty.PositionY,t,s.positionY)
                val angle=s.animated(AnimatedProperty.Rotation,t,s.rotation)
                val rect=sourceRect(size.width,size.height)
                withTransform({translate(size.width*x,size.height*y);rotate(angle);scale(z,z)}) {
                    drawRect(AccentAmber,rect.topLeft,rect.size,style=Stroke(1.dp.toPx()/z))
                    listOf(rect.topLeft,rect.topRight,rect.bottomLeft,rect.bottomRight).forEach {
                        drawCircle(AccentAmber,6.dp.toPx()/z,it)
                        drawCircle(Color.White,6.dp.toPx()/z,it,style=Stroke(1.dp.toPx()/z))
                    }
                }
                if(alignment?.x==true)drawLine(AccentAmber.copy(alpha=.6f),Offset(size.width/2,0f),Offset(size.width/2,size.height))
                if(alignment?.y==true)drawLine(AccentAmber.copy(alpha=.6f),Offset(0f,size.height/2),Offset(size.width,size.height/2))
            }
            if(alignment?.angle==true)Text("${current.value.animated(AnimatedProperty.Rotation,time(),current.value.rotation).toInt()}°",color=AccentAmber,fontSize=14.sp,modifier=Modifier.align(Alignment.TopCenter).padding(8.dp))
            val s=current.value; val t=time()
            Text(String.format(java.util.Locale.US,"X %.0f%% · Y %.0f%% · %.1f° · %.2f×",s.animated(AnimatedProperty.PositionX,t,s.positionX)*100,s.animated(AnimatedProperty.PositionY,t,s.positionY)*100,s.animated(AnimatedProperty.Rotation,t,s.rotation),s.animated(AnimatedProperty.Zoom,t,s.zoom)),color=Color.White,fontSize=11.sp,modifier=Modifier.align(Alignment.BottomCenter).padding(6.dp))
        } else {
            Canvas(Modifier.fillMaxSize().pointerInput(clip.id) {
                var edge = -1
                var start=Offset.Zero
                var source=Rect.Zero
                var initial=ClipSettings()
                detectDragGestures(onDragStart={p->
                    source=sourceRect(size.width.toFloat(),size.height.toFloat());initial=current.value;start=p
                    val r=cropRect(source,initial)
                    val distance=listOf(kotlin.math.abs(p.x-r.left),kotlin.math.abs(p.x-r.right),kotlin.math.abs(p.y-r.top),kotlin.math.abs(p.y-r.bottom))
                    edge=distance.indices.minByOrNull {distance[it]}?.takeIf {distance[it]<32.dp.toPx()&&
                        p.x in (r.left-32.dp.toPx())..(r.right+32.dp.toPx())&&p.y in (r.top-32.dp.toPx())..(r.bottom+32.dp.toPx())}?:-1
                },onDragEnd={edge=-1},onDragCancel={edge=-1}) {change,_->
                    if(edge>=0){change.consume();val d=change.position-start
                        val updated=initial.touchCrop(edge,d.x/source.width,d.y/source.height)
                        current.value=current.value.copy(cropLeft=updated.cropLeft,cropRight=updated.cropRight,cropTop=updated.cropTop,cropBottom=updated.cropBottom)
                    }
                }
            }) {
                val source=sourceRect(size.width,size.height);val r=cropRect(source,current.value)
                val shade=Color.Black.copy(alpha=.62f)
                drawRect(shade,Offset.Zero,androidx.compose.ui.geometry.Size(size.width,r.top))
                drawRect(shade,Offset(0f,r.bottom),androidx.compose.ui.geometry.Size(size.width,size.height-r.bottom))
                drawRect(shade,Offset(0f,r.top),androidx.compose.ui.geometry.Size(r.left,r.height))
                drawRect(shade,Offset(r.right,r.top),androidx.compose.ui.geometry.Size(size.width-r.right,r.height))
                drawRect(AccentAmber,r.topLeft,r.size,style=Stroke(2.dp.toPx()))
                for(i in 1..2){val x=r.left+r.width*i/3;val y=r.top+r.height*i/3
                    drawLine(Color.White.copy(alpha=.6f),Offset(x,r.top),Offset(x,r.bottom))
                    drawLine(Color.White.copy(alpha=.6f),Offset(r.left,y),Offset(r.right,y))}
                listOf(Offset(r.left,r.center.y),Offset(r.right,r.center.y),Offset(r.center.x,r.top),Offset(r.center.x,r.bottom)).forEach {
                    drawCircle(AccentAmber,6.dp.toPx(),it);drawCircle(Color.Black,6.dp.toPx(),it,style=Stroke(1.dp.toPx()))}
            }
            Text("Drag crop edges · original source",color=Color.White,fontSize=10.sp,
                modifier=Modifier.align(Alignment.BottomCenter).padding(6.dp))
        }
    }
}
