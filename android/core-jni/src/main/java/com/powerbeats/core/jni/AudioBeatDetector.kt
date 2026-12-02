package com.powerbeats.core.jni

import kotlin.math.*

data class DetectedBeats(val seconds:List<Double>,val bpm:Float?)

/** Streaming spectral onsets. Stores a compact envelope, never the decoded song. */
class AudioBeatDetector(private val sampleRate:Int) {
    init {require(sampleRate in 4000..48000)}
    private val size=512
    private val hop=128
    private val ring=FloatArray(size)
    private val real=DoubleArray(size)
    private val imaginary=DoubleArray(size)
    private val previous=DoubleArray(size/2)
    private val window=DoubleArray(size){.5-.5*cos(2*PI*it/(size-1))}
    private val flux=ArrayList<Float>()
    private val times=ArrayList<Double>()
    private var cursor=0
    private var samples=0L

    fun accept(value:Float) {
        ring[cursor]=value.coerceIn(-1f,1f);cursor=(cursor+1)%size;samples++
        if(samples<size||samples%hop!=0L)return
        var energy=0.0
        for(i in 0 until size) {val v=ring[(cursor+i)%size].toDouble();energy+=v*v;real[i]=v*window[i];imaginary[i]=0.0}
        fft(real,imaginary)
        var onset=0.0
        for(bin in 1 until size/2) {
            val magnitude=ln(1+sqrt(real[bin]*real[bin]+imaginary[bin]*imaginary[bin])/size*100)
            onset+=max(0.0,magnitude-previous[bin]);previous[bin]=magnitude
        }
        flux+=(if(energy/size<.00002)0.0 else onset/(size/2)).toFloat()
        times+=(samples-size/2).toDouble()/sampleRate
    }

    fun finish(sensitivity:Float=.5f):DetectedBeats {
        require(sensitivity.isFinite()&&sensitivity in 0f..1f)
        if(flux.size<3)return DetectedBeats(emptyList(),null)
        val envelope=FloatArray(flux.size){i->(flux[i]*2+flux[(i-1).coerceAtLeast(0)]+flux[(i+1).coerceAtMost(flux.lastIndex)])/4}
        val sum=DoubleArray(envelope.size+1);val squares=DoubleArray(envelope.size+1)
        envelope.forEachIndexed {i,v->sum[i+1]=sum[i]+v;squares[i+1]=squares[i]+v*v}
        val radius=(sampleRate.toDouble()/hop*.5).roundToInt().coerceAtLeast(2)
        val selected=mutableListOf<Int>()
        val separation=.24-.1*sensitivity
        for(i in 1 until envelope.lastIndex) {
            if(envelope[i]<=envelope[i-1]||envelope[i]<envelope[i+1])continue
            val from=(i-radius).coerceAtLeast(0);val to=(i+radius+1).coerceAtMost(envelope.size)
            val mean=(sum[to]-sum[from])/(to-from)
            val deviation=sqrt(max(0.0,(squares[to]-squares[from])/(to-from)-mean*mean))
            if(envelope[i]<max(.0015,mean+(1.35-.9*sensitivity)*deviation))continue
            val last=selected.lastOrNull()
            if(last!=null&&times[i]-times[last]<separation) {
                if(envelope[i]>envelope[last])selected[selected.lastIndex]=i
            }else selected+=i
        }
        val peaks=selected.map {times[it]}
        if(peaks.size<3)return DetectedBeats(peaks,null)
        // Tempo is an estimate from repeated onset spacing, not a fabricated quantized marker grid.
        val intervals=peaks.zipWithNext {a,b->b-a}.filter {it in .2..2.0}
        if(intervals.size<2)return DetectedBeats(peaks,null)
        val candidates=FloatArray(201)
        for(interval in intervals) {
            var bpm=60/interval
            while(bpm<60)bpm*=2
            while(bpm>200)bpm/=2
            for(n in 60..200)candidates[n]+=exp(-((n-bpm)/2.5).pow(2)).toFloat()
        }
        val best=(60..200).maxByOrNull {candidates[it]}?:return DetectedBeats(peaks,null)
        val support=intervals.count {interval->var bpm=60/interval;while(bpm<60)bpm*=2;while(bpm>200)bpm/=2;abs(bpm-best)<6}
        return DetectedBeats(peaks,if(support>=intervals.size*.4)best.toFloat()else null)
    }

    private fun fft(re:DoubleArray,im:DoubleArray) {
        var j=0
        for(i in 1 until size) {
            var bit=size shr 1
            while(j and bit!=0){j=j xor bit;bit=bit shr 1};j=j xor bit
            if(i<j){val r=re[i];re[i]=re[j];re[j]=r;val v=im[i];im[i]=im[j];im[j]=v}
        }
        var length=2
        while(length<=size) {
            val angle=-2*PI/length;val stepR=cos(angle);val stepI=sin(angle)
            for(start in 0 until size step length) {
                var wr=1.0;var wi=0.0
                for(k in 0 until length/2) {
                    val a=start+k;val b=a+length/2;val tr=wr*re[b]-wi*im[b];val ti=wr*im[b]+wi*re[b]
                    re[b]=re[a]-tr;im[b]=im[a]-ti;re[a]+=tr;im[a]+=ti
                    val next=wr*stepR-wi*stepI;wi=wr*stepI+wi*stepR;wr=next
                }
            }
            length=length shl 1
        }
    }
}
