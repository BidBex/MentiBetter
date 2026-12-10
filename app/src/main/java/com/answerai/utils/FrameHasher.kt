package com.answerai.utils

import android.graphics.Bitmap
import android.graphics.Color
import com.answerai.data.Box

/**
 * Tiny grayscale thumbnail of a frame used to detect screen changes without running OCR.
 * [masked] cells (our own overlay, the status bar) are ignored when comparing.
 */
class FrameSample(val luma: IntArray, val masked: BooleanArray) {
    fun distanceTo(other: FrameSample): Int = FrameHasher.distance(this, other)
}

object FrameHasher {
    const val GRID_W = 33
    const val GRID_H = 32

    /** Number of differing gradient bits (out of ~1000) above which two frames are different. */
    const val CHANGE_THRESHOLD = 14

    /** Luma difference needed for a gradient bit, so flat backgrounds don't flicker on noise. */
    private const val EDGE_MARGIN = 3

    fun sample(bitmap: Bitmap, ignore: Box? = null): FrameSample {
        val small = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, true)
        val pixels = IntArray(GRID_W * GRID_H)
        small.getPixels(pixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        if (small !== bitmap) small.recycle()
        val luma = IntArray(pixels.size) { i ->
            val p = pixels[i]
            (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
        }
        val masked = mask(bitmap.width, bitmap.height, ignore)
        return FrameSample(luma, masked)
    }

    /** Masks the top grid row (status bar: clock, notification icons) and every cell whose centre is in [ignore]. */
    fun mask(width: Int, height: Int, ignore: Box?): BooleanArray = BooleanArray(GRID_W * GRID_H) { i ->
        val x = i % GRID_W
        val y = i / GRID_W
        if (y == 0) return@BooleanArray true
        if (ignore == null) return@BooleanArray false
        val cx = x * width / GRID_W + width / (2 * GRID_W)
        val cy = y * height / GRID_H + height / (2 * GRID_H)
        cx in ignore.left..ignore.right && cy in ignore.top..ignore.bottom
    }

    fun distance(a: FrameSample, b: FrameSample): Int {
        var d = 0
        for (y in 0 until GRID_H) for (x in 0 until GRID_W - 1) {
            val i = y * GRID_W + x
            if (a.masked[i] || a.masked[i + 1] || b.masked[i] || b.masked[i + 1]) continue
            val bitA = a.luma[i] > a.luma[i + 1] + EDGE_MARGIN
            val bitB = b.luma[i] > b.luma[i + 1] + EDGE_MARGIN
            if (bitA != bitB) d++
        }
        return d
    }
}
