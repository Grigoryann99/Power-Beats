package com.powerbeats.core.jni

import kotlin.math.abs

enum class MotionEasing(val label:String) {Linear("Linear"),Hold("Hold"),EaseIn("Ease In"),EaseOut("Ease Out"),EaseInOut("Ease In Out"),Custom("Custom Bezier")}
fun List<CurveKey>.easingSegment(selected:Int):Int=if(size<2)-1 else selected.coerceIn(0,lastIndex-1)
fun CurveKey.easingPreset():MotionEasing {
    if(interpolation==CurveInterpolation.Linear)return MotionEasing.Linear
    if(interpolation==CurveInterpolation.Hold)return MotionEasing.Hold
    if(outValue!=null||inValue!=null)return MotionEasing.Custom
    fun matches(x:Float,y:Float,z:Float,w:Float)=abs(outX-x)<.001f&&abs(outY-y)<.001f&&abs(inX-z)<.001f&&abs(inY-w)<.001f
    return when {
        matches(.42f,0f,1f,1f)->MotionEasing.EaseIn
        matches(0f,0f,.58f,1f)->MotionEasing.EaseOut
        matches(.42f,0f,.58f,1f)->MotionEasing.EaseInOut
        else->MotionEasing.Custom
    }
}
fun List<CurveKey>.withEasing(selected:Int,preset:MotionEasing):List<CurveKey> {
    val index=easingSegment(selected);if(index<0)return this
    val a=this[index]
    val base=if(preset==MotionEasing.Custom)a else a.copy(outValue=null,inValue=null)
    val next=when(preset) {
        MotionEasing.Linear->base.copy(interpolation=CurveInterpolation.Linear)
        MotionEasing.Hold->base.copy(interpolation=CurveInterpolation.Hold)
        MotionEasing.EaseIn->base.copy(interpolation=CurveInterpolation.Bezier,outX=.42f,outY=0f,inX=1f,inY=1f)
        MotionEasing.EaseOut->base.copy(interpolation=CurveInterpolation.Bezier,outX=0f,outY=0f,inX=.58f,inY=1f)
        MotionEasing.EaseInOut->base.copy(interpolation=CurveInterpolation.Bezier,outX=.42f,outY=0f,inX=.58f,inY=1f)
        MotionEasing.Custom->base.copy(interpolation=CurveInterpolation.Bezier)
    }
    return toMutableList().apply {set(index,next)}
}
