package com.powerbeats.core.jni

data class TimelineViewportZoom(val scale: Float, val scrollPx: Double)

/** Keeps the same timeline instant under the fingers as their span and centre move. */
fun zoomTimelineViewport(
    scale: Float, scrollPx: Double, previousFocusPx: Float, focusPx: Float,
    factor: Float, density: Float
): TimelineViewportZoom {
    val unchanged = TimelineViewportZoom(scale, scrollPx)
    if (!scale.isFinite() || scale <= 0f || !scrollPx.isFinite() ||
        !previousFocusPx.isFinite() || !focusPx.isFinite() ||
        !factor.isFinite() || factor <= 0f || !density.isFinite() || density <= 0f) return unchanged
    val nextScale = (scale.toDouble() * factor).coerceIn(8.0, 300.0).toFloat()
    val anchorSeconds = (scrollPx + previousFocusPx) / (scale.toDouble() * density)
    return TimelineViewportZoom(nextScale,
        (anchorSeconds * nextScale * density - focusPx).coerceAtLeast(0.0))
}
