package com.powerbeats.feature.editor

import android.content.Context
import com.powerbeats.core.jni.*
import com.powerbeats.core.media.PersonSkySegmentation
import com.powerbeats.core.media.StudioFrameSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.*

data class SubjectMaskAnalysisResult(
    val totalFrames: Int,
    val subjectDetectedFrames: Int,
    val averageCoveragePercent: Float,
    val averageConfidencePercent: Float,
    val summary: String
)

/**
 * Pre-analyzes subject or sky segmentation across clip frames, computes detection analytics,
 * and pre-populates the shared mask cache for silky-smooth real-time playback and scrubbing.
 */
internal suspend fun analyzeSubjectMask(
    context: Context,
    project: Project,
    clip: Clip,
    target: AiMaskTarget,
    feather: Float,
    invert: Boolean,
    skyHorizonOffset: Float = 0f,
    skyThreshold: Float = 0.5f,
    progress: suspend (Float) -> Unit
): SubjectMaskAnalysisResult = withContext(Dispatchers.Default) {
    val asset = project.assets.first { it.id == clip.assetId }
    val duration = clip.duration().toSeconds()
    require(duration > 0) { "Selected clip duration must be greater than zero." }

    val sampleRate = 8.0
    val count = ceil(duration * sampleRate).toInt().coerceIn(4, 90)
    val times = (0 until count).map { duration * it / (count - 1) }

    var detectedFrames = 0
    var totalCoverage = 0.0
    var totalConfidence = 0.0

    val segmenter = PersonSkySegmentation(context)
    try {
        StudioFrameSource(context, asset.uri).use { source ->
            for ((index, t) in times.withIndex()) {
                currentCoroutineContext().ensureActive()
                val localTime = t.coerceAtMost((duration - 0.001).coerceAtLeast(0.0))
                val frameUs = clip.sourceTimeAt(localTime).toMicros()
                val frameBmp = source.frame(frameUs)
                try {
                    val frameBucket = (localTime * 30.0).roundToInt()
                    val key = "${clip.assetId}:${clip.trimRange}:${clip.settings.reverse}:$frameBucket"
                    val mask = segmenter.mask(frameBmp, target, feather, invert, key, skyHorizonOffset, skyThreshold)

                    val signature = "$key:$target:$feather:$invert:$skyHorizonOffset:$skyThreshold"
                    PersonSkySegmentation.putCache(signature, mask)

                    val pixels = IntArray(mask.width * mask.height)
                    mask.getPixels(pixels, 0, mask.width, 0, 0, mask.width, mask.height)
                    var activePixels = 0
                    var alphaSum = 0L
                    for (pixel in pixels) {
                        val alpha = (pixel ushr 24) and 0xFF
                        if (alpha > 25) activePixels++
                        alphaSum += alpha
                    }
                    val coverage = activePixels.toDouble() / pixels.size
                    val avgAlpha = alphaSum.toDouble() / (pixels.size * 255.0)

                    if (coverage > 0.02) detectedFrames++
                    totalCoverage += coverage
                    totalConfidence += avgAlpha
                } finally {
                    frameBmp.recycle()
                }
                progress((index + 1).toFloat() / times.size)
            }
        }
    } finally {
        segmenter.close()
    }

    val avgCovPct = ((totalCoverage / times.size) * 100).toFloat()
    val avgConfPct = ((totalConfidence / times.size) * 100).toFloat().coerceIn(0f, 100f)
    val targetName = when (target) {
        AiMaskTarget.Person -> "Person"
        AiMaskTarget.Subject -> "Foreground Subject"
        AiMaskTarget.Sky -> "Sky"
    }

    val summary = if (target == AiMaskTarget.Sky) {
        val actionText = if (invert) "Sky cut out" else "Sky isolated"
        "Sky analyzed across ${times.size} frames ($actionText, ${avgCovPct.roundToInt()}% sky area). Horizon matte cached for instant playback."
    } else {
        "$targetName tracked in $detectedFrames/${times.size} frames (${avgCovPct.roundToInt()}% coverage, ${avgConfPct.roundToInt()}% confidence). Matte cached for smooth playback."
    }

    SubjectMaskAnalysisResult(
        totalFrames = times.size,
        subjectDetectedFrames = detectedFrames,
        averageCoveragePercent = avgCovPct,
        averageConfidencePercent = avgConfPct,
        summary = summary
    )
}
