package com.powerbeats.feature.editor

import android.content.Context
import android.graphics.Bitmap
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.StudioFrameSource
import kotlinx.coroutines.*
import kotlin.math.*

internal data class TrackingTarget(val x:Float=.5f,val y:Float=.45f,val w:Float=.3f,val h:Float=.4f) {
    fun bounded():TrackingTarget {val width=w.coerceIn(.1f,.8f);val height=h.coerceIn(.1f,.8f)
        return copy(x=x.coerceIn(width/2,1-width/2),y=y.coerceIn(height/2,1-height/2),w=width,h=height)}
}
internal data class MotionPoint(val time:Double,val x:Float,val y:Float)
internal class MotionAnalysisFailure(message:String,val partial:List<AnimationCurve>):Exception(message)
internal data class MotionAnalysisPreview(val bitmap:Bitmap,val seconds:Double,val target:TrackingTarget,val matched:Boolean)
internal data class StudioTrackingSample(val seconds:Double,val pixels:IntArray)
internal data class StudioTrackingPosition(val sample:StudioTrackingSample,val target:TrackingTarget)

/** Retry a rejected jump using actual intervening frames, never invented coordinates. */
internal suspend fun advanceStudioTracking(start:StudioTrackingPosition,end:StudioTrackingSample,width:Int,height:Int,
    read:suspend(Double)->StudioTrackingSample,onAccepted:suspend(StudioTrackingPosition)->Unit,
    onInspected:suspend(StudioTrackingSample,TrackingTarget,Boolean)->Unit,depth:Int=0):StudioTrackingPosition? {
    currentCoroutineContext().ensureActive()
    val target=trackStudioStep(start.sample.pixels,end.pixels,width,height,start.target)
    if(target!=null) {
        val result=StudioTrackingPosition(end,target)
        onAccepted(result);onInspected(end,target,true)
        return result
    }
    onInspected(end,start.target,false)
    if(depth>=3||abs(end.seconds-start.sample.seconds)<=1.0/30)return null
    val middle=read((start.sample.seconds+end.seconds)/2)
    val recovered=advanceStudioTracking(start,middle,width,height,read,onAccepted,onInspected,depth+1)?:return null
    return advanceStudioTracking(recovered,end,width,height,read,onAccepted,onInspected,depth+1)
}

/** Bidirectional analysis starts at the frame where the user actually selected the target. */
internal suspend fun analyzeStudioMotion(context:Context,project:Project,clip:Clip,target:TrackingTarget,
    smoothing:Float,margin:Float,reframe:Boolean,anchorSeconds:Double=0.0,sampleRate:Double=8.0,
    stabilize:Boolean=true,onFrame:(suspend(MotionAnalysisPreview)->Unit)?=null,
    progress:suspend(Float)->Unit):List<AnimationCurve> = withContext(Dispatchers.Default) {
    val asset=project.assets.first {it.id==clip.assetId}
    val duration=clip.duration().toSeconds();require(duration>0)
    val anchor=anchorSeconds.coerceIn(0.0,(duration-.001).coerceAtLeast(0.0))
    val count=ceil(duration*sampleRate).toInt().coerceIn(3,600)
    val times=((0 until count).map {duration*it/(count-1)}+anchor).distinct().sorted()
    val anchorIndex=times.indexOf(anchor)
    val points=mutableListOf(MotionPoint(anchor,target.x,target.y))
    StudioFrameSource(context,asset.uri).use {source ->
        val sourceAspect=source.width.toFloat()/source.height
        val projectAspect=project.width.toFloat()/project.height
        val fitX=min(1f,sourceAspect/projectAspect);val fitY=min(1f,projectAspect/sourceAspect)
        require(abs(target.x-.5f)<fitX/2&&abs(target.y-.5f)<fitY/2){"Place the target on the video, not on a black canvas border."}
        val sourceTarget=TrackingTarget((target.x-.5f)/fitX+.5f,(target.y-.5f)/fitY+.5f,
            target.w/fitX,target.h/fitY).bounded()
        points.clear();points+=MotionPoint(anchor,sourceTarget.x,sourceTarget.y)
        val firstBitmap=source.frame(clip.sourceTimeAt(anchor).toMicros())
        val width=firstBitmap.width;val height=firstBitmap.height
        val first=try {StudioTrackingSample(anchor,pixels(firstBitmap))}finally {firstBitmap.recycle()}
        suspend fun read(t:Double):StudioTrackingSample {
            currentCoroutineContext().ensureActive()
            val bitmap=source.frame(clip.sourceTimeAt(t.coerceAtMost((duration-.001).coerceAtLeast(0.0))).toMicros())
            return try {
                require(bitmap.width==width&&bitmap.height==height){"Video dimensions changed during analysis."}
                StudioTrackingSample(t,pixels(bitmap))
            } finally {bitmap.recycle()}
        }
        var lastPreview=0L
        suspend fun publish(sample:StudioTrackingSample,t:TrackingTarget,matched:Boolean,force:Boolean=false) {
            if(onFrame==null)return
            val now=System.nanoTime()
            if(!force&&now-lastPreview<125_000_000L)return
            lastPreview=now
            // A small immutable snapshot from this decoder; no second player or effects renderer.
            val bitmap=Bitmap.createBitmap(sample.pixels,width,height,Bitmap.Config.ARGB_8888)
            val canvasTarget=target.copy(x=(t.x-.5f)*fitX+.5f,y=(t.y-.5f)*fitY+.5f,w=t.w*fitX,h=t.h*fitY)
            onFrame(MotionAnalysisPreview(bitmap,sample.seconds,canvasTarget,matched))
        }
        publish(first,sourceTarget,true,true)
        require(studioPatchTexture(first.pixels,width,height,sourceTarget)>7f) {
            "The selected area has too little detail. Include a visible edge or a textured part of the object."
        }
        var processed=0
        val losses=mutableListOf<Double>()
        var firstLoss:StudioTrackingPosition?=null
        for(direction in listOf(1,-1)) {
            var previous=StudioTrackingPosition(first,sourceTarget)
            val indices=if(direction==1) (anchorIndex+1 until times.size).toList() else (anchorIndex-1 downTo 0).toList()
            for(index in indices) {
                currentCoroutineContext().ensureActive()
                var lastInspected=previous.sample
                var lastTarget=previous.target
                val next=advanceStudioTracking(previous,read(times[index]),width,height,read={read(it)},
                    onAccepted={points+=MotionPoint(it.sample.seconds,it.target.x,it.target.y)},
                    onInspected={sample,t,matched->lastInspected=sample;lastTarget=t;publish(sample,t,matched)})
                if(next==null) {
                    losses+=lastInspected.seconds
                    if(firstLoss==null)firstLoss=StudioTrackingPosition(lastInspected,lastTarget)
                    publish(lastInspected,lastTarget,false,true)
                    break // Still analyze the other side of the selected anchor.
                }
                previous=next
                processed++;progress(processed.toFloat()/(times.size-1))
            }
        }
        val sorted=points.distinctBy {it.time}.sortedBy {it.time}
        if(losses.isNotEmpty()) {
            firstLoss?.let {publish(it.sample,it.target,false,true)}
            val partial=if(sorted.size>1)runCatching {studioMotionCurves(sorted,sourceTarget,sourceAspect,projectAspect,
                clip.settings.animationOffsetSeconds,smoothing,margin,reframe,stabilize)}.getOrDefault(emptyList()) else emptyList()
            val time=clip.placement.timelineIn.toSeconds()+losses.first()
            throw MotionAnalysisFailure("Could not follow the selection near ${"%.2f".format(java.util.Locale.US,time)}s after retrying smaller frame steps. The object may be obscured, change shape, or cross a cut. Adjust the selection or split the clip there. Unanalyzed frames are not tracked.",partial)
        }
        progress(1f)
        studioMotionCurves(sorted,sourceTarget,sourceAspect,projectAspect,
            clip.settings.animationOffsetSeconds,smoothing,margin,reframe,stabilize)
    }
}

internal fun studioMotionCurves(points:List<MotionPoint>,target:TrackingTarget,sourceAspect:Float,
    projectAspect:Float,offset:Double,smoothing:Float,margin:Float,reframe:Boolean,stabilize:Boolean=true):List<AnimationCurve> {
    val targetAspect=if(reframe)9f/16f else projectAspect
    val fitX=min(1f,sourceAspect/targetAspect);val fitY=min(1f,targetAspect/sourceAspect)
    val maximum=points.maxOf {max(abs(it.x-target.x)*fitX,abs(it.y-target.y)*fitY)}
    require(reframe||!stabilize||maximum<.16f){"The target moves too far for stabilization without excessive cropping. Select a shorter clip."}
    val zoom=if(reframe)max(sourceAspect/targetAspect,targetAspect/sourceAspect) else if(!stabilize)1f else (1f/(1f-2*maximum)).coerceIn(1.02f,1.5f)
    val radius=(smoothing*3).roundToInt()
    fun filtered(index:Int,selector:(MotionPoint)->Float):Float {
        val group=points.subList(max(0,index-radius),min(points.size,index+radius+1))
        return group.sumOf {selector(it).toDouble()}.toFloat()/group.size
    }
    val xs=points.mapIndexed {i,p ->
        val x=filtered(i){it.x}
        val value=if(reframe) {
            val half=(.5f/(zoom*fitX)).coerceAtMost(.5f);val safe=(half*margin).coerceAtMost((.5f-half).coerceAtLeast(0f))
            -(x.coerceIn(half+safe,1-half-safe)-.5f)*zoom*fitX
        } else (if(stabilize)-1 else 1)*(x-target.x)*fitX*zoom
        CurveKey(p.time+offset,value,CurveInterpolation.Linear)
    }
    val ys=points.mapIndexed {i,p ->
        val y=filtered(i){it.y}
        val half=(.5f/(zoom*fitY)).coerceAtMost(.5f)
        CurveKey(p.time+offset,if(reframe)-(y.coerceIn(half,1-half)-.5f)*zoom*fitY else
            (if(stabilize)-1 else 1)*(y-target.y)*fitY*zoom,CurveInterpolation.Linear)
    }
    return listOf(AnimationCurve(AnimatedProperty.PositionX,xs),AnimationCurve(AnimatedProperty.PositionY,ys),
        AnimationCurve(AnimatedProperty.Zoom,listOf(CurveKey(offset,zoom,CurveInterpolation.Hold))))
}

private fun pixels(bitmap:Bitmap)=IntArray(bitmap.width*bitmap.height).also {bitmap.getPixels(it,0,bitmap.width,0,0,bitmap.width,bitmap.height)}
internal fun studioPatchTexture(colors:IntArray,width:Int,height:Int,target:TrackingTarget):Float {
    var n=0;var total=0.0;var squared=0.0
    val left=((target.x-target.w*.4f)*width).toInt().coerceAtLeast(0)
    val right=((target.x+target.w*.4f)*width).toInt().coerceAtMost(width-1)
    val top=((target.y-target.h*.4f)*height).toInt().coerceAtLeast(0)
    val bottom=((target.y+target.h*.4f)*height).toInt().coerceAtMost(height-1)
    for(y in top..bottom step 2)for(x in left..right step 2){val v=luma(colors[y*width+x]);total+=v;squared+=v*v;n++}
    return if(n==0)0f else sqrt(max(0.0,squared/n-(total/n).pow(2))).toFloat()
}
private fun luma(c:Int)=((c shr 16 and 255)*77+(c shr 8 and 255)*150+(c and 255)*29) shr 8

internal fun trackStudioStep(a:IntArray,b:IntArray,width:Int,height:Int,target:TrackingTarget):TrackingTarget? {
    // A smaller central patch can survive moving arms/background at the edge of the selection.
    for(scale in listOf(1f,.65f)) {
        val box=target.copy(w=target.w*scale,h=target.h*scale)
        val shift=matchStudioPatch(a,b,width,height,box.x,box.y,box.w,box.h)
        val next=target.copy(x=target.x+shift.first/width,y=target.y+shift.second/height)
        if(next.x !in .02f.. .98f||next.y !in .02f.. .98f)continue
        if(studioPatchTexture(b,width,height,next.copy(w=box.w,h=box.h))<5f)continue
        if(studioPatchCorrelation(a,b,width,height,box,shift)<.6)continue
        val reverse=matchStudioPatch(b,a,width,height,next.x,next.y,box.w,box.h)
        val tolerance=max(2f,min(width,height)*.015f)
        if(abs(shift.first+reverse.first)<=tolerance&&abs(shift.second+reverse.second)<=tolerance)return next
    }
    return null
}

/** Correlation rejects an unrelated frame even when its forward/backward search happens to agree. */
private fun studioPatchCorrelation(a:IntArray,b:IntArray,width:Int,height:Int,t:TrackingTarget,shift:Pair<Float,Float>):Double {
    val cx=(t.x*width).roundToInt();val cy=(t.y*height).roundToInt()
    val rx=(t.w*width*.4f).roundToInt().coerceAtLeast(3);val ry=(t.h*height*.4f).roundToInt().coerceAtLeast(3)
    var n=0;var sa=0.0;var sb=0.0;var aa=0.0;var bb=0.0;var ab=0.0
    for(py in -ry..ry step max(1,ry/8))for(px in -rx..rx step max(1,rx/8)) {
        val x=cx+px;val y=cy+py;val nx=x+shift.first.roundToInt();val ny=y+shift.second.roundToInt()
        if(x !in 0 until width||y !in 0 until height||nx !in 0 until width||ny !in 0 until height)continue
        val av=luma(a[y*width+x]).toDouble();val bv=luma(b[ny*width+nx]).toDouble()
        n++;sa+=av;sb+=bv;aa+=av*av;bb+=bv*bv;ab+=av*bv
    }
    if(n<36)return 0.0
    val variance=(aa-sa*sa/n)*(bb-sb*sb/n)
    return if(variance<=1.0)0.0 else (ab-sa*sb/n)/sqrt(variance)
}

internal fun matchStudioPatch(a:IntArray,b:IntArray,width:Int,height:Int,x:Float,y:Float,boxW:Float,boxH:Float):Pair<Float,Float> {
    require(width>0&&height>0&&a.size==width*height&&b.size==a.size)
    data class Plane(val w:Int,val h:Int,val pixels:IntArray)
    fun pyramid(source:IntArray):List<Plane> {
        val levels=mutableListOf(Plane(width,height,IntArray(source.size){luma(source[it])}))
        while(levels.size<3&&min(levels.last().w,levels.last().h)>=64) {
            val previous=levels.last();val w=previous.w/2;val h=previous.h/2
            levels+=Plane(w,h,IntArray(w*h){i->val px=i%w*2;val py=i/w*2;val p=py*previous.w+px
                (previous.pixels[p]+previous.pixels[p+1]+previous.pixels[p+previous.w]+previous.pixels[p+previous.w+1])/4})
        }
        return levels
    }
    val aa=pyramid(a);val bb=pyramid(b);var bestX=0;var bestY=0
    for(level in aa.indices.reversed()) {
        val before=aa[level];val after=bb[level];val w=before.w;val h=before.h
        val cx=(x*w).roundToInt();val cy=(y*h).roundToInt()
        val rx=(boxW*w*.4f).roundToInt().coerceAtLeast(3);val ry=(boxH*h*.4f).roundToInt().coerceAtLeast(3)
        val centerX=if(level==aa.lastIndex)0 else bestX*2;val centerY=if(level==aa.lastIndex)0 else bestY*2
        val search=if(level==aa.lastIndex)(min(w,h)*.12f).roundToInt().coerceAtLeast(2)else 2
        var best=Double.POSITIVE_INFINITY
        for(dy in centerY-search..centerY+search)for(dx in centerX-search..centerX+search) {
            var sa=0.0;var sb=0.0;var squaresA=0.0;var squaresB=0.0;var cross=0.0;var samples=0
            for(py in -ry..ry step max(1,ry/6))for(px in -rx..rx step max(1,rx/6)) {
                val ax=cx+px;val ay=cy+py;val bx=ax+dx;val by=ay+dy
                if(ax !in 0 until w||ay !in 0 until h||bx !in 0 until w||by !in 0 until h)continue
                val av=before.pixels[ay*w+ax].toDouble();val bv=after.pixels[by*w+bx].toDouble()
                sa+=av;sb+=bv;squaresA+=av*av;squaresB+=bv*bv;cross+=av*bv;samples++
            }
            if(samples<36)continue
            val varianceA=max(0.0,squaresA-sa*sa/samples);val varianceB=max(0.0,squaresB-sb*sb/samples)
            val correlation=if(varianceA*varianceB>1.0)(cross-sa*sb/samples)/sqrt(varianceA*varianceB) else 0.0
            val score=1-correlation+(dx*dx+dy*dy)*.000005
            if(score<best){best=score;bestX=dx;bestY=dy}
        }
    }
    return bestX.toFloat() to bestY.toFloat()
}
