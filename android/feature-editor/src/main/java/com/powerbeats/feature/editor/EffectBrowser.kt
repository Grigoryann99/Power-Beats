package com.powerbeats.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.EffectThumbnailRenderer
import com.powerbeats.core.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val thumbnailGate=Semaphore(1)
@Composable internal fun EffectBrowser(settings:MutableState<ClipSettings>,
    onAi:()->Unit,modifier:Modifier=Modifier) {
    var category by rememberSaveable {mutableStateOf("All")}
    var query by rememberSaveable {mutableStateOf("")}
    val categories=listOf("All","Blurs","Motion","Light","Style","Color")
    val context=LocalContext.current
    // The bundled original photograph never opens or decodes the user's video.
    val poster by produceState<Bitmap?>(null) {
        value=withContext(Dispatchers.IO){EffectThumbnailRenderer.loadSample(context)}
    }
    val cards=effectCards.filter {it.id=="none"||((category=="All"||it.category==category)&&it.title.contains(query,true))}
    val active=effectCards.firstOrNull {it.matches(settings.value)}
    Column(modifier.background(PanelBackground)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(query,{query=it},placeholder={Text("Search effects",fontSize=12.sp)},leadingIcon={Icon(Icons.Default.Search,null,Modifier.size(18.dp))},singleLine=true,modifier=Modifier.weight(1f))
            IconButton(onClick=onAi){Icon(Icons.Default.AutoAwesome,"AI Studio",tint=BrandCyan)}
        }
        ScrollableTabRow(categories.indexOf(category),containerColor=PanelBackground,edgePadding=4.dp) {
            categories.forEach {name->Tab(category==name,{category=name},text={Text(name,fontSize=12.sp)},modifier=Modifier.height(40.dp))}
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(active!=null&&active.id!="none") {
                Text(active.title,color=TextPrimary,fontSize=13.sp)
                when {
                    active.blur>0->InspectorSlider("Blur",settings.value.blur,0f..20f,"px"){settings.value=settings.value.copy(blur=it)}
                    active.vignette>0->InspectorSlider("Intensity",settings.value.vignette*100,0f..100f,"%"){settings.value=settings.value.copy(vignette=it/100)}
                    active.type!=VisualEffectType.None->{
                        val fx=settings.value.activeEffect
                        InspectorSlider("Intensity",fx.intensity*100,5f..100f,"%"){settings.value=settings.value.copy(activeEffect=fx.copy(intensity=it/100))}
                        when(fx.type){
                            VisualEffectType.MotionBlur,VisualEffectType.DirectionalBlur,VisualEffectType.RgbSplit->InspectorSlider("Angle",fx.parameter1*360,0f..360f,"°"){settings.value=settings.value.copy(activeEffect=fx.copy(parameter1=it/360))}
                            VisualEffectType.TiltShift->{
                                InspectorSlider("Focus",fx.parameter1*100,15f..85f,"%"){settings.value=settings.value.copy(activeEffect=fx.copy(parameter1=it/100))}
                                InspectorSlider("Width",fx.parameter2*100,10f..35f,"%"){settings.value=settings.value.copy(activeEffect=fx.copy(parameter2=it/100))}
                            }
                            VisualEffectType.CameraShake,VisualEffectType.StrobeFlash->InspectorSlider("Frequency",fx.parameter1*100,10f..100f,"%"){settings.value=settings.value.copy(activeEffect=fx.copy(parameter1=it/100))}
                            VisualEffectType.GlowBloom->InspectorSlider("Threshold",fx.parameter1*100,0f..100f,"%"){settings.value=settings.value.copy(activeEffect=fx.copy(parameter1=it/100))}
                            VisualEffectType.LightLeaks->Choice("Corner",listOf("Top left","Top right","Bottom left","Bottom right"),(fx.parameter1*4).toInt().coerceIn(0,3)){settings.value=settings.value.copy(activeEffect=fx.copy(parameter1=it/4f))}
                            VisualEffectType.NeonOutline->Choice("Color",listOf("Cyan","Pink","Green","Orange"),(fx.parameter1*4).toInt().coerceIn(0,3)){settings.value=settings.value.copy(activeEffect=fx.copy(parameter1=it/4f))}
                            else->Unit
                        }
                    }
                }
            }
            cards.chunked(3).forEach {row->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                row.forEach {card->EffectTile(card,poster,active?.id==card.id,{settings.value=card.applyTo(settings.value)},Modifier.weight(1f))}
                repeat(3-row.size){Spacer(Modifier.weight(1f))}
            }}
        }
    }
}

@Composable private fun EffectTile(card:EffectCard,source:Bitmap?,selected:Boolean,onClick:()->Unit,modifier:Modifier) {
    val preview by produceState<Bitmap?>(null,card.id,source) {
        if(card.id!="none"&&source!=null)value=thumbnailGate.withPermit {runInterruptible(Dispatchers.Default){EffectThumbnailRenderer.render(source,card)}}
    }
    Column(modifier.clickable(onClick=onClick),horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(.82f).clip(RoundedCornerShape(9.dp)).background(PanelElevated)
            .border(if(selected)2.dp else 1.dp,if(selected)BrandCyan else PanelBorder,RoundedCornerShape(9.dp)),contentAlignment=Alignment.Center) {
            preview?.let {Image(it.asImageBitmap(),card.title,Modifier.fillMaxSize().padding(3.dp).clip(RoundedCornerShape(6.dp)),contentScale=ContentScale.Crop)}
            if(card.id=="none")Icon(Icons.Default.Block,"No effect",Modifier.size(25.dp),tint=TextSecondary)
            if(selected)Icon(Icons.Default.CheckCircle,null,Modifier.align(Alignment.TopEnd).padding(5.dp).size(19.dp),tint=BrandCyan)
        }
        Text(card.title,color=if(selected)BrandCyan else TextPrimary,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(top=5.dp))
    }
}
