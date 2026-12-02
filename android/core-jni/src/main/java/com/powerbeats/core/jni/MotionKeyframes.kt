package com.powerbeats.core.jni

import kotlin.math.abs

/** Adding at an existing frame selects it without destroying its easing handles. */
fun List<CurveKey>.addingKeyframe(seconds:Double,fallback:Float,tolerance:Double):List<CurveKey> {
    if(any {abs(it.seconds-seconds)<=tolerance})return this
    return (this+CurveKey(seconds,evaluate(seconds,fallback))).sortedBy {it.seconds}
}

fun ClipSettings.withAnimationKeys(property:AnimatedProperty,keys:List<CurveKey>):ClipSettings =
    copy(animation=animation.filterNot {it.property==property}+
        if(keys.isEmpty())emptyList()else listOf(AnimationCurve(property,keys.sortedBy {it.seconds})))

/** Pointer events may arrive after undo/clear or a selected-clip change. Ignore obsolete indices. */
fun List<CurveKey>.movingKeyframe(index:Int,seconds:Double,value:Float,from:Double,to:Double):List<CurveKey> {
    if(index !in indices||!seconds.isFinite()||!value.isFinite()||!from.isFinite()||!to.isFinite()||to<=from)return this
    val previous=if(index==0)from else maxOf(from,this[index-1].seconds+.00001)
    val next=if(index==lastIndex)to else minOf(to,this[index+1].seconds-.00001)
    if(previous>next)return this
    return toMutableList().apply {set(index,this[index].copy(seconds=seconds.coerceIn(previous,next),value=value))}
}
