package com.powerbeats.core.jni

/** Immutable, clip-local gain shared by the live PCM processor and final export. */
data class AudioGainEnvelope(
    val volume:Float=1f,val durationSeconds:Double=Double.POSITIVE_INFINITY,
    val fadeInSeconds:Float=0f,val fadeOutSeconds:Float=0f,
    val animationOffsetSeconds:Double=0.0,val keys:List<CurveKey> = emptyList()
) {
    val isUnity get()=volume==1f&&fadeInSeconds==0f&&fadeOutSeconds==0f&&keys.isEmpty()
    fun gainAt(localSeconds:Double):Float {
        val local=localSeconds.coerceAtLeast(0.0)
        var gain=keys.evaluate(local+animationOffsetSeconds,volume)
        if(!gain.isFinite())return 0f
        gain=gain.coerceIn(0f,4f)
        if(fadeInSeconds>0f)gain*=(local/fadeInSeconds).coerceIn(0.0,1.0).toFloat()
        if(fadeOutSeconds>0f)gain*=((durationSeconds-local)/fadeOutSeconds).coerceIn(0.0,1.0).toFloat()
        return gain
    }
}

fun Clip.audioGainEnvelope()=AudioGainEnvelope(volume,duration().toSeconds(),settings.fadeInSeconds,
    settings.fadeOutSeconds,settings.animationOffsetSeconds,
    settings.animation.firstOrNull {it.property==AnimatedProperty.Volume}?.keys.orEmpty().sortedBy {it.seconds})
