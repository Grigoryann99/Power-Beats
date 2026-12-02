package com.powerbeats.core.jni

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** Source-based PCM envelope, independent of timeline position, trims, speed and visual edits. */
class WaveformPeaks(val durationUs:Long,val bins:Int) {
    init {require(durationUs>0&&bins in 1..32768)}
    private val values=FloatArray(bins)
    var nextUs=0L;private set
    var hasSamples=false;private set

    fun addPcm16(bytes:ByteArray,rate:Int,channels:Int,timeUs:Long) {
        require(rate>0&&channels in 1..8&&bytes.size%(channels*2)==0)
        val pcm=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val frames=bytes.size/(channels*2)
        for(frame in 0 until frames) {
            val time=timeUs+frame*1_000_000L/rate
            if(time<0||time>=durationUs)continue
            var peak=0f
            for(channel in 0 until channels)peak=maxOf(peak,abs(pcm.getShort((frame*channels+channel)*2).toInt())/32768f)
            val bin=(time.toDouble()/durationUs*bins).toInt().coerceIn(values.indices)
            values[bin]=maxOf(values[bin],peak);hasSamples=true
        }
        nextUs=maxOf(nextUs,(timeUs+frames*1_000_000L/rate).coerceIn(0,durationUs))
    }
    fun snapshot()=values.copyOf()
}

/** Aggregate maxima per display column so short transients survive zooming out. */
fun FloatArray.waveformWindow(durationUs:Long,inUs:Long,outUs:Long,reverse:Boolean,columns:Int):FloatArray {
    require(durationUs>0&&columns in 1..4096)
    if(isEmpty()||outUs<=inUs)return FloatArray(columns)
    val result=FloatArray(columns)
    for(column in result.indices) {
        val a=inUs+(outUs-inUs)*column.toDouble()/columns
        val b=inUs+(outUs-inUs)*(column+1.0)/columns
        if(b<=0||a>=durationUs)continue
        val from=floor(a/durationUs*size).toInt().coerceIn(indices)
        val to=(ceil(b/durationUs*size).toInt()-1).coerceIn(from,lastIndex)
        var peak=0f
        for(bin in from..to)peak=maxOf(peak,this[bin])
        result[if(reverse)result.lastIndex-column else column]=peak
    }
    return result
}

