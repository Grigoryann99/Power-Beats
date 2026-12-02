package com.powerbeats.feature.timeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.Rect
import android.media.*
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.powerbeats.core.jni.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.*

private data class ClipVisual(val strip: Bitmap? = null)
private val visuals = android.util.LruCache<String,ClipVisual>(64)
private val visualReader = Semaphore(1)

@Composable
fun TimelineClipStrip(project: Project, clip: Clip, modifier: Modifier = Modifier) {
    ClipMediaVisual(project.assets.firstOrNull {it.id==clip.assetId},clip,TrackType.Video,modifier)
}

@Composable
internal fun ClipMediaVisual(asset: MediaAsset?, clip: Clip, type: TrackType, modifier: Modifier, generateWaveform:Boolean=true) {
    if(type.isGenerated)return
    if(type==TrackType.Audio){AudioWaveformVisual(asset,clip,modifier,generateWaveform);return}
    val context = LocalContext.current
    val key = "${asset?.proxyUri ?: asset?.uri}:${clip.trimRange}:${clip.settings.reverse}:$type"
    val visual by produceState<ClipVisual?>(visuals.get(key),key) {
        value=visuals.get(key)
        if(asset == null || type == TrackType.Adjustment) return@produceState
        if(value != null) return@produceState
        delay(50)
        value = visualReader.withPermit {
            runInterruptible(Dispatchers.IO) {
                visuals.get(key)?.let {return@runInterruptible it}
                val result = try {
                    ClipVisual(strip=videoStrip(context,asset,clip))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (interrupted: InterruptedException) { throw interrupted }
                catch (_: Exception) { ClipVisual() }
                if(Thread.currentThread().isInterrupted) throw InterruptedException()
                visuals.put(key,result)
                result
            }
        }
    }
    val strip = visual?.strip?.asImageBitmap()
    Canvas(modifier) {
        val tileW = (size.height * 1.35f).coerceIn(48f, 220f)
        val totalTiles = (size.width / tileW).roundToInt().coerceAtLeast(1)
        val bounds = android.graphics.Rect()
        drawContext.canvas.nativeCanvas.getClipBounds(bounds)
        val visibleLeft = if (bounds.right > bounds.left) bounds.left.toFloat() else 0f
        val visibleRight = if (bounds.right > bounds.left) bounds.right.toFloat() else size.width
        val firstTile = (visibleLeft / tileW).toInt().coerceIn(0, totalTiles - 1)
        val lastTile = (visibleRight / tileW).toInt().coerceIn(firstTile, (firstTile + 30).coerceAtMost(totalTiles - 1))
        val dividerColor = Color(0xFF0D0F15)

        if (strip != null) {
            val tileCount = 16
            for (k in firstTile..lastTile) {
                val fraction = k.toDouble() / maxOf(1, totalTiles - 1)
                val frameIdx = (fraction * (tileCount - 1)).roundToInt().coerceIn(0, tileCount - 1)
                val srcX = frameIdx * 128
                val dstX = (k * tileW).roundToInt()
                val dstW = ((k + 1) * tileW).roundToInt() - dstX
                drawImage(
                    strip,
                    srcOffset = IntOffset(srcX, 0),
                    srcSize = IntSize(128, 96),
                    dstOffset = IntOffset(dstX, 0),
                    dstSize = IntSize(dstW.coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
                    alpha = 1f
                )
                drawLine(dividerColor, Offset((k + 1) * tileW, 0f), Offset((k + 1) * tileW, size.height), strokeWidth = 2.dp.toPx())
            }
        } else {
            for (k in firstTile..lastTile) {
                drawLine(dividerColor, Offset((k + 1) * tileW, 0f), Offset((k + 1) * tileW, size.height), strokeWidth = 2.dp.toPx())
            }
        }
    }
}

private fun videoStrip(context:Context,asset:MediaAsset,clip:Clip):Bitmap {
    val retriever=MediaMetadataRetriever()
    try {
        val proxyCandidate = asset.proxyUri?.let { Uri.parse(it) } ?: run {
            val key = asset.displayName.ifBlank { asset.id }
            val candidate = java.io.File(context.cacheDir, "powerbeats-cache/proxies/$key.mp4")
            if (candidate.exists() && candidate.length() > 0) Uri.fromFile(candidate) else null
        }
        val sourceUri = proxyCandidate ?: Uri.parse(asset.uri)
        if (sourceUri.scheme == "file") {
            retriever.setDataSource(sourceUri.path)
        } else {
            val pfd = try { context.contentResolver.openFileDescriptor(sourceUri, "r") } catch (_: Exception) { null }
            if (pfd != null) {
                pfd.use { retriever.setDataSource(it.fileDescriptor) }
            } else {
                retriever.setDataSource(context, sourceUri)
            }
        }

        val tileCount = 16
        val tileW = 128
        val tileH = 96
        val stripW = tileCount * tileW
        val strip = Bitmap.createBitmap(stripW, tileH, Bitmap.Config.ARGB_8888)
        val canvas = BitmapCanvas(strip)
        val dividerPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.argb(220, 16, 18, 26)
            strokeWidth = 2f
        }
        var lastValidFrame: Bitmap? = null

        val startUs = clip.trimRange.sourceIn.toMicros().coerceAtLeast(0L)
        val durUs = clip.trimRange.duration().toMicros().coerceAtLeast(1L)
        val endUs = (startUs + durUs).coerceAtLeast(startUs + 1L)

        for (i in 0 until tileCount) {
            check(!Thread.currentThread().isInterrupted)
            val fraction = if (clip.settings.reverse) 1.0 - (i.toDouble() / (tileCount - 1).coerceAtLeast(1))
                           else (i.toDouble() / (tileCount - 1).coerceAtLeast(1))
            val time = (startUs + (durUs * fraction).toLong()).coerceIn(startUs, endUs - 1000L).coerceAtLeast(0L)

            val frame = try {
                retriever.getScaledFrameAtTime(time, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, tileW, tileH)
            } catch (_: Exception) { null }

            val currentFrame = frame ?: lastValidFrame
            if (currentFrame != null) {
                val cropW = minOf(currentFrame.width, (currentFrame.height * (tileW.toFloat() / tileH)).roundToInt())
                val cropH = minOf(currentFrame.height, (currentFrame.width / (tileW.toFloat() / tileH)).roundToInt())
                val left = (currentFrame.width - cropW) / 2
                val top = (currentFrame.height - cropH) / 2
                canvas.drawBitmap(
                    currentFrame,
                    Rect(left, top, left + cropW, top + cropH),
                    Rect(i * tileW, 0, (i + 1) * tileW, tileH),
                    null
                )
                if (frame != null && frame != lastValidFrame) {
                    lastValidFrame?.recycle()
                    lastValidFrame = frame
                }
            }
            if (i > 0) {
                canvas.drawLine(i * tileW.toFloat(), 0f, i * tileW.toFloat(), tileH.toFloat(), dividerPaint)
            }
        }
        lastValidFrame?.recycle()
        return strip
    } finally {
        try { retriever.release() } catch (_: Exception) {}
    }
}
