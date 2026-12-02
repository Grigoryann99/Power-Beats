package com.powerbeats.core.jni

import kotlin.math.*

/** Independent, absolute controls. Repeating a slider value never accumulates a grade. */
fun ColorAdjustments.applyTo(pixel:Int):Int {
    var r=(pixel shr 16 and 255)/255f;var g=(pixel shr 8 and 255)/255f;var b=(pixel and 255)/255f
    val warm=temperature/100f*.18f;val magenta=tint/100f*.12f
    r*=1+warm+magenta*.5f;g*=1-magenta;b*=1-warm+magenta*.5f
    val luma=.2126f*r+.7152f*g+.0722f*b
    val chroma=max(r,max(g,b))-min(r,min(g,b))
    val saturation=1+vibrance/100f*(1-chroma.coerceIn(0f,1f))
    r=luma+(r-luma)*saturation;g=luma+(g-luma)*saturation;b=luma+(b-luma)*saturation
    val brightness=luma.coerceIn(0f,1f);val inverse=1-brightness
    val tone=shadows*.003f*inverse*inverse+highlights*.003f*brightness*brightness
    fun channel(v:Float)=((v+tone).coerceIn(0f,1f)*255).roundToInt()
    return (pixel and -0x1000000) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}
