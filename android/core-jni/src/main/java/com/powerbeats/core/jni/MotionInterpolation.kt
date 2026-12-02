package com.powerbeats.core.jni

import kotlin.math.*

/** Bidirectional block optical flow with motion-compensated warping and a hard-cut guard.
 * Flow is estimated on luminance; warping always samples the full-resolution input pixels.
 */
class MotionInterpolation(private val a: IntArray, private val b: IntArray, private val width: Int, private val height: Int) {
    private val w = minOf(128, width)
    private val h = maxOf(1, height*w/width)
    private val block = 4
    private val cols = (w+block-1)/block
    private val rows = (h+block-1)/block
    private val grayA = luminance(a)
    private val grayB = luminance(b)
    private val forward = estimate(grayA, grayB)
    private val backward = estimate(grayB, grayA)
    private val cut = forward.cost.average() > 35.0 && backward.cost.average() > 35.0
    private data class Field(val dx: FloatArray, val dy: FloatArray, val cost: FloatArray)
    data class MotionField(val columns: Int,val rows: Int,val analysisWidth: Int,val analysisHeight: Int,
        val vectors: FloatArray,val sceneCut: Boolean)
    /** GPU consumers only need the small motion field, not a full-resolution pixel-array warp. */
    fun field() = MotionField(cols,rows,w,h,FloatArray(cols*rows*4){i->
        val index=i/4
        when(i%4){0->forward.dx[index];1->forward.dy[index];2->backward.dx[index];else->backward.dy[index]}
    },cut)

    private fun luminance(pixels: IntArray) = IntArray(w*h) { i ->
        val c = pixels[(i/w*height/h)*width+(i%w*width/w)]
        ((c shr 16 and 255)*54+(c shr 8 and 255)*183+(c and 255)*19) shr 8
    }
    private fun estimate(first: IntArray, second: IntArray): Field {
        val dx = FloatArray(cols*rows); val dy = FloatArray(cols*rows); val costs = FloatArray(cols*rows)
        for (gy in 0 until rows) for (gx in 0 until cols) {
            val cx = minOf(w-1, gx*block+block/2); val cy = minOf(h-1, gy*block+block/2)
            var best = Double.MAX_VALUE; var bestX = 0; var bestY = 0; var bestRaw = 0f

            // 1. Zero-motion evaluation (sx=0, sy=0)
            var zeroError = 0; var zeroCount = 0
            for (y in -2..2 step 2) for (x in -2..2 step 2) {
                val ax = cx+x; val ay = cy+y
                if (ax in 0 until w && ay in 0 until h) {
                    zeroError += abs(first[ay*w+ax] - second[ay*w+ax]); zeroCount++
                }
            }
            val zeroRaw = zeroError.toFloat() / zeroCount.coerceAtLeast(1)
            best = zeroRaw.toDouble()
            bestRaw = zeroRaw

            // Early exit for static background blocks
            if (zeroRaw > 2.0f) {
                // 2. Coarse search (step = 2)
                for (sy in -8..8 step 2) for (sx in -8..8 step 2) {
                    if (sx == 0 && sy == 0) continue
                    if (cx+sx !in 0 until w || cy+sy !in 0 until h) continue
                    var error = 0; var count = 0
                    for (y in -2..2 step 2) for (x in -2..2 step 2) {
                        val ax = cx+x; val ay = cy+y; val bx = ax+sx; val by = ay+sy
                        if (ax in 0 until w && ay in 0 until h && bx in 0 until w && by in 0 until h) {
                            error += abs(first[ay*w+ax]-second[by*w+bx]); count++
                        }
                    }
                    val raw = error.toFloat()/count.coerceAtLeast(1)
                    val score = raw + (sx*sx+sy*sy)*0.025
                    if (score < best) { best = score; bestX = sx; bestY = sy; bestRaw = raw }
                }

                // 3. Fine refinement around coarse best (step = 1)
                val cX = bestX; val cY = bestY
                for (ry in -1..1) for (rx in -1..1) {
                    if (rx == 0 && ry == 0) continue
                    val sx = cX + rx; val sy = cY + ry
                    if (abs(sx) > 8 || abs(sy) > 8) continue
                    if (cx+sx !in 0 until w || cy+sy !in 0 until h) continue
                    var error = 0; var count = 0
                    for (y in -2..2 step 2) for (x in -2..2 step 2) {
                        val ax = cx+x; val ay = cy+y; val bx = ax+sx; val by = ay+sy
                        if (ax in 0 until w && ay in 0 until h && bx in 0 until w && by in 0 until h) {
                            error += abs(first[ay*w+ax]-second[by*w+bx]); count++
                        }
                    }
                    val raw = error.toFloat()/count.coerceAtLeast(1)
                    val score = raw + (sx*sx+sy*sy)*0.025
                    if (score < best) { best = score; bestX = sx; bestY = sy; bestRaw = raw }
                }
            }

            val index = gy*cols+gx
            dx[index] = bestX*width.toFloat()/w; dy[index] = bestY*height.toFloat()/h; costs[index] = bestRaw
        }
        return Field(dx, dy, costs)
    }
    fun frame(amount: Float): IntArray {
        val t = amount.coerceIn(0f, 1f)
        if (t <= 0f) return a.copyOf()
        if (t >= 1f) return b.copyOf()
        if (cut) return (if (t < 0.5f) a else b).copyOf()
        val result = IntArray(width*height)
        for (y in 0 until height) {
            check(!Thread.currentThread().isInterrupted) { "Frame rendering cancelled" }
            val fy = (y.toFloat()*h/height/block-0.5f).coerceIn(0f, (rows-1).toFloat())
            val y0 = fy.toInt(); val y1 = minOf(rows-1, y0+1); val ty = fy-y0
            for (x in 0 until width) {
                val fx = (x.toFloat()*w/width/block-0.5f).coerceIn(0f, (cols-1).toFloat())
                val x0 = fx.toInt(); val x1 = minOf(cols-1, x0+1); val tx = fx-x0
                val i00 = y0*cols+x0; val i10 = y0*cols+x1; val i01 = y1*cols+x0; val i11 = y1*cols+x1
                fun flow(values: FloatArray) = (values[i00]*(1-tx)+values[i10]*tx)*(1-ty)+(values[i01]*(1-tx)+values[i11]*tx)*ty
                val ax = x-flow(forward.dx)*t; val ay = y-flow(forward.dy)*t
                val bx = x-flow(backward.dx)*(1-t); val by = y-flow(backward.dy)*(1-t)
                val ca = sample(a, ax, ay); val cb = sample(b, bx, by)
                val consistent = abs(flow(forward.dx)+flow(backward.dx)) + abs(flow(forward.dy)+flow(backward.dy)) < maxOf(4f, width/24f)
                result[y*width+x] = if (!consistent) if (t < 0.5f) ca else cb else blend(ca, cb, t)
            }
        }
        return result
    }
    private fun sample(pixels: IntArray, px: Float, py: Float): Int {
        val x = px.coerceIn(0f, (width-1).toFloat()); val y = py.coerceIn(0f, (height-1).toFloat())
        val x0 = x.toInt(); val y0 = y.toInt(); val x1 = minOf(width-1, x0+1); val y1 = minOf(height-1, y0+1)
        return blend(blend(pixels[y0*width+x0], pixels[y0*width+x1], x-x0),
            blend(pixels[y1*width+x0], pixels[y1*width+x1], x-x0), y-y0)
    }
    private fun blend(a: Int, b: Int, t: Float): Int {
        val r = ((a shr 16 and 255)*(1-t)+(b shr 16 and 255)*t).roundToInt()
        val g = ((a shr 8 and 255)*(1-t)+(b shr 8 and 255)*t).roundToInt()
        val bl = ((a and 255)*(1-t)+(b and 255)*t).roundToInt()
        return (255 shl 24) or (r shl 16) or (g shl 8) or bl
    }
}
