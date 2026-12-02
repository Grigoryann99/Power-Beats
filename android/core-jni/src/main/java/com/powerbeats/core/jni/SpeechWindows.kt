package com.powerbeats.core.jni

data class SpeechWindow(val start:Double,val end:Double)

/** Bounded utterances from 20 ms PCM energy frames; leading/trailing silence stays out of captions. */
class SpeechWindows {
    private val windows=mutableListOf<SpeechWindow>()
    private var frame=0;private var start=-1;private var lastVoice=-1;private var nextMin=0
    fun accept(rms:Double) {
        if(rms>=.008) {
            if(start<0)start=maxOf(nextMin,frame-8)
            lastVoice=frame
        }
        if(start>=0&&(frame-lastVoice>=23||frame-start>=399)) {
            val end=if(frame-lastVoice>=23)minOf(frame,lastVoice+9) else frame+1
            if(end-start>=6)windows+=SpeechWindow(start*.02,end*.02)
            start=-1;nextMin=end
        }
        frame++
    }
    fun finish(duration:Double):List<SpeechWindow> {
        if(start>=0&&lastVoice>=start) {
            val end=minOf(frame,lastVoice+9)
            if(end>start)windows+=SpeechWindow(start*.02,end*.02)
            start=-1
        }
        return windows.map {it.copy(end=minOf(it.end,duration))}.filter {it.end>it.start}
    }
}
