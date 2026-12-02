package com.powerbeats.core.jni

import kotlin.math.*

/** Geometry is relative to glyph size, so the same shadow scales from preview to 4K export. */
data class TextShadowSettings(
    val color:Int=-16777216,val opacity:Float=180f/255f,
    val blur:Float=.1f,val distance:Float=.07211103f,val angle:Float=56.309933f,val spread:Float=0f
) {
    fun validate() {
        require(opacity.isFinite()&&opacity in 0f..1f&&blur.isFinite()&&blur in 0f..1.5f&&
            distance.isFinite()&&distance in 0f..2f&&angle.isFinite()&&angle in -180f..180f&&
            spread.isFinite()&&spread in 0f.. .5f){"Invalid text shadow settings"}
    }
    fun offset(textSize:Float):Pair<Float,Float> {
        val radians=angle*PI/180
        return (textSize*distance*cos(radians)).toFloat() to (textSize*distance*sin(radians)).toFloat()
    }
}
