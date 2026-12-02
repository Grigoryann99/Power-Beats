package com.powerbeats.feature.editor

import org.junit.Assert.*
import org.junit.Test
import com.powerbeats.core.jni.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class StudioMotionAnalysisTest {
    private fun trackingTexture(width:Int,height:Int,seed:Long=71):IntArray {
        val random=java.util.Random(seed)
        return IntArray(width*height){val gray=35+random.nextInt(150);-0x1000000 or(gray shl 16)or(gray shl 8)or gray}
    }
    private fun translated(frame:IntArray,width:Int,height:Int,dx:Int,dy:Int=0,brighten:Int=0):IntArray =
        IntArray(frame.size){i->val x=i%width-dx;val y=i/width-dy
            if(x !in 0 until width||y !in 0 until height)-0x1000000 else {
                val gray=((frame[y*width+x] and 255)+brighten).coerceIn(0,255)
                -0x1000000 or(gray shl 16)or(gray shl 8)or gray
            }}

    @Test fun trackingAcceptsExposureChangesButRejectsAnUnrelatedScene() {
        val w=160;val h=96;val first=trackingTexture(w,h);val target=TrackingTarget(.45f,.5f,.3f,.4f)
        val moved=trackStudioStep(first,translated(first,w,h,6,-3,30),w,h,target)
        assertNotNull(moved)
        assertEquals(target.x+6f/w,moved!!.x,.001f)
        assertEquals(target.y-3f/h,moved.y,.001f)
        assertNull(trackStudioStep(first,trackingTexture(w,h,99),w,h,target))
        assertNull(trackStudioStep(first,IntArray(w*h){-0x777778},w,h,target))
    }

    @Test fun movingSelectionEdgesCanUseTheStableCenter() {
        val w=160;val h=96;val first=trackingTexture(w,h);val next=trackingTexture(w,h,90)
        // Torso stays recognizable while the arms/background around it change.
        val shifted=translated(first,w,h,4,2)
        for(y in 39..61)for(x in 62..106)next[y*w+x]=shifted[y*w+x]
        val target=trackStudioStep(first,next,w,h,TrackingTarget(.5f,.5f,.5f,.5f))
        assertNotNull(target)
        assertEquals(.5f+4f/w,target!!.x,.001f)
        assertEquals(.5f+2f/h,target.y,.001f)
    }

    @Test fun failedLargeJumpRetriesRealIntermediateFramesInBothDirections() = runBlocking {
        val w=160;val h=96;val texture=trackingTexture(w,h)
        fun sample(t:Double)=StudioTrackingSample(t,translated(texture,w,h,(24*t).toInt()))
        for(backwards in listOf(false,true)) {
            val start=if(backwards)1.0 else 0.0;val end=1.0-start
            val accepted=mutableListOf<Double>();val inspected=mutableListOf<Pair<Double,Boolean>>()
            val reads=mutableListOf<Double>()
            val result=advanceStudioTracking(StudioTrackingPosition(sample(start),TrackingTarget(.35f+24f/w*start.toFloat(),.5f,.3f,.4f)),
                sample(end),w,h,read={reads+=it;sample(it)},onAccepted={accepted+=it.sample.seconds},
                onInspected={frame,_,ok->inspected+=frame.seconds to ok})
            assertNotNull(result)
            assertTrue(reads.isNotEmpty())
            assertTrue(accepted.any {it>0.0&&it<1.0})
            assertEquals(end,result!!.sample.seconds,0.0)
            assertEquals(.35f+24f/w*end.toFloat(),result.target.x,.001f)
            assertTrue(inspected.first().second==false)
            assertEquals(end to true,inspected.last())
        }
    }

    @Test fun aRealCutStopsAfterBoundedRetriesWithoutPublishingFakeKeyframes() = runBlocking {
        val w=160;val h=96;val old=trackingTexture(w,h);val cut=trackingTexture(w,h,99)
        var reads=0;var accepted=0
        val result=advanceStudioTracking(StudioTrackingPosition(StudioTrackingSample(0.0,old),TrackingTarget()),
            StudioTrackingSample(1.0,cut),w,h,read={reads++;StudioTrackingSample(it,cut)},
            onAccepted={accepted++},onInspected={_,_,_->})
        assertNull(result)
        assertEquals(0,accepted)
        assertTrue(reads in 1..3)
    }

    @Test fun proxyOnlyCoversUsedSourceAndKeepsAbsoluteSourceOffset() {
        val source=MediaAsset("a","content://video/1","4K",TimeRational.fromSeconds(900.0),3840,2160,59.94,true,2,48000)
        val clip=Clip("c","Clip",source.id,ClipPlacement("v",TimeRational.ZERO,TimeRational.fromSeconds(23.0)),
            TrimRange(TimeRational.fromSeconds(60.0),TimeRational.fromSeconds(83.0)))
        val project=Project("p","Project",assets=listOf(source,source.copy(id="unused")),
            tracks=listOf(Track("v","Video",TrackType.Video,clips=listOf(clip))),useProxies=true)
        val range=project.proxySourceRanges().single()
        assertEquals(ProxySourceRange("a",60_000_000,83_000_000),range)
        assertEquals(23_000_000L,range.parts().sumOf {it.durationUs})
        assertTrue(range.parts().all {it.durationUs<=4_000_000L})
        assertEquals(range.outUs,range.parts().last().outUs)
        assertEquals(TimeRational.fromSeconds(5.0),clip.relativeToProxy(range.inUs).sourceTimeAt(5.0))
        assertEquals(TimeRational.fromSeconds(65.0),clip.sourceTimeAt(5.0))
        assertEquals(project.proxySourceRanges(),project.copy(tracks=listOf(Track("v","Renamed",TrackType.Video,
            clips=listOf(clip.copy(placement=clip.placement.copy(timelineIn=TimeRational.fromSeconds(20.0),timelineOut=TimeRational.fromSeconds(43.0))))))).proxySourceRanges())
        assertFalse(range.contains(range.copy(inUs=range.inUs-1)))
        assertFalse(range.contains(range.copy(outUs=range.outUs+1)))
        assertNotEquals(ProxyWorkKey.from(project),ProxyWorkKey.from(project.copy(tracks=listOf(Track("v","",TrackType.Video,
            clips=listOf(clip.copy(trimRange=TrimRange(TimeRational.fromSeconds(59.0),clip.trimRange.sourceOut))))))))
    }

    @Test fun previewPausesOnlyTheActiveProxyPartAndRetainsFinishedParts() = runBlocking {
        withTimeout(3000) {
            val allowed=MutableStateFlow(true)
            val secondStarted=CompletableDeferred<Unit>()
            val paused=CompletableDeferred<Unit>()
            val saved=mutableListOf<Int>()
            var secondAttempts=0
            var cancelled=0
            val worker=launch {
                for(part in 1..3)runProxyWhenIdle(allowed,onWaiting={paused.complete(Unit)},settleMs=0) {
                    if(part==2&&secondAttempts++==0) {
                        secondStarted.complete(Unit)
                        try {awaitCancellation()} finally {cancelled++}
                    }
                    saved+=part
                }
            }
            try {
                secondStarted.await();allowed.value=false;paused.await()
                assertEquals(listOf(1),saved)
                assertEquals(1,cancelled)
                allowed.value=true;worker.join()
                assertEquals(listOf(1,2,3),saved)
                assertEquals(2,secondAttempts)
            } finally {worker.cancelAndJoin()}
        }
    }

    @Test fun scrubbingAndTimelineEditsDoNotCancelSourceProxyWork() = runBlocking {
        withTimeout(3000) {
            val asset=MediaAsset("a","content://video/1","4K",TimeRational.fromSeconds(60.0),3840,2160,59.94,true,2,48000)
            val initial=Project("p","Project",assets=listOf(asset),useProxies=true)
            val project=MutableStateFlow(initial)
            val started=CompletableDeferred<Unit>()
            val replaced=CompletableDeferred<Unit>()
            var runs=0
            var cancellations=0
            val worker=launch(start=CoroutineStart.UNDISPATCHED) {
                project.map {ProxyWorkKey.from(it)}.distinctUntilChanged().collectLatest {
                    runs++
                    if(runs==1)started.complete(Unit) else replaced.complete(Unit)
                    try {awaitCancellation()} finally {cancellations++}
                }
            }
            try {
                started.await()
                repeat(60) {n->
                    project.value=initial.copy(playheadPosition=TimeRational.fromSeconds(n.toDouble()),
                        modifiedAt=n.toLong(),zoomLevel=2f,smartRenderCache=true,
                        tracks=listOf(Track("v","Added track",TrackType.Video)),
                        assets=listOf(asset.copy(proxyStatus=ProxyStatus.Generating,displayName="Renamed")))
                    yield()
                }
                assertEquals(1,runs)
                assertEquals(0,cancellations)
                project.value=initial.copy(assets=listOf(asset.copy(uri="content://video/2")))
                replaced.await()
                assertEquals(2,runs)
                assertEquals(1,cancellations)
                assertNotEquals(ProxyWorkKey.from(initial),ProxyWorkKey.from(initial.copy(useProxies=false)))
            } finally {worker.cancelAndJoin()}
        }
    }

    @Test fun fractional4kCameraRatesUseSupportedProxyRates() {
        assertEquals(24.0,com.powerbeats.core.media.proxyFrameRate(23.976),0.0)
        assertEquals(25.0,com.powerbeats.core.media.proxyFrameRate(25.0),0.0)
        assertEquals(30.0,com.powerbeats.core.media.proxyFrameRate(29.97),0.0)
        assertEquals(30.0,com.powerbeats.core.media.proxyFrameRate(59.94),0.0)
        assertEquals(30.0,com.powerbeats.core.media.proxyFrameRate(0.0),0.0)
        assertEquals(30.0,com.powerbeats.core.media.proxyFrameRate(120.0),0.0)
    }

    @Test fun trackingWithoutStabilizingDoesNotFailOnLargeMotionOrForceZoom() {
        val curves=studioMotionCurves(listOf(MotionPoint(0.0,.3f,.5f),MotionPoint(1.0,.7f,.5f)),
            TrackingTarget(.3f,.5f),1f,1f,0.0,0f,.1f,false,stabilize=false)
        assertEquals(1f,curves.first {it.property==com.powerbeats.core.jni.AnimatedProperty.Zoom}.keys.single().value,0f)
    }
    @Test fun pyramidalTrackingFindsLargeDiagonalTranslationOnTexturedFrames() {
        val w=320;val h=180;val random=java.util.Random(19)
        val a=IntArray(w*h){val v=random.nextInt(220)+16;-0x1000000 or(v shl 16)or(v shl 8)or v}
        val b=IntArray(w*h)
        for(y in 0 until h)for(x in 0 until w){val sx=x-13;val sy=y+7;if(sx in 0 until w&&sy in 0 until h)b[y*w+x]=a[sy*w+sx]}
        assertEquals(13f to -7f,matchStudioPatch(a,b,w,h,.5f,.5f,.3f,.4f))
    }
    @Test fun stabilizationUsesOppositeMotionAndAccountsForCanvasAspect() {
        val target=TrackingTarget(.5f,.5f)
        val points=listOf(MotionPoint(0.0,.5f,.5f),MotionPoint(1.0,.6f,.5f))
        val curves=studioMotionCurves(points,target,16f/9,16f/9,0.0,0f,.1f,false)
        assertTrue(curves.first {it.property==com.powerbeats.core.jni.AnimatedProperty.PositionX}.keys.last().value<0)
        assertTrue(curves.first {it.property==com.powerbeats.core.jni.AnimatedProperty.Zoom}.keys.first().value>1f)
    }
    @Test fun verticalReframeFillsTheCanvasAndCentersTheTrackedSourcePoint() {
        val curves=studioMotionCurves(listOf(MotionPoint(0.0,.6f,.5f),MotionPoint(1.0,.6f,.5f)),
            TrackingTarget(),16f/9,16f/9,2.0,0f,0f,true)
        val zoom=curves.first {it.property==com.powerbeats.core.jni.AnimatedProperty.Zoom}.keys.first().value
        val x=curves.first {it.property==com.powerbeats.core.jni.AnimatedProperty.PositionX}.keys.first()
        assertEquals((16f/9)/(9f/16),zoom,.001f)
        assertEquals(-.1f*zoom,x.value,.001f)
        assertEquals(2.0,x.seconds,.001)
    }
    @Test fun interactivePreviewCapsWorkAndBacksOffWithThermalPressure() {
        assertTrue(interactivePreviewIntervalMs(0)>=1000/24)
        assertTrue(interactivePreviewIntervalMs(2)>interactivePreviewIntervalMs(0))
        assertTrue(interactivePreviewIntervalMs(3)>interactivePreviewIntervalMs(2))
        assertEquals(interactivePreviewIntervalMs(3),interactivePreviewIntervalMs(5))
    }
    @Test fun portraitKeepsTheInspectorAndTimelineVisibleOnPhoneSizes() {
        listOf(320 to 640,360 to 740,411 to 915).forEach { (width,height) ->
            val layout=studioEditorLayout(width,height)
            assertFalse(layout.landscape)
            assertTrue(layout.previewHeight>=140)
            assertTrue(layout.timelineHeight>=110)
            val inspectorHeight=height-110-layout.previewHeight-layout.timelineHeight
            assertTrue(inspectorHeight>=140)
        }
    }

    @Test fun landscapeKeepsTheTimelineBelowTheTwoUpperPanes() {
        listOf(640 to 320,780 to 360,960 to 540,1280 to 800).forEach { (width,height) ->
            val layout=studioEditorLayout(width,height)
            assertTrue(layout.landscape)
            assertTrue(layout.timelineHeight>=110)
            assertTrue(layout.previewHeight>=150)
            assertEquals((height-43).toFloat(),layout.previewHeight+layout.timelineHeight,.01f)
        }
    }
    @Test fun tracksTranslatedTextureInsteadOfGeneratingAnInventedTrajectory() {
        val w = 80
        val h = 64
        val random = java.util.Random(41)
        val before = IntArray(w*h) { val gray = random.nextInt(256); -0x1000000 or (gray shl 16) or (gray shl 8) or gray }
        val after = IntArray(w*h)
        for (y in 0 until h) for (x in 0 until w) {
            val sx = x-5; val sy = y+3
            if (sx in 0 until w && sy in 0 until h) after[y*w+x] = before[sy*w+sx]
        }
        assertEquals(5f to -3f, matchStudioPatch(before, after, w, h, .5f, .5f, .35f, .4f))
    }

    @Test fun featurelessFramesDoNotCauseSearchCornerDrift() {
        val frame = IntArray(80*64) { -0x777778 }
        assertEquals(0f to 0f, matchStudioPatch(frame, frame, 80, 64, .5f, .5f, .3f, .4f))
    }

    @Test fun targetResizingKeepsTheWholeRectangleInsideThePreview() {
        val target = TrackingTarget(-2f, 4f, 1.5f, .01f).bounded()
        assertTrue(target.x-target.w/2 >= 0)
        assertTrue(target.y+target.h/2 <= 1)
        assertEquals(.8f, target.w, 0f)
        assertEquals(.1f, target.h, 0f)
    }

    @Test fun subjectMaskSettingsAndCacheBehaveCorrectly() {
        assertEquals(3, com.powerbeats.core.jni.AiMaskTarget.entries.size)
        assertTrue(com.powerbeats.core.jni.AiMaskTarget.Subject in com.powerbeats.core.jni.AiMaskTarget.entries)
        assertTrue(com.powerbeats.core.jni.AiMaskTarget.Person in com.powerbeats.core.jni.AiMaskTarget.entries)
        assertTrue(com.powerbeats.core.jni.AiMaskTarget.Sky in com.powerbeats.core.jni.AiMaskTarget.entries)
        val s = com.powerbeats.core.jni.AiSubjectMaskSettings(
            enabled = true,
            target = com.powerbeats.core.jni.AiMaskTarget.Subject,
            mode = com.powerbeats.core.jni.AiSubjectMaskMode.Cutout,
            feather = 0.2f,
            invert = false,
            backgroundColor = -16711936
        )
        assertTrue(s.enabled)
        assertEquals(com.powerbeats.core.jni.AiMaskTarget.Subject, s.target)
        assertEquals(com.powerbeats.core.jni.AiSubjectMaskMode.Cutout, s.mode)
        assertEquals(-16711936, s.backgroundColor)
        val inverted = s.copy(invert = true, mode = com.powerbeats.core.jni.AiSubjectMaskMode.BackgroundBlur)
        assertTrue(inverted.invert)
        assertEquals(com.powerbeats.core.jni.AiSubjectMaskMode.BackgroundBlur, inverted.mode)
    }
}

