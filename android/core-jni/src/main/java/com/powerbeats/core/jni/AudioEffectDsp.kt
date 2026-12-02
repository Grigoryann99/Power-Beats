package com.powerbeats.core.jni

import kotlin.math.*

/** Stateful, bounded streaming DSP shared by playback and export. No media/file access. */
class AudioEffectDsp(private val sampleRate:Int,private val channels:Int) {
    init {require(sampleRate in 8000..192000&&channels in 1..8)}
    private var settings=AudioEffectsSettings()
    private var timeScale=1f
    private val high=Array(2){Biquad(channels)}
    private val low=Array(2){Biquad(channels)}
    private var echo=Delay(1,channels)
    private var pre=Delay(1,channels)
    private var combs=emptyArray<Delay>()
    private var diffusion=emptyArray<Delay>()
    private var combFeedback=FloatArray(0)
    private val dampingState=Array(4){FloatArray(channels)}

    fun configure(value:AudioEffectsSettings,sourceTimeScale:Float=1f) {
        value.validate();require(sourceTimeScale.isFinite()&&sourceTimeScale in .125f..8f)
        if(value==settings&&sourceTimeScale==timeScale)return
        val previous=settings;val previousScale=timeScale
        settings=value;timeScale=sourceTimeScale
        if(previous.bypass!=value.bypass)reset()
        high.forEach {it.configure(value.highPassHz,value.highPassQ,true,sampleRate)}
        low.forEach {it.configure(value.lowPassHz,value.lowPassQ,false,sampleRate)}
        if(previous.highPassEnabled!=value.highPassEnabled||previous.filterSlopeDb!=value.filterSlopeDb)high.forEach {it.reset()}
        if(previous.lowPassEnabled!=value.lowPassEnabled||previous.filterSlopeDb!=value.filterSlopeDb)low.forEach {it.reset()}
        if(value.echoEnabled&&(previous.echoDelayMs!=value.echoDelayMs||!previous.echoEnabled||previousScale!=timeScale))
            echo=Delay((sampleRate*value.echoDelayMs/1000*timeScale).roundToInt().coerceAtLeast(1),channels)
        if(value.reverbEnabled&&(combs.isEmpty()||previous.reverbRoomSize!=value.reverbRoomSize||
                previous.reverbPreDelayMs!=value.reverbPreDelayMs||previousScale!=timeScale||!previous.reverbEnabled)) {
            val room=.65f+value.reverbRoomSize*.7f
            combs=floatArrayOf(.0253f,.0329f,.0391f,.0457f).map {Delay((sampleRate*it*room*timeScale).roundToInt().coerceAtLeast(1),channels)}.toTypedArray()
            diffusion=floatArrayOf(.005f,.0017f).map {Delay((sampleRate*it*timeScale).roundToInt().coerceAtLeast(1),channels)}.toTypedArray()
            pre=Delay((sampleRate*value.reverbPreDelayMs/1000*timeScale).roundToInt().coerceAtLeast(1),channels)
            dampingState.forEach {it.fill(0f)}
        }
        combFeedback=FloatArray(combs.size){i->.001.pow(combs[i].frames.toDouble()/sampleRate/timeScale/value.reverbDecaySeconds).toFloat().coerceAtMost(.98f)}
    }

    fun reset() {
        high.forEach {it.reset()};low.forEach {it.reset()};echo.clear();pre.clear()
        combs.forEach {it.clear()};diffusion.forEach {it.clear()};dampingState.forEach {it.fill(0f)}
    }

    /** Interleaved normalized PCM; histories persist across any buffer boundaries. */
    fun process(samples:FloatArray,frames:Int=samples.size/channels) {
        require(frames>=0&&frames.toLong()*channels<=samples.size)
        val s=settings
        if(!s.active())return
        val stages=if(s.filterSlopeDb==24)2 else 1
        for(frame in 0 until frames) {
            for(channel in 0 until channels) {
                val index=frame*channels+channel
                var value=samples[index]
                if(s.highPassEnabled)for(stage in 0 until stages)value=high[stage].tick(value,channel)
                if(s.lowPassEnabled)for(stage in 0 until stages)value=low[stage].tick(value,channel)
                if(s.echoEnabled) {
                    val delayed=echo.read(channel)
                    echo.write(value+delayed*s.echoFeedback,channel)
                    value=value*(1-s.echoMix)+delayed*s.echoMix
                }
                if(s.reverbEnabled) {
                    val dry=value
                    if(s.reverbPreDelayMs>0) {val delayed=pre.read(channel);pre.write(value,channel);value=delayed}
                    var wet=0f
                    for(i in combs.indices) {
                        val delayed=combs[i].read(channel)
                        val damped=delayed*(1-s.reverbDamping)+dampingState[i][channel]*s.reverbDamping
                        dampingState[i][channel]=if(abs(damped)<1e-15f)0f else damped
                        combs[i].write(value+damped*combFeedback[i],channel)
                        wet+=delayed*.25f
                    }
                    for(line in diffusion) {
                        val delayed=line.read(channel);val input=wet
                        wet=delayed-input;line.write(input+delayed*.5f,channel)
                    }
                    value=dry*(1-s.reverbMix)+wet*s.reverbMix
                }
                samples[index]=if(value.isFinite())value.coerceIn(-1f,32767f/32768)else 0f
            }
            if(s.echoEnabled)echo.advance()
            if(s.reverbEnabled) {pre.advance();combs.forEach {it.advance()};diffusion.forEach {it.advance()}}
        }
    }

    private class Delay(val frames:Int,channels:Int) {
        private val data=Array(channels){FloatArray(frames)}
        private var cursor=0
        fun read(channel:Int)=data[channel][cursor]
        fun write(value:Float,channel:Int){data[channel][cursor]=if(abs(value)<1e-15f)0f else value}
        fun advance(){if(++cursor==frames)cursor=0}
        fun clear(){data.forEach {it.fill(0f)};cursor=0}
    }
    private class Biquad(channels:Int) {
        private var b0=1.0;private var b1=0.0;private var b2=0.0;private var a1=0.0;private var a2=0.0
        private val z1=DoubleArray(channels);private val z2=DoubleArray(channels)
        fun configure(cutoff:Float,q:Float,high:Boolean,rate:Int) {
            val omega=2*PI*cutoff.coerceAtMost(rate*.45f)/rate;val cosine=cos(omega);val alpha=sin(omega)/(2*q);val a0=1+alpha
            val base=if(high)1+cosine else 1-cosine
            b0=base/2/a0;b1=(if(high)-base else base)/a0;b2=b0;a1=-2*cosine/a0;a2=(1-alpha)/a0
        }
        fun tick(input:Float,channel:Int):Float {
            val value=b0*input+z1[channel]
            z1[channel]=b1*input-a1*value+z2[channel];z2[channel]=b2*input-a2*value
            if(abs(z1[channel])<1e-15)z1[channel]=0.0
            if(abs(z2[channel])<1e-15)z2[channel]=0.0
            return value.toFloat()
        }
        fun reset(){z1.fill(0.0);z2.fill(0.0)}
    }
}
