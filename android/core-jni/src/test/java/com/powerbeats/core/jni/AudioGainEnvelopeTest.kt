package com.powerbeats.core.jni

import org.junit.Assert.*
import org.junit.Test

class AudioGainEnvelopeTest {
    @Test fun gainFadesAndAutomationUseClipLocalTimeAndSupportFourTimesGain() {
        val gain=AudioGainEnvelope(4f,10.0,2f,2f)
        assertEquals(0f,gain.gainAt(0.0),0f)
        assertEquals(2f,gain.gainAt(1.0),0f)
        assertEquals(4f,gain.gainAt(4.0),0f)
        assertEquals(2f,gain.gainAt(9.0),0f)
        assertEquals(0f,gain.gainAt(11.0),0f)
        val animated=gain.copy(fadeInSeconds=0f,fadeOutSeconds=0f,keys=listOf(
            CurveKey(0.0,0f,CurveInterpolation.Linear),CurveKey(2.0,4f)))
        assertEquals(2f,animated.gainAt(1.0),0f)
        assertEquals(4f,animated.gainAt(5.0),0f)
    }

    @Test fun splitOffsetsAndBezierOvershootArePreservedAndSafelyBounded() {
        val keys=listOf(CurveKey(0.0,1f,outValue=8f,inValue=8f),CurveKey(2.0,1f))
        val full=AudioGainEnvelope(keys=keys)
        val slice=full.copy(animationOffsetSeconds=1.0)
        assertEquals(full.gainAt(1.0),slice.gainAt(0.0),0f)
        assertEquals(4f,full.gainAt(1.0),0f)
        assertEquals(0f,full.copy(keys=listOf(CurveKey(0.0,-1f))).gainAt(1.0),0f)
    }

    @Test fun visualEffectsDoNotAlterAudioGainAndSpeedDoesNotShiftTimelineFades() {
        val clip=Clip("c","Audio","a",ClipPlacement("A1",TimeRational.ZERO,TimeRational.fromSeconds(5.0)),
            TrimRange(TimeRational.ZERO,TimeRational.fromSeconds(10.0)),speedMultiplier=2.0,volume=2f,
            settings=ClipSettings(fadeInSeconds=1f,fadeOutSeconds=1f))
        assertEquals(1f,clip.audioGainEnvelope().gainAt(.5),0f)
        assertEquals(1f,clip.audioGainEnvelope().gainAt(4.5),0f)
        assertEquals(clip.audioGainEnvelope(),clip.copy(settings=clip.settings.copy(blur=4f,positionX=.2f)).audioGainEnvelope())
    }

    @Test fun delayedDragEventsAfterClearUndoOrClipChangeDoNotIndexMissingKeys() {
        val old=listOf(CurveKey(0.0,1f),CurveKey(2.0,2f))
        val cleared=emptyList<CurveKey>()
        assertSame(cleared,cleared.movingKeyframe(1,1.0,3f,0.0,5.0))
        val undone=old.take(1)
        assertSame(undone,undone.movingKeyframe(1,1.0,3f,0.0,5.0))
        assertSame(old,old.movingKeyframe(-1,1.0,3f,0.0,5.0))
        val moved=old.movingKeyframe(0,4.0,4f,0.0,5.0)
        assertTrue(moved.first().seconds<moved.last().seconds)
        assertEquals(4f,moved.first().value,0f)
    }
}
