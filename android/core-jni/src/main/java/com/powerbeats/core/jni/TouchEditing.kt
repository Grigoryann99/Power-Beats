package com.powerbeats.core.jni

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/** Shape-preserving tangents in seconds/value space, including unevenly spaced keys. */
fun List<CurveKey>.smoothMotion(strength: Float = 1f): List<CurveKey> {
    val amount = strength.coerceIn(0f, 1f)
    if (size < 2 || amount == 0f) return this
    val keys = sortedBy { it.seconds }
    if (keys.zipWithNext().any { (a,b) -> b.seconds <= a.seconds }) return this
    val slopes = keys.zipWithNext().map { (a,b) -> ((b.value-a.value)/(b.seconds-a.seconds)).toFloat() }
    fun tangent(i: Int): Float {
        if (i == 0) return slopes.first()
        if (i == keys.lastIndex) return slopes.last()
        val a=slopes[i-1];val b=slopes[i]
        return if (a*b <= 0f) 0f else sign(a)*min(abs(a),abs(b))
    }
    fun mix(a:Float,b:Float)=a+(b-a)*amount
    return keys.mapIndexed { i,k ->
        if(i == keys.lastIndex) k else {
            val slope=slopes[i]
            val out=if(abs(slope)<1e-12f) 1f/3f else tangent(i)/slope/3f
            val inside=if(abs(slope)<1e-12f) 2f/3f else 1f-tangent(i+1)/slope/3f
            val bezier=k.interpolation==CurveInterpolation.Bezier
            k.copy(interpolation=CurveInterpolation.Bezier,
                outX=mix(if(bezier)k.outX else 1f/3f,1f/3f),
                inX=mix(if(bezier)k.inX else 2f/3f,2f/3f),
                outY=mix(if(bezier)k.outY else 1f/3f,out),
                inY=mix(if(bezier)k.inY else 2f/3f,inside),
                outValue=if(k.outValue!=null)mix(k.outgoingValue(keys[i+1]),k.value+(keys[i+1].value-k.value)*out)else null,
                inValue=if(k.inValue!=null)mix(k.incomingValue(keys[i+1]),k.value+(keys[i+1].value-k.value)*inside)else null)
        }
    }
}

/** Gesture coordinates are normalized to the project canvas, relative to its centre. */
fun ClipSettings.touchTransform(localSeconds:Double,centroidX:Float,centroidY:Float,
    panX:Float,panY:Float,scale:Float,rotationDelta:Float=0f,canvasAspect:Float=1f):ClipSettings {
    val oldZoom=animated(AnimatedProperty.Zoom,localSeconds,zoom).coerceIn(.1f,8f)
    val nextZoom=(oldZoom*scale).coerceIn(.1f,8f)
    val ratio=nextZoom/oldZoom
    val x=animated(AnimatedProperty.PositionX,localSeconds,positionX)
    val y=animated(AnimatedProperty.PositionY,localSeconds,positionY)
    val oldRotation=animated(AnimatedProperty.Rotation,localSeconds,rotation)
    val angle=Math.toRadians(rotationDelta.toDouble());val c=kotlin.math.cos(angle).toFloat();val sn=kotlin.math.sin(angle).toFloat()
    val aspect=canvasAspect.coerceAtLeast(.01f)
    val dx=(centroidX-x)*aspect;val dy=centroidY-y
    val previous=mapOf(AnimatedProperty.Zoom to oldZoom,AnimatedProperty.PositionX to x,AnimatedProperty.PositionY to y,AnimatedProperty.Rotation to oldRotation)
    val values=mapOf(AnimatedProperty.Zoom to nextZoom,AnimatedProperty.Rotation to (oldRotation+rotationDelta).coerceIn(-360f,360f),
        AnimatedProperty.PositionX to (centroidX-(dx*c-dy*sn)*ratio/aspect+panX).coerceIn(-4f,4f),
        AnimatedProperty.PositionY to (centroidY-(dx*sn+dy*c)*ratio+panY).coerceIn(-4f,4f)).filter {(property,value)->abs(value-previous.getValue(property))>1e-6f}
    val time=localSeconds+animationOffsetSeconds
    fun base(property:AnimatedProperty,old:Float)=if(animation.any {it.property==property&&it.keys.isNotEmpty()})old else values[property]?:old
    return copy(rotation=base(AnimatedProperty.Rotation,rotation),zoom=base(AnimatedProperty.Zoom,zoom),positionX=base(AnimatedProperty.PositionX,positionX),positionY=base(AnimatedProperty.PositionY,positionY),
        animation=animation.map {curve->val value=values[curve.property]
            if(value==null||curve.keys.isEmpty())curve else {
                val existing=curve.keys.firstOrNull {abs(it.seconds-time)<.00001}
                curve.copy(keys=(curve.keys.filterNot {abs(it.seconds-time)<.00001}+
                    (existing?.copy(value=value)?:CurveKey(time,value))).sortedBy {it.seconds})
            }
        })
}

/** Crop edges are fractions of the original source; always leave at least 2% visible. */
fun ClipSettings.touchCrop(edge:Int,deltaX:Float,deltaY:Float):ClipSettings = when(edge) {
    0 -> copy(cropLeft=(cropLeft+deltaX).coerceIn(0f,.979f-cropRight))
    1 -> copy(cropRight=(cropRight-deltaX).coerceIn(0f,.979f-cropLeft))
    2 -> copy(cropTop=(cropTop+deltaY).coerceIn(0f,.979f-cropBottom))
    3 -> copy(cropBottom=(cropBottom-deltaY).coerceIn(0f,.979f-cropTop))
    else -> this
}

/** Hysteresis keeps alignment steady without swallowing the user's continuing finger movement. */
data class SpatialSnapResult(val settings:ClipSettings,val x:Boolean,val y:Boolean,val angle:Boolean,val scale:Boolean,val entered:Boolean)
class SpatialSnapState {
    private var x=false;private var y=false;private var angle:Float?=null;private var scale=false
    fun apply(raw:ClipSettings,time:Double,toleranceX:Float,toleranceY:Float):SpatialSnapResult {
        val px=raw.animated(AnimatedProperty.PositionX,time,raw.positionX)
        val py=raw.animated(AnimatedProperty.PositionY,time,raw.positionY)
        val a=raw.animated(AnimatedProperty.Rotation,time,raw.rotation)
        val z=raw.animated(AnimatedProperty.Zoom,time,raw.zoom)
        val nextX=abs(px)<=toleranceX*(if(x)1.8f else 1f)
        val nextY=abs(py)<=toleranceY*(if(y)1.8f else 1f)
        val candidate=kotlin.math.round(a/45f)*45f
        val nextAngle=angle?.takeIf {abs(a-it)<=6f} ?: candidate.takeIf {abs(a-it)<=3f}
        val nextScale=abs(z-1f)<=(if(scale).05f else .02f)
        val entered=(!x&&nextX)||(!y&&nextY)||(nextAngle!=null&&nextAngle!=angle)||(!scale&&nextScale)
        x=nextX;y=nextY;angle=nextAngle;scale=nextScale
        val result=raw.touchTransform(time,px,py,if(x)-px else 0f,if(y)-py else 0f,
            if(scale)1f/z else 1f,if(nextAngle!=null)nextAngle-a else 0f)
        return SpatialSnapResult(result,x,y,nextAngle!=null,scale,entered)
    }
}
