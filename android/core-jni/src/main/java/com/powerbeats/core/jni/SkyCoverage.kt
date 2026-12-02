package com.powerbeats.core.jni

import kotlin.math.*

/**
 * Top-connected daylight sky matte with an image-derived horizon, tunable horizon level offset,
 * and adaptive sensitivity threshold for clear, overcast, sunrise, or cloudy skies.
 */
fun skyCoverage(
    pixels: IntArray,
    width: Int,
    height: Int,
    horizonOffset: Float = 0f,
    threshold: Float = 0.5f
): FloatArray {
    require(width > 0 && height > 0 && pixels.size == width * height)
    fun light(c: Int) = ((c shr 16 and 255) * .299f + (c shr 8 and 255) * .587f + (c and 255) * .114f)
    val band = max(1, height / 100)
    val rows = FloatArray(height)
    val startY = max(1, height / 16)
    val endY = max(3, (height * 0.85f).roundToInt())
    for (y in startY until endY) {
        var sum = 0f
        for (x in 0 until width step 2) {
            val above = pixels[max(0, y - band) * width + x]
            val below = pixels[min(height - 1, y + band) * width + x]
            sum += max(0f, light(above) - light(below))
        }
        rows[y] = sum / max(1, width / 2)
    }
    val global = rows.indices.maxByOrNull { rows[it] } ?: (height / 2)
    val hasHorizon = rows[global] > 4f
    val shiftPx = (horizonOffset * height).roundToInt()
    val horizon = IntArray(width) { x ->
        val rawH = if (!hasHorizon) {
            (height * 0.45f).roundToInt()
        } else {
            var best = global
            var score = 0f
            val searchMin = max(height / 16, global - height / 6)
            val searchMax = min(endY, global + height / 6)
            for (y in searchMin..searchMax) {
                val drop = light(pixels[max(0, y - band) * width + x]) - light(pixels[min(height - 1, y + band) * width + x])
                val weighted = drop - abs(y - global) * .25f
                if (weighted > score) {
                    score = weighted
                    best = y
                }
            }
            best
        }
        (rawH + shiftPx).coerceIn(0, height)
    }

    val alpha = FloatArray(pixels.size)
    val topLight = (0 until width).sumOf { light(pixels[it]).toDouble() }.toFloat() / width
    val safeThresh = threshold.coerceIn(0.1f, 1.0f)
    val minLuma = 40f + (1f - safeThresh) * 75f
    val lumaFactor = 0.85f - safeThresh * 0.40f
    val minRequiredLight = min(topLight * lumaFactor, minLuma)
    val neutralRange = 35 + (safeThresh * 35).roundToInt()

    val queue = IntArray(pixels.size)
    var start = 0
    var end = 0

    fun candidate(index: Int): Boolean {
        val x = index % width
        val y = index / width
        if (y >= horizon[x]) return false

        val c = pixels[index]
        val r = c shr 16 and 255
        val g = c shr 8 and 255
        val b = c and 255
        val bright = max(r, max(g, b))
        val l = light(c)

        // Blown-out white sky / high-key overcast clouds
        if (bright > 205 && l > 185) return true

        val neutral = abs(r - g) < neutralRange && abs(g - b) < neutralRange && bright > minLuma
        val blue = b >= r * 0.95f && b >= g * 0.88f && bright > minLuma * 0.8f
        val warm = r >= g && g >= b * 0.65f && bright > (110 - safeThresh * 40)

        return (l >= minRequiredLight || bright > minLuma) && (blue || neutral || warm)
    }

    // Seed from the top rows
    val seedRows = min(max(1, height / 20), 4)
    for (y in 0 until seedRows) {
        for (x in 0 until width) {
            val idx = y * width + x
            if (candidate(idx) && alpha[idx] == 0f) {
                alpha[idx] = 1f
                queue[end++] = idx
            }
        }
    }

    while (start < end) {
        val i = queue[start++]
        val x = i % width
        val y = i / width
        fun visit(n: Int) {
            if (alpha[n] == 0f && candidate(n)) {
                alpha[n] = 1f
                queue[end++] = n
            }
        }
        if (x > 0) visit(i - 1)
        if (x + 1 < width) visit(i + 1)
        if (y > 0) visit(i - width)
        if (y + 1 < height) visit(i + width)
    }
    return alpha
}

fun softenCoverage(values: FloatArray, width: Int, height: Int, radius: Int): FloatArray {
    if (radius <= 0) return values
    val horizontal = FloatArray(values.size)
    val result = FloatArray(values.size)
    for (y in 0 until height) for (x in 0 until width) {
        var total = 0f
        var count = 0
        for (dx in -radius..radius) {
            total += values[y * width + (x + dx).coerceIn(0, width - 1)]
            count++
        }
        horizontal[y * width + x] = total / count
    }
    for (y in 0 until height) for (x in 0 until width) {
        var total = 0f
        var count = 0
        for (dy in -radius..radius) {
            total += horizontal[(y + dy).coerceIn(0, height - 1) * width + x]
            count++
        }
        result[y * width + x] = total / count
    }
    return result
}
