package com.powerbeats.core.jni

import org.junit.Assert.*
import org.junit.Test

class TimelineViewportTest {
    @Test fun zoomKeepsTheInstantUnderTheFingerInsteadOfJumpingToThePlayhead() {
        val result = zoomTimelineViewport(32f, 4600.0, 280f, 280f, 1.75f, 3f)
        assertEquals(56f, result.scale, 0f)
        assertEquals((4600.0 + 280) / 96, (result.scrollPx + 280) / (56 * 3), 1e-9)
        assertTrue(result.scrollPx > 4600.0) // Must not clamp against the old content width.
    }

    @Test fun movingBothFingersPansWhileZoomingAndIsIndependentOfScreenDensity() {
        val one = zoomTimelineViewport(40f, 600.0, 100f, 150f, 2f, 1f)
        val three = zoomTimelineViewport(40f, 1800.0, 300f, 450f, 2f, 3f)
        assertEquals(1250.0, one.scrollPx, 1e-9)
        assertEquals(one.scrollPx * 3, three.scrollPx, 1e-9)
        assertEquals(17.5, (one.scrollPx + 150) / one.scale, 1e-9)
    }

    @Test fun boundsAllowZoomingBackImmediatelyAndNeverScrollBeforeTimelineStart() {
        val maximum = zoomTimelineViewport(280f, 1000.0, 150f, 150f, 2f, 2f)
        assertEquals(300f, maximum.scale, 0f)
        val back = zoomTimelineViewport(maximum.scale, maximum.scrollPx, 150f, 150f, .9f, 2f)
        assertEquals(270f, back.scale, 0f)
        val minimum = zoomTimelineViewport(9f, 0.0, 100f, 100f, .1f, 2f)
        assertEquals(TimelineViewportZoom(8f, 0.0), minimum)
    }

    @Test fun repeatedZoomDoesNotAccumulateIntegerScrollDriftAndRejectsInvalidSpans() {
        var result = TimelineViewportZoom(32f, 1234.125)
        repeat(100) {
            result = zoomTimelineViewport(result.scale, result.scrollPx, 120f, 120f, 1.25f, 2.625f)
            result = zoomTimelineViewport(result.scale, result.scrollPx, 120f, 120f, .8f, 2.625f)
        }
        assertEquals(32f, result.scale, .001f)
        assertEquals(1234.125, result.scrollPx, .001)
        for (factor in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY))
            assertEquals(result, zoomTimelineViewport(result.scale, result.scrollPx, 120f, 120f, factor, 2.625f))
    }
}
