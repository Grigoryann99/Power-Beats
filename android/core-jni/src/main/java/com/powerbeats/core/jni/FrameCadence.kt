package com.powerbeats.core.jni

/** Constant output cadence; repeats or drops source frames without changing playback speed. */
class FrameCadence(private val fps: Int, sourceFps: Double, private val durationUs: Long) {
    private val sourcePeriodUs = (1_000_000.0 / sourceFps).toLong().coerceAtLeast(1)
    private var anchor: Long? = null
    private var frameIndex = 0L
    init { require(fps in 1..60 && sourceFps > 0 && durationUs > 0) }
    fun timestampsForInput(timeUs: Long): List<Long> {
        val origin = anchor ?: timeUs.also { anchor = it }
        val end = minOf(origin + durationUs, timeUs + sourcePeriodUs)
        val result = mutableListOf<Long>()
        while (origin + frameIndex * 1_000_000L / fps < end) {
            result += origin + frameIndex * 1_000_000L / fps
            frameIndex++
        }
        return result
    }
    fun reset() { anchor = null; frameIndex = 0 }
}
