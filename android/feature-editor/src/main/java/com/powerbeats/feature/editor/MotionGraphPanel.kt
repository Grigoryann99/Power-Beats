package com.powerbeats.feature.editor

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.ui.theme.*
import kotlin.math.*

@Composable internal fun MotionGraphPanel(project:Project,clip:Clip,settings:MutableState<ClipSettings>,modifier:Modifier=Modifier,
    onClose:()->Unit={},onSeek:(TimeRational)->Unit={},onScrub:(TimeRational)->Unit=onSeek,
    onScrubStart:()->Unit={},onScrubEnd:()->Unit={}) {
    var property by rememberSaveable(clip.id){mutableStateOf(AnimatedProperty.PositionX)}
    var selected by remember(property,clip.id){mutableIntStateOf(0)}
    var channelMenu by remember {mutableStateOf(false)}
    var easingMenu by remember {mutableStateOf(false)}
    var precision by remember {mutableStateOf<String?>(null)}
    var smoothing by remember(property,clip.id) {mutableStateOf(false)}
    var smoothStrength by remember {mutableFloatStateOf(1f)}
    var dragKind by remember(property){mutableIntStateOf(-1)}
    var frozenBounds by remember {mutableStateOf<Pair<Float,Float>?>(null)}
    val available=if(project.tracks.firstOrNull {it.id==clip.placement.trackId}?.trackType==TrackType.Audio)listOf(AnimatedProperty.Volume)else AnimatedProperty.entries.filterNot {clip.isTextLayer&&it==AnimatedProperty.Volume}
    LaunchedEffect(clip.id){if(property !in available)property=available.first()}
    val currentState by rememberUpdatedState(settings)
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val startScrub by rememberUpdatedState(onScrubStart)
    val endScrub by rememberUpdatedState(onScrubEnd)
    var scrubbing by remember {mutableStateOf(false)}
    DisposableEffect(clip.id){onDispose {if(scrubbing)endScrub()}}
    val origin=settings.value.animationOffsetSeconds
    val duration=clip.duration().toSeconds().coerceAtLeast(.001)
    val fallback=when(property){AnimatedProperty.PositionX->settings.value.positionX;AnimatedProperty.PositionY->settings.value.positionY;AnimatedProperty.Zoom->settings.value.zoom;AnimatedProperty.Rotation->settings.value.rotation;AnimatedProperty.Volume->clip.volume;else->1f}
    val factor=when(property){AnimatedProperty.PositionX->project.width.toFloat();AnimatedProperty.PositionY->project.height.toFloat();AnimatedProperty.Rotation->1f;else->100f}
    val unit=when(property){AnimatedProperty.PositionX,AnimatedProperty.PositionY->"px";AnimatedProperty.Rotation->"°";else->"%"}
    val label=when(property){AnimatedProperty.PositionX->"Position X";AnimatedProperty.PositionY->"Position Y";AnimatedProperty.TextOpacity->"Text opacity";else->property.name}
    val stroke=when(property){AnimatedProperty.PositionX->Color(0xFFFF6B75);AnimatedProperty.PositionY->Color(0xFF60D9A4);AnimatedProperty.Zoom->Color(0xFFB794FF);else->AccentAmber}
    val keys=settings.value.animation.firstOrNull {it.property==property}?.keys?.sortedBy {it.seconds}?:emptyList()
    val currentKeys by rememberUpdatedState(keys)
    val currentSelected by rememberUpdatedState(selected)
    val currentFallback by rememberUpdatedState(fallback)
    val local=(project.playheadPosition-clip.placement.timelineIn).toSeconds().coerceIn(0.0,duration)+origin
    val key=keys.getOrNull(selected)
    val segmentIndex=keys.easingSegment(selected)
    val segment=keys.getOrNull(segmentIndex)
    val segmentEnd=keys.getOrNull(segmentIndex+1)
    LaunchedEffect(clip.id,property) {selected=keys.indices.minByOrNull {abs(keys[it].seconds-local)}?:0}
    LaunchedEffect(keys.size) {if(selected>keys.lastIndex)selected=keys.lastIndex.coerceAtLeast(0)}
    fun update(next:List<CurveKey>){val state=currentState;state.value=state.value.withAnimationKeys(property,next)}
    val updateLatest by rememberUpdatedState<(List<CurveKey>)->Unit>(::update)
    fun bound(value:Float)=when(property){AnimatedProperty.Zoom->value.coerceIn(.1f,8f);AnimatedProperty.PositionX,AnimatedProperty.PositionY->value.coerceIn(-4f,4f);AnimatedProperty.Rotation->value.coerceIn(-3600f,3600f);AnimatedProperty.Volume->value.coerceIn(0f,4f);else->value.coerceIn(0f,1f)}
    val handles=keys.zipWithNext().flatMap {(a,b)->if(a.interpolation==CurveInterpolation.Bezier)listOf(a.outgoingValue(b),a.incomingValue(b))else emptyList()}
    val samples=(0..60).map {keys.evaluate(origin+duration*it/60,currentFallback)}+keys.map {it.value}+handles+fallback
    val low=samples.minOrNull()?:fallback;val high=samples.maxOrNull()?:fallback
    val span=max(high-low,when(property){AnimatedProperty.Rotation->180f;AnimatedProperty.Zoom->2f;else->1f})
    val autoBounds=if(property==AnimatedProperty.Volume||property==AnimatedProperty.TextOpacity)
        (min(low,0f)-.05f to max(high,1f)+.05f) else (low-span*.25f to high+span*.25f)
    val bounds=frozenBounds?:autoBounds
    val liveBounds by rememberUpdatedState(bounds)
    val frameTolerance=.5/project.frameRate.coerceAtLeast(1.0)
    val keyAtPlayhead=keys.indexOfFirst {abs(it.seconds-local)<=frameTolerance}
    fun selectKey(index:Int){keys.getOrNull(index)?.let {selected=index;onSeek(clip.placement.timelineIn+TimeRational.fromSeconds(it.seconds-origin))}}
    fun add(){
        val next=keys.addingKeyframe(local,fallback,frameTolerance)
        update(next);selected=next.indices.minByOrNull {abs(next[it].seconds-local)}?:0
        onSeek(clip.placement.timelineIn+TimeRational.fromSeconds(next[selected].seconds-origin))
    }
    Column(modifier.background(PanelBackground).padding(horizontal=10.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(onClick={channelMenu=true},contentPadding=PaddingValues(horizontal=4.dp)) {
                    Text(if(property==AnimatedProperty.Zoom)"Scale" else label,color=stroke,fontSize=12.sp,maxLines=1)
                    Icon(Icons.Default.ExpandMore,null,Modifier.size(17.dp))
                }
                DropdownMenu(channelMenu,{channelMenu=false}) {
                    available.forEach {p->DropdownMenuItem(text={Text(when(p){AnimatedProperty.Zoom->"Scale";AnimatedProperty.PositionX->"Position X";AnimatedProperty.PositionY->"Position Y";AnimatedProperty.TextOpacity->"Text opacity";else->p.name})},
                        onClick={property=p;selected=0;channelMenu=false})}
                    HorizontalDivider();DropdownMenuItem(text={Text("Reset channel")},onClick={update(emptyList());selected=0;channelMenu=false})
                }
            }
            IconButton(onClick={selectKey(selected-1)},enabled=selected>0,modifier=Modifier.size(36.dp)){Icon(Icons.Default.ChevronLeft,"Previous keyframe",Modifier.size(20.dp))}
            IconButton(onClick={selectKey(selected+1)},enabled=selected<keys.lastIndex,modifier=Modifier.size(36.dp)){Icon(Icons.Default.ChevronRight,"Next keyframe",Modifier.size(20.dp))}
            IconButton(onClick={if(keyAtPlayhead>=0)selectKey(keyAtPlayhead)else add()},modifier=Modifier.size(40.dp)) {
                Icon(if(keyAtPlayhead>=0)Icons.Default.Diamond else Icons.Default.Add,if(keyAtPlayhead>=0)"Select keyframe" else "Add keyframe",Modifier.size(20.dp),tint=AccentAmber)
            }
            IconButton(onClick={if(key!=null){
                onSeek(clip.placement.timelineIn+TimeRational.fromSeconds(key.seconds-origin))
                update(keys.filterIndexed {i,_->i!=selected});selected=(selected-1).coerceAtLeast(0)
            }},enabled=key!=null,modifier=Modifier.size(40.dp)){Icon(Icons.Default.DeleteOutline,"Delete keyframe",Modifier.size(20.dp))}
            IconButton(onClick={precision="handles"},enabled=segment!=null,modifier=Modifier.size(40.dp)){Icon(Icons.Default.Tune,"Exact Bezier handle controls",Modifier.size(20.dp))}
        }
        GraphTimeRuler(clip,(local-origin).coerceIn(0.0,duration),onSeek,onScrub,onScrubStart,onScrubEnd)
        Canvas(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(SlateDark)
            .pointerInput(property,clip.id){detectTapGestures(onDoubleTap={p->
                val w=(size.width-48.dp.toPx()).coerceAtLeast(1f);val h=(size.height-16.dp.toPx()).coerceAtLeast(1f)
                val (min,max)=liveBounds
                val t=origin+((p.x-40.dp.toPx())/w).coerceIn(0f,1f)*duration
                val value=bound(min+(1-(p.y-8.dp.toPx())/h)*(max-min))
                val base=currentKeys
                val existing=base.firstOrNull {abs(it.seconds-t)<=frameTolerance}
                val next=(base.filterNot {it==existing}+(existing?.copy(value=value)?:CurveKey(t,value))).sortedBy {it.seconds}
                updateLatest(next);selected=next.indexOfFirst {it.seconds==(existing?.seconds?:t)}
                seek(clip.placement.timelineIn+TimeRational.fromSeconds(next[selected].seconds-origin))
            },onTap={p->
                val list=currentKeys;val (min,max)=liveBounds;val w=(size.width-48.dp.toPx()).coerceAtLeast(1f);val h=(size.height-16.dp.toPx()).coerceAtLeast(1f)
                fun point(k:CurveKey)=Offset(40.dp.toPx()+((k.seconds-origin)/duration).toFloat()*w,8.dp.toPx()+(1-(k.value-min)/(max-min))*h)
                val hit=list.indices.minByOrNull {(point(list[it])-p).getDistance()}?.takeIf {(point(list[it])-p).getDistance()<24.dp.toPx()}
                if(hit!=null){selected=hit;seek(clip.placement.timelineIn+TimeRational.fromSeconds(list[hit].seconds-origin))}
                else seek(clip.placement.timelineIn+TimeRational.fromSeconds(((p.x-40.dp.toPx())/w).coerceIn(0f,1f)*duration))
            })}
            .pointerInput(property,clip.id){
                var grabbed=0
                detectDragGestures(onDragStart={p->
                    val list=currentKeys;val (min,max)=liveBounds;val w=(size.width-48.dp.toPx()).coerceAtLeast(1f);val h=(size.height-16.dp.toPx()).coerceAtLeast(1f)
                    fun point(t:Double,v:Float)=Offset(40.dp.toPx()+((t-origin)/duration).toFloat()*w,8.dp.toPx()+(1-(v-min)/(max-min))*h)
                    val i=list.easingSegment(currentSelected);val a=list.getOrNull(i);val b=list.getOrNull(i+1)
                    dragKind=-1;frozenBounds=liveBounds
                    if(a!=null&&b!=null&&a.interpolation==CurveInterpolation.Bezier){
                        val out=point(a.seconds+(b.seconds-a.seconds)*a.outX,a.outgoingValue(b))
                        val incoming=point(a.seconds+(b.seconds-a.seconds)*a.inX,a.incomingValue(b))
                        if((p-out).getDistance()<20.dp.toPx())dragKind=1
                        else if((p-incoming).getDistance()<20.dp.toPx())dragKind=2
                        grabbed=i
                    }
                    if(dragKind<0){val hit=list.indices.minByOrNull {(point(list[it].seconds,list[it].value)-p).getDistance()}?.takeIf {(point(list[it].seconds,list[it].value)-p).getDistance()<28.dp.toPx()}
                        if(hit!=null){selected=hit;grabbed=hit;dragKind=0}}
                    if(dragKind<0){dragKind=3;scrubbing=true;startScrub()
                        scrub(clip.placement.timelineIn+TimeRational.fromSeconds(((p.x-40.dp.toPx())/w).coerceIn(0f,1f)*duration))}
                },onDragEnd={if(scrubbing)endScrub();scrubbing=false;dragKind=-1;frozenBounds=null},
                    onDragCancel={if(scrubbing)endScrub();scrubbing=false;dragKind=-1;frozenBounds=null}) {change,_->
                    if(dragKind==3){change.consume();val w=(size.width-48.dp.toPx()).coerceAtLeast(1f)
                        scrub(clip.placement.timelineIn+TimeRational.fromSeconds(((change.position.x-40.dp.toPx())/w).coerceIn(0f,1f)*duration))
                    } else if(dragKind>=0){change.consume();val list=currentKeys;val a=list.getOrNull(grabbed)?:return@detectDragGestures
                        val (min,max)=liveBounds;val w=(size.width-48.dp.toPx()).coerceAtLeast(1f);val h=(size.height-16.dp.toPx()).coerceAtLeast(1f)
                        val t=origin+((change.position.x-40.dp.toPx())/w).coerceIn(0f,1f)*duration
                        val value=min+(1-(change.position.y-8.dp.toPx())/h)*(max-min)
                        val next=if(dragKind==0)a.copy(seconds=t.coerceIn(if(grabbed==0)origin else list[grabbed-1].seconds+.00001,
                            if(grabbed==list.lastIndex)origin+duration else list[grabbed+1].seconds-.00001),value=bound(value))
                        else {
                            val b=list.getOrNull(grabbed+1)?:return@detectDragGestures
                            val hx=((t-a.seconds)/(b.seconds-a.seconds)).toFloat().coerceIn(0f,1f)
                            if(dragKind==1)a.copy(outX=hx.coerceAtMost(a.inX),outValue=bound(value))else a.copy(inX=hx.coerceAtLeast(a.outX),inValue=bound(value))
                        }
                        updateLatest(list.toMutableList().apply {set(grabbed,next)})
                        if(dragKind==0)seek(clip.placement.timelineIn+TimeRational.fromSeconds(next.seconds-origin))
                    }
                }
            }) {
            val left=40.dp.toPx();val top=8.dp.toPx();val w=(size.width-left-8.dp.toPx()).coerceAtLeast(1f);val h=(size.height-16.dp.toPx()).coerceAtLeast(1f)
            val (min,max)=bounds
            fun point(t:Double,v:Float)=Offset(left+((t-origin)/duration).toFloat()*w,top+(1-(v-min)/(max-min))*h)
            val text=android.graphics.Paint().apply {color=android.graphics.Color.LTGRAY;textSize=11.sp.toPx();isAntiAlias=true}
            val divisions=(w/64.dp.toPx()).toInt().coerceIn(2,8)
            for(i in 0..divisions){val x=left+w*i/divisions;drawLine(PanelBorder,Offset(x,top),Offset(x,top+h))}
            for(i in 0..2){val y=top+h*i/2;drawLine(PanelBorder,Offset(left,y),Offset(left+w,y));drawContext.canvas.nativeCanvas.drawText(String.format(java.util.Locale.US,"%.0f",(max-(max-min)*i/2)*factor),1.dp.toPx(),y+4.dp.toPx(),text)}
            val path=Path();for(i in 0..100){val t=origin+duration*i/100;val p=point(t,keys.evaluate(t,fallback));if(i==0)path.moveTo(p.x,p.y)else path.lineTo(p.x,p.y)}
            drawPath(path,stroke,style=Stroke(2.dp.toPx()))
            if(keys.isEmpty())drawContext.canvas.nativeCanvas.drawText("Add a keyframe at the playhead",left+6.dp.toPx(),top+h-12.dp.toPx(),text)
            val current=point(local,keys.evaluate(local,fallback));drawLine(BrandCyan,Offset(current.x,top),Offset(current.x,top+h),1.5.dp.toPx())
            if(segment!=null&&segmentEnd!=null&&segment.interpolation==CurveInterpolation.Bezier){val b=segmentEnd;val a=point(segment.seconds,segment.value);val end=point(b.seconds,b.value)
                val out=point(segment.seconds+(b.seconds-segment.seconds)*segment.outX,segment.outgoingValue(b))
                val incoming=point(segment.seconds+(b.seconds-segment.seconds)*segment.inX,segment.incomingValue(b))
                drawLine(TextSecondary,a,out);drawLine(TextSecondary,end,incoming);drawCircle(TextPrimary,5.dp.toPx(),out);drawCircle(TextPrimary,5.dp.toPx(),incoming)
            }
            keys.forEachIndexed {i,k->val p=point(k.seconds,k.value);val r=if(i==selected)7.dp.toPx()else 5.dp.toPx()
                val diamond=Path().apply{moveTo(p.x,p.y-r);lineTo(p.x+r,p.y);lineTo(p.x,p.y+r);lineTo(p.x-r,p.y);close()};drawPath(diamond,if(i==selected)AccentAmber else stroke)}
        }
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={if(key==null)add()else precision="key"},modifier=Modifier.weight(1f)){Text(if(key==null)"+ Add a keyframe" else String.format(java.util.Locale.US,"%.2fs · %.1f %s",key.seconds-origin,key.value*factor,unit),fontSize=11.sp,maxLines=1)}
            TextButton(onClick={smoothing=true},enabled=keys.size>=2){Text("Smooth",fontSize=12.sp)}
            Box {TextButton(onClick={easingMenu=true},enabled=segment!=null){Text(segment?.easingPreset()?.label?:"Easing",fontSize=12.sp);Icon(Icons.Default.ExpandMore,null,Modifier.size(16.dp))}
                DropdownMenu(easingMenu,{easingMenu=false}) {MotionEasing.entries.forEach {preset->DropdownMenuItem(
                    text={Text(preset.label)},onClick={
                        update(keys.withEasing(selected,preset))
                        if(preset==MotionEasing.Custom&&segment!=null)precision="handles"
                        easingMenu=false
                    })}
                }
            }
        }
        if(segment!=null&&segmentEnd!=null&&abs(segment.value-segmentEnd.value)<.00001f&&segment.outValue==null&&segment.inValue==null)
            Text("Set different keyframe values to create motion.",color=TextSecondary,fontSize=10.sp)
    }
    if(smoothing) AlertDialog(onDismissRequest={smoothing=false},title={Text("Smooth · $label")},text={
        Column {
            Text("Softens the whole channel without moving keyframes. At 100%, neighbouring segments share a tangent and stay within their keyframe values.",fontSize=13.sp)
            Spacer(Modifier.height(12.dp))
            val softened=keys.smoothMotion(smoothStrength)
            Canvas(Modifier.fillMaxWidth().height(100.dp).background(SlateDark)){
                val span=(high-low).coerceAtLeast(.001f)
                fun path(list:List<CurveKey>)=Path().apply {for(i in 0..100){val x=size.width*i/100;val y=size.height*(.9f-.8f*(list.evaluate(origin+duration*i/100,fallback)-low)/span);if(i==0)moveTo(x,y)else lineTo(x,y)}}
                drawPath(path(keys),TextSecondary.copy(alpha=.5f),style=Stroke(1.dp.toPx()))
                drawPath(path(softened),stroke,style=Stroke(2.dp.toPx()))
            }
            Text("Strength ${(smoothStrength*100).roundToInt()}%",fontSize=12.sp,modifier=Modifier.padding(top=8.dp))
            Slider(smoothStrength,{smoothStrength=it},valueRange=0f..1f)
        }
    },confirmButton={TextButton(onClick={update(keys.smoothMotion(smoothStrength));smoothing=false}){Text("Apply")}},
        dismissButton={TextButton(onClick={smoothing=false}){Text("Cancel")}})
    if(precision!=null&&key!=null&&(precision=="key"||segment!=null))PrecisionDialog(if(precision=="key")"Keyframe · $label" else "Bezier handles",
        if(precision=="key")listOf("Time, seconds" to key.seconds-origin,"Value, $unit" to (key.value*factor).toDouble())
        else listOf("Outgoing time (0–1)" to segment!!.outX.toDouble(),"Outgoing value, $unit" to (segment.outgoingValue(segmentEnd!!)*factor).toDouble(),
            "Incoming time (0–1)" to segment.inX.toDouble(),"Incoming value, $unit" to (segment.incomingValue(segmentEnd!!)*factor).toDouble()),
        onDismiss={precision=null}){values->
        val next=if(precision=="key"){
            val t=values[0]+origin
            if(t<origin||t>origin+duration||keys.filterIndexed{i,_->i!=selected}.any {abs(it.seconds-t)<.00001})return@PrecisionDialog false
            key.copy(seconds=t,value=bound((values[1]/factor).toFloat()))
        }else {if(values[0] !in 0.0..1.0||values[2] !in 0.0..1.0||values[0]>values[2])return@PrecisionDialog false
            val outgoing=(values[1]/factor).toFloat();val incoming=(values[3]/factor).toFloat()
            if(!outgoing.isFinite()||!incoming.isFinite()||bound(outgoing)!=outgoing||bound(incoming)!=incoming)return@PrecisionDialog false
            segment!!.copy(interpolation=CurveInterpolation.Bezier,outX=values[0].toFloat(),outValue=outgoing,inX=values[2].toFloat(),inValue=incoming)}
        val target=if(precision=="key")selected else segmentIndex
        val nextKeys=keys.toMutableList().apply{set(target,next)}.sortedBy {it.seconds};update(nextKeys)
        if(precision=="key")selected=nextKeys.indexOf(next)
        if(precision=="key")seek(clip.placement.timelineIn+TimeRational.fromSeconds(next.seconds-origin));true
    }
}
