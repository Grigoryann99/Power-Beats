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

@Composable internal fun ColorStudioWorkspace(project:Project,clip:Clip,settings:MutableState<ClipSettings>,color:MutableState<ColorGrade>,
    playhead:TimeRational,onSeek:(TimeRational)->Unit={},onReset:()->Unit={},modifier:Modifier=Modifier,
    comparison:Boolean=false,onCompare:()->Unit={}) {
    var tab by rememberSaveable(clip.id){mutableStateOf("Adjust")}
    var parameter by rememberSaveable(clip.id){mutableIntStateOf(0)}
    var precise by remember {mutableStateOf(false)}
    var parameterMenu by remember {mutableStateOf(false)}
    val names=listOf("Exposure","Contrast","Saturation","Temperature","Tint","Vibrance","Shadows","Highlights")
    val a=settings.value.colorAdjustments
    val values=listOf(color.value.exposure,color.value.contrast*100,color.value.saturation,a.temperature,a.tint,a.vibrance,a.shadows,a.highlights)
    val range=when(parameter){0->-2f..2f;1->-80f..80f;else->-100f..100f}
    fun change(value:Float){
        when(parameter){0->color.value=color.value.copy(exposure=value);1->color.value=color.value.copy(contrast=value/100);2->color.value=color.value.copy(saturation=value)
            else->{val c=settings.value.colorAdjustments;settings.value=settings.value.copy(colorAdjustments=when(parameter){3->c.copy(temperature=value);4->c.copy(tint=value);5->c.copy(vibrance=value);6->c.copy(shadows=value);else->c.copy(highlights=value)})}}
    }
    Column(modifier.background(PanelBackground)) {
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically){
            listOf("Adjust","Curves","Wheels").forEach {name->TextButton(onClick={tab=name},modifier=Modifier.weight(1f)){Text(name,fontSize=12.sp,color=if(tab==name)AccentAmber else TextSecondary)}}
            IconButton(onClick=onCompare){Icon(Icons.Default.Compare,"Before and after",Modifier.size(20.dp),tint=if(comparison)AccentAmber else TextSecondary)}
        }
        when(tab){
            "Adjust"->Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(Modifier.fillMaxWidth().height(48.dp),verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.weight(1f)) {
                        TextButton(onClick={parameterMenu=true}){Text(names[parameter],color=TextPrimary,fontSize=15.sp);Icon(Icons.Default.ExpandMore,null,Modifier.size(18.dp))}
                        DropdownMenu(parameterMenu,{parameterMenu=false}) {names.forEachIndexed {i,name->
                            DropdownMenuItem(text={Text(name)},onClick={parameter=i;parameterMenu=false})
                        }}
                    }
                    TextButton(onClick={precise=true}){Text(String.format(java.util.Locale.US,"%.2f%s",values[parameter],if(parameter==0)" EV" else ""),fontSize=15.sp)}
                }
                Slider(values[parameter].coerceIn(range.start,range.endInclusive),::change,valueRange=range,modifier=Modifier.fillMaxWidth().height(48.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){TextButton(onClick={change(0f)}){Text("Reset ${names[parameter]}",fontSize=12.sp)};TextButton(onClick=onReset){Text("Reset grade",fontSize=12.sp)}}
            }
            "Curves"->AdvancedRgbCurves(settings,Modifier.weight(1f).fillMaxWidth())
            "Wheels"->Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                Text("Lift / Gamma / Gain",color=TextPrimary,fontSize=14.sp)
                ColorToneWheels(settings)
                var tone by remember {mutableIntStateOf(1)}
                Row {listOf("Shadows","Midtones","Highlights").forEachIndexed {i,name->TextButton(onClick={tone=i},modifier=Modifier.weight(1f)){Text(name,fontSize=11.sp,color=if(tone==i)AccentAmber else TextSecondary)}}}
                val input=listOf(.2f,.5f,.8f)[tone]
                val level=settings.value.curves.master.mapColor(input)-input
                InspectorSlider("Luma",level*100,-20f..20f,"%") {value->
                    val curves=settings.value.curves;val points=(curves.master.filterNot {abs(it.x-input)<.005f}+CurvePoint(input,(input+value/100).coerceIn(0f,1f))).sortedBy {it.x}
                    settings.value=settings.value.copy(curves=curves.copy(master=points))
                }
                TextButton(onClick={settings.value=settings.value.copy(curves=ColorCurves())}){Text("Reset RGB curves",fontSize=12.sp)}
            }
        }
    }
    if(precise)PrecisionDialog(names[parameter],listOf(names[parameter] to values[parameter].toDouble()),{precise=false}){v->
        if(v[0]<range.start||v[0]>range.endInclusive)false else {change(v[0].toFloat());true}
    }
}

@Composable private fun AdvancedRgbCurves(settings:MutableState<ClipSettings>,modifier:Modifier) {
    var channel by rememberSaveable {mutableIntStateOf(0)}
    var selected by remember(channel){mutableIntStateOf(0)}
    var precise by remember {mutableStateOf(false)}
    val state by rememberUpdatedState(settings)
    fun points()=listOf(state.value.curves.master,state.value.curves.red,state.value.curves.green,state.value.curves.blue)[channel].sortedBy {it.x}
    fun update(next:List<CurvePoint>){val curves=state.value.curves;state.value=state.value.copy(curves=when(channel){0->curves.copy(master=next);1->curves.copy(red=next);2->curves.copy(green=next);else->curves.copy(blue=next)})}
    val currentPoints by rememberUpdatedState(points())
    val currentSelected by rememberUpdatedState(selected)
    val updateLatest by rememberUpdatedState<(List<CurvePoint>)->Unit>(::update)
    val colors=listOf(AccentAmber,Color(0xFFFF6B75),Color(0xFF60D9A4),Color(0xFF6FA9FF))
    val curve=points();val index=selected.coerceIn(curve.indices);val point=curve[index]
    fun move(x:Float,y:Float){val list=currentPoints;val i=currentSelected.coerceIn(list.indices)
        val input=when(i){0->0f;list.lastIndex->1f;else->x.coerceIn(list[i-1].x+.001f,list[i+1].x-.001f)}
        updateLatest(list.toMutableList().apply {set(i,CurvePoint(input,y.coerceIn(0f,1f)))})
    }
    val moveLatest by rememberUpdatedState<(Float,Float)->Unit>(::move)
    Column(modifier.padding(horizontal=12.dp)) {
        Row(Modifier.fillMaxWidth().height(40.dp),verticalAlignment=Alignment.CenterVertically){
            listOf("RGB","R","G","B").forEachIndexed {i,name->TextButton(onClick={channel=i},modifier=Modifier.weight(1f)){Text(name,color=if(i==channel)colors[i] else TextSecondary,fontSize=12.sp)}}
            IconButton(onClick={update(ColorCurves.identity());selected=0}){Icon(Icons.Default.RestartAlt,"Reset channel",Modifier.size(19.dp))}
        }
        Canvas(Modifier.fillMaxWidth().weight(1f).clipToBounds().background(SlateDark)
            .pointerInput(channel){detectTapGestures {p->
                val x=((p.x-16.dp.toPx())/(size.width-32.dp.toPx())).coerceIn(.001f,.999f)
                val y=(1-(p.y-12.dp.toPx())/(size.height-24.dp.toPx())).coerceIn(0f,1f)
                val list=currentPoints;val hit=list.indices.minByOrNull {hypot((list[it].x-x)*size.width,(list[it].y-y)*size.height)}?.takeIf {hypot((list[it].x-x)*size.width,(list[it].y-y)*size.height)<22.dp.toPx()}
                if(hit!=null)selected=hit else if(list.size<32&&list.none {abs(it.x-x)<.003f}) {val next=(list+CurvePoint(x,y)).sortedBy {it.x};updateLatest(next);selected=next.indexOfFirst {it.x==x}}
            }}
            .pointerInput(channel){var dragging=false
                detectDragGestures(onDragStart={p->
                    val list=currentPoints;val w=size.width-32.dp.toPx();val h=size.height-24.dp.toPx()
                    val hit=list.indices.minByOrNull {(Offset(16.dp.toPx()+list[it].x*w,12.dp.toPx()+(1-list[it].y)*h)-p).getDistance()}?.takeIf {(Offset(16.dp.toPx()+list[it].x*w,12.dp.toPx()+(1-list[it].y)*h)-p).getDistance()<28.dp.toPx()}
                    dragging=hit!=null;if(hit!=null)selected=hit
                },onDragEnd={dragging=false},onDragCancel={dragging=false}) {change,_->if(dragging){change.consume();moveLatest((change.position.x-16.dp.toPx())/(size.width-32.dp.toPx()),1-(change.position.y-12.dp.toPx())/(size.height-24.dp.toPx()))}}
            }) {
            val left=16.dp.toPx();val top=12.dp.toPx();val w=(size.width-left*2).coerceAtLeast(1f);val h=(size.height-top*2).coerceAtLeast(1f)
            for(i in 0..4){val x=left+w*i/4;val y=top+h*i/4;drawLine(PanelBorder,Offset(x,top),Offset(x,top+h));drawLine(PanelBorder,Offset(left,y),Offset(left+w,y))}
            drawLine(TextDisabled,Offset(left,top+h),Offset(left+w,top))
            val path=Path();for(i in 0..128){val x=i/128f;val y=curve.mapColor(x);if(i==0)path.moveTo(left,top+(1-y)*h) else path.lineTo(left+x*w,top+(1-y)*h)}
            drawPath(path,colors[channel],style=Stroke(2.dp.toPx()))
            curve.forEachIndexed {i,p->drawCircle(if(i==index)Color.White else colors[channel],if(i==index)7.dp.toPx()else 5.dp.toPx(),Offset(left+p.x*w,top+(1-p.y)*h))}
        }
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={precise=true},modifier=Modifier.weight(1f)){Text("Input ${(point.x*255).roundToInt()}  /  Output ${(point.y*255).roundToInt()}",fontSize=12.sp)}
            IconButton(onClick={update(curve.filterIndexed {i,_->i!=index});selected=0},enabled=index!=0&&index!=curve.lastIndex){Icon(Icons.Default.DeleteOutline,"Delete curve point",Modifier.size(20.dp))}
        }
    }
    if(precise)PrecisionDialog("Curve point · 0–255",listOf("Input" to (point.x*255).toDouble(),"Output" to (point.y*255).toDouble()),{precise=false}) {v->
        if(v.any {it !in 0.0..255.0})false else {move(v[0].toFloat()/255,v[1].toFloat()/255);true}
    }
}
