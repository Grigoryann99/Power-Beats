package com.powerbeats.feature.timeline

import android.content.Context
import android.util.AtomicFile
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.decodeAudioPcm
import com.powerbeats.core.ui.theme.BrandCyan
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.*
import java.security.MessageDigest
import kotlin.math.*

private data class WaveformSnapshot(val peaks:FloatArray,val complete:Boolean)
private class WaveformEntry(val builder:WaveformPeaks) {
    @Volatile var snapshot:WaveformSnapshot?=null
}
private object WaveformCache {
    private val memory=LruCache<String,WaveformEntry>(32)
    private val reader=Semaphore(1)
    fun key(asset:MediaAsset)="${asset.uri}|${asset.duration.toMicros()}|${asset.audioSampleRate}|${asset.audioChannels}"
    fun peek(key:String)=memory.get(key)?.snapshot
    private fun file(context:Context,key:String):AtomicFile {
        val hash=MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString(""){"%02x".format(it)}
        val directory=File(context.cacheDir,"timeline-waveforms-v1").apply {mkdirs()}
        return AtomicFile(File(directory,"$hash.peaks"))
    }
    private fun load(context:Context,key:String,duration:Long):WaveformSnapshot?=try {
        DataInputStream(file(context,key).openRead()).use {input->
            require(input.readInt()==0x50425731&&input.readLong()==duration)
            val count=input.readInt();require(count in 1..32768)
            val peaks=FloatArray(count){input.readFloat().also {require(it.isFinite()&&it in 0f..1f)}}
            WaveformSnapshot(peaks,true)
        }
    }catch(_:Exception){null}

    suspend fun read(context:Context,asset:MediaAsset,allowDecode:Boolean,update:(WaveformSnapshot)->Unit) {
        val key=key(asset);val duration=asset.duration.toMicros()
        if(duration<=0)return
        reader.withPermit {
            runInterruptible(Dispatchers.IO) {
                var entry=memory.get(key)
                if(entry==null) {
                    entry=WaveformEntry(WaveformPeaks(duration,ceil(asset.duration.toSeconds()*60).toInt().coerceIn(320,32768)))
                    entry.snapshot=load(context,key,duration)
                    memory.put(key,entry)
                }
                val current=entry
                current.snapshot?.let(update)
                if(current.snapshot?.complete==true||!allowDecode)return@runInterruptible
                val builder=current.builder
                var emittedAt=System.nanoTime()
                fun emit(complete:Boolean=false) {
                    if(builder.hasSamples) {
                        val snapshot=WaveformSnapshot(builder.snapshot(),complete)
                        current.snapshot=snapshot;update(snapshot)
                    }
                }
                try {
                    if(builder.nextUs<duration) {
                        if(Thread.currentThread().isInterrupted)throw InterruptedException("Waveform generation cancelled")
                        val from=TimeRational.fromMicros(builder.nextUs)
                        val clip=Clip("waveform","Waveform",asset.id,
                            ClipPlacement("A1",TimeRational.ZERO,asset.duration-from),TrimRange(from,asset.duration))
                        decodeAudioPcm(context,asset,clip) {bytes,rate,channels,time->
                            builder.addPcm16(bytes,rate,channels,time)
                            if(System.nanoTime()-emittedAt>=250_000_000L){emit();emittedAt=System.nanoTime()}
                        }
                    }
                    emit(complete=true)
                    current.snapshot?.takeIf {it.complete}?.let {snapshot->
                        val cache=file(context,key)
                        val stream=cache.startWrite()
                        try {
                            val output=DataOutputStream(stream)
                            output.writeInt(0x50425731);output.writeLong(duration);output.writeInt(snapshot.peaks.size)
                            snapshot.peaks.forEach {output.writeFloat(it)};output.flush();cache.finishWrite(stream)
                        }catch(error:Exception){cache.failWrite(stream)}
                    }
                } finally {if(current.snapshot?.complete!=true)emit()}
            }
        }
    }
}

@Composable internal fun AudioWaveformVisual(asset:MediaAsset?,clip:Clip,modifier:Modifier,allowDecode:Boolean) {
    val context=LocalContext.current
    val key=asset?.let(WaveformCache::key)
    val waveform by produceState(key?.let(WaveformCache::peek),key,allowDecode) {
        value=key?.let(WaveformCache::peek)
        if(asset==null||!asset.hasAudio)return@produceState
        if(value?.complete==true)return@produceState
        // Let short interactions settle; playback/beat analysis cancels generation, retaining progress.
        if(allowDecode)delay(300)
        try {WaveformCache.read(context,asset,allowDecode){value=it}}
        catch(cancelled:CancellationException){throw cancelled}
        catch(interrupted:InterruptedException){throw interrupted}
        catch(_:Exception){/* Keep real partial peaks; a visual failure must never stop playback. */}
    }
    val peaks=waveform?.peaks
    Canvas(modifier) {
        if(peaks==null||asset==null)return@Canvas
        val columns=ceil(size.width/2.dp.toPx()).toInt().coerceIn(1,2048)
        val shown=peaks.waveformWindow(asset.duration.toMicros(),clip.trimRange.sourceIn.toMicros(),
            clip.trimRange.sourceOut.toMicros(),clip.settings.reverse,columns)
        val maximum=shown.maxOrNull()?.coerceAtLeast(.1f)?:1f
        val path=Path()
        for(i in shown.indices) {
            val x=if(shown.size==1)0f else size.width*i/shown.lastIndex
            val y=size.height/2-shown[i]/maximum*size.height*.43f
            if(i==0)path.moveTo(x,y)else path.lineTo(x,y)
        }
        for(i in shown.indices.reversed()) {
            val x=if(shown.size==1)size.width else size.width*i/shown.lastIndex
            path.lineTo(x,size.height/2+shown[i]/maximum*size.height*.43f)
        }
        path.close();drawPath(path,BrandCyan.copy(alpha=.8f))
        drawLine(BrandCyan.copy(alpha=.45f),Offset(0f,size.height/2),Offset(size.width,size.height/2),.6.dp.toPx())
    }
}
