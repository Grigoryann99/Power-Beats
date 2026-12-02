package com.powerbeats.feature.editor

internal data class StudioEditorLayout(val landscape: Boolean, val previewHeight: Float, val timelineHeight: Float)

internal fun interactivePreviewIntervalMs(thermalStatus:Int):Long = when {
    thermalStatus>=3 -> 125L
    thermalStatus>=2 -> 83L
    else -> 42L
}

/** Reserve timeline and inspector space on short phones; landscape uses a rail and two upper panes. */
internal fun studioEditorLayout(width: Int, height: Int, audio: Boolean = false): StudioEditorLayout {
    val landscape = width > height
    val usable = (height - if (landscape) 43 else 110).coerceAtLeast(100).toFloat()
    val timeline = if (landscape) (usable * if (audio) .40f else .35f).coerceIn(110f, 260f)
        else (usable * if (audio) .31f else .27f).coerceIn(110f, 260f)
    val preview = if (landscape) usable-timeline else (usable-timeline)*.50f
    return StudioEditorLayout(landscape, preview.coerceAtLeast(60f), timeline)
}
