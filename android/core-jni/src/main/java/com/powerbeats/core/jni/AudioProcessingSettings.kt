package com.powerbeats.core.jni

/** Pixel edits must not invalidate the PCM cache or restart reverse/fade processing. */
fun ClipSettings.audioProcessingSettings() = ClipSettings(
    reverse=reverse,preservePitch=preservePitch,fadeInSeconds=fadeInSeconds,fadeOutSeconds=fadeOutSeconds,
    animationOffsetSeconds=animationOffsetSeconds,animation=animation.filter {it.property==AnimatedProperty.Volume}
)
