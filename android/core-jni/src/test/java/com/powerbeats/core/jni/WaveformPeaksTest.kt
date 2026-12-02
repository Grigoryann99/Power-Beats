package com.powerbeats.core.jni

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WaveformPeaksTest {
    private fun pcm(vararg values:Int)=ByteBuffer.allocate(values.size*2).order(ByteOrder.LITTLE_ENDIAN).apply {
        values.forEach {putShort(it.toShort())}
    }.array()

    @Test fun bothChannelsAreMeasuredAndPrimingOutsideTheSourceIsExcluded() {
        val peaks=WaveformPeaks(3_000_000,3)
        peaks.addPcm16(pcm(32767,32767,0,8192,16384,0,0,-32768),1,2,-1_000_000)
        assertArrayEquals(floatArrayOf(.25f,.5f,1f),peaks.snapshot(),0f)
        assertTrue(peaks.hasSamples)
        assertEquals(3_000_000L,peaks.nextUs)
        peaks.addPcm16(pcm(32767,32767),1,2,3_000_000)
        assertArrayEquals(floatArrayOf(.25f,.5f,1f),peaks.snapshot(),0f)
    }

    @Test fun resumingKeepsExistingPeaksAndPublishedSnapshotsStayImmutable() {
        val peaks=WaveformPeaks(4_000_000,4)
        peaks.addPcm16(pcm(8192,16384),1,1,0)
        val first=peaks.snapshot();val resume=peaks.nextUs
        peaks.addPcm16(pcm(-32768,0),1,1,resume)
        assertArrayEquals(floatArrayOf(.25f,.5f,1f,0f),peaks.snapshot(),0f)
        assertArrayEquals(floatArrayOf(.25f,.5f,0f,0f),first,0f)
        val silence=WaveformPeaks(1_000_000,1)
        silence.addPcm16(pcm(0),1,1,0)
        assertTrue(silence.hasSamples)
        assertEquals(0f,silence.snapshot().single(),0f)
    }

    @Test fun trimsReversalAndZoomUseTheSameSourceEnvelopeAndKeepTransients() {
        val source=floatArrayOf(.25f,.5f,1f,0f)
        assertArrayEquals(floatArrayOf(.5f,1f),source.waveformWindow(4_000_000,1_000_000,3_000_000,false,2),0f)
        assertArrayEquals(floatArrayOf(1f,.5f),source.waveformWindow(4_000_000,1_000_000,3_000_000,true,2),0f)
        assertArrayEquals(floatArrayOf(.5f,1f),source.waveformWindow(4_000_000,0,4_000_000,false,2),0f)
        assertEquals(1f,source.waveformWindow(4_000_000,0,4_000_000,false,1).single(),0f)
        assertArrayEquals(floatArrayOf(0f,0f),source.waveformWindow(4_000_000,1_000_000,1_000_000,false,2),0f)
    }
}
