package com.powerbeats.core.jni

import org.junit.Assert.*
import org.junit.Test

class TimelineRowsTest {
    private fun time(s:Double)=TimeRational.fromSeconds(s)
    private fun fixture(upper:Boolean=false):TimelineEngine {
        val engine=TimelineEngine()
        val asset=MediaAsset("asset","content://video","Video",time(20.0),1080,1920,30.0,true,2,48000)
        engine.addClip("V1",asset,time(0.0),time(0.0),time(10.0)).getOrThrow()
        if(upper)engine.addTrack(TrackType.Video).getOrThrow()
        return engine
    }
    private fun TimelineEngine.parent()=projectFlow.value.tracks.first {it.id=="V1"}.clips.single()

    @Test fun titleOccupiesTheEntireExistingSecondVideoRowWithoutAGutter() {
        val engine=fixture(true);engine.addTextToClip(engine.parent().id,"Title",time(2.0)).getOrThrow()
        val project=engine.projectFlow.value;val rows=project.timelineRows()
        val upper=rows.first {it.track.id=="V2"};val lower=rows.first {it.track.id=="V1"}
        assertEquals(28,upper.top);assertEquals(64,upper.height)
        assertEquals(0,upper.texts.single().second)
        assertEquals(upper.top+upper.height,lower.top)
        assertTrue(lower.texts.isEmpty())
        assertEquals(engine.parent().id,upper.texts.single().first.parentClipId)
        assertEquals(1,project.tracks.count {it.id=="V2"})
    }

    @Test fun missingUpperRowIsCreatedOnceAndOldSavedTitlesGetTheSameLayout() {
        val engine=fixture();engine.addTextToClip(engine.parent().id,"Title",time(2.0)).getOrThrow()
        val project=engine.projectFlow.value
        val old=project.copy(tracks=project.tracks.filterNot {it.id=="V2"})
        val restored=TimelineEngine(old).projectFlow.value
        assertEquals(1,restored.tracks.count {it.id=="V2"})
        assertEquals(restored,restored.withTextOverlayTracks())
        assertEquals("V2",restored.timelineRows().single {it.texts.isNotEmpty()}.track.id)
        assertEquals(time(10.0),restored.duration())
    }

    @Test fun overlappingTitlesAndVideoStayInSeparateFullLanesInsideOneHeader() {
        val engine=fixture(true);val asset=engine.projectFlow.value.assets.single()
        engine.addClip("V2",asset,time(0.0),time(0.0),time(4.0)).getOrThrow()
        engine.addTextToClip(engine.parent().id,"One",time(2.0)).getOrThrow()
        engine.addTextToClip(engine.parent().id,"Two",time(3.0)).getOrThrow()
        val row=engine.projectFlow.value.timelineRows().first {it.track.id=="V2"}
        assertEquals(listOf(1,2),row.texts.map {it.second})
        assertEquals(192,row.height)
        assertTrue(row.texts.all {(it.second+1)*64<=row.height})
    }

    @Test fun upperTrackMuteLockAndDeleteApplyToItsVisibleTitles() {
        val engine=fixture();engine.addTextToClip(engine.parent().id,"Title",time(2.0)).getOrThrow()
        val text=engine.projectFlow.value.textLayersAt(time(3.0)).single()
        engine.setTrackMuted("V2").getOrThrow()
        assertTrue(engine.projectFlow.value.textLayersAt(time(3.0)).isEmpty())
        engine.setTrackMuted("V2").getOrThrow();engine.setTrackLocked("V2").getOrThrow()
        assertTrue(engine.moveClip(text.id,text.placement.trackId,time(3.0)).isFailure)
        engine.setTrackLocked("V2").getOrThrow();engine.removeTrack("V2").getOrThrow()
        assertTrue(engine.projectFlow.value.tracks.flatMap {it.clips}.none {it.id==text.id})
        assertTrue(engine.projectFlow.value.tracks.none {it.id=="V2"})
        engine.undo();assertEquals(text,engine.projectFlow.value.textLayersAt(time(3.0)).single())
    }
}
