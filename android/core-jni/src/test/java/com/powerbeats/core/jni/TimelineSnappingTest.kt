package com.powerbeats.core.jni

import org.junit.Assert.*
import org.junit.Test

class TimelineSnappingTest {
    private fun time(seconds:Double)=TimeRational.fromSeconds(seconds)
    private fun clip(id:String,start:Double,end:Double,parent:String?=null)=Clip(id,id,"asset",
        ClipPlacement("V1",time(start),time(end)),TrimRange(time(0.0),time(end-start)),parentClipId=parent)
    private fun index(vararg clips:Clip)=TimelineSnapIndex(Project("p","Test",tracks=listOf(Track("V1","Video",TrackType.Video,clips=clips.toList()))))

    @Test fun moveCanAlignEitherEdgeAndDisabledModeRemainsFree() {
        val moving=clip("moving",1.0,3.0)
        val snap=index(moving,clip("next",5.0,8.0))
        assertEquals(3.0,snap.move(2.96,moving,20.0,.08,true).seconds,1e-9)
        assertEquals(5.0,snap.move(2.96,moving,20.0,.08,true).guide!!,1e-9)
        assertEquals(5.0,snap.move(4.96,moving,20.0,.08,true).seconds,1e-9)
        assertEquals(TimelineSnap(2.96),snap.move(2.96,moving,20.0,.08,false))
        assertEquals(TimelineSnap(3.2),snap.move(3.2,moving,20.0,.08,true))
    }

    @Test fun excludesOwnEdgesAndFollowingTextButIncludesLockedTrackTargets() {
        val moving=clip("moving",1.0,3.0)
        val child=clip("text",1.5,2.5,"moving")
        val locked=clip("locked",6.0,7.0)
        val project=Project("p","Test",tracks=listOf(Track("V1","Video",TrackType.Video,clips=listOf(moving,child)),
            Track("V2","Locked",TrackType.Video,isLocked=true,clips=listOf(locked))))
        val snap=TimelineSnapIndex(project)
        for(t in listOf(1.02,1.52,2.52,3.02))assertNull(snap.edge(t,moving,10.0,.08,true).guide)
        assertEquals(6.0,snap.edge(5.98,moving,10.0,.08,true).seconds,1e-9)
        assertEquals(10.0,snap.edge(9.98,moving,10.0,.08,true).seconds,1e-9)
        assertEquals(0.0,snap.edge(.02,moving,10.0,.08,true).seconds,1e-9)
    }

    @Test fun boundsPreventAttachedTextEscapingItsParentAndRawMotionCanLeaveSnap() {
        val moving=clip("text",2.0,4.0,"parent")
        val snap=index(moving,clip("target",5.0,8.0))
        assertEquals(TimelineSnap(2.9),snap.move(2.98,moving,20.0,.08,true,1.0,2.9))
        assertEquals(3.0,snap.move(2.96,moving,20.0,.08,true).seconds,1e-9)
        assertEquals(TimelineSnap(3.15),snap.move(3.15,moving,20.0,.08,true))
    }

    @Test fun trimUsesGestureOriginAndConvertsTimelineMotionForSpeedAndReverse() {
        val normal=clip("c",4.0,8.0).copy(trimRange=TrimRange(time(2.0),time(10.0)),speedMultiplier=2.0)
        assertEquals(time(3.0),normal.trimSourceAt(4.5,true))
        assertEquals(time(9.0),normal.trimSourceAt(7.5,false))
        val reverse=normal.copy(settings=normal.settings.copy(reverse=true))
        assertEquals(time(9.0),reverse.trimSourceAt(4.5,true))
        assertEquals(time(3.0),reverse.trimSourceAt(7.5,false))
    }
}
