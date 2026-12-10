package com.answerai.utils

import android.graphics.Bitmap
import android.graphics.Color
import com.answerai.data.Box

/** Perceptual fingerprint of a frame: 32x32 horizontal-gradient bits (a dHash with a finer grid). */
class FrameHash(val bits: LongArray) {
    fun distanceTo(other: FrameHash): Int = FrameHasher.distance(this, other)
}

/**
 * Used to detect that the screen content changed without running OCR. A finer grid than the
 * classic 8x8 dHash is used because text-heavy screens differ only in small details.
 * Cells covered by [ignore] (our own overlay) are neutralised so overlay animations are not
 * mistaken for screen changes.
 */
object FrameHasher {
    const val GRID_W = 33
    const val GRID_H = 32

    /** Distance (in bits out of 1024) above which two frames are treated as different. */
    const val CHANGE_THRESHOLD = 14

    fun hash(bitmap: Bitmap, ignore: Box? = null): FrameHash {
        val small = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, true)
        val pixels = IntArray(GRID_W * GRID_H)
        small.getPixels(pixels, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        if (small !== bitmap) small.recycle()

        val luma = IntArray(GRID_W * GRID_H) { i ->
            val x = i % GRID_W
            val y = i / GRID_W
            val masked = ignore != null &&
                (x * bitmap.width / GRID_W + bitmap.width / (2 * GRID_W)) in ignore.left..ignore.right &&
                (y * bitmap.height / GRID_H + bitmap.height / (2 * GRID_H)) in ignore.top..ignore.bottom
            if (masked) 0 else {
                val p = pixels[i]
                (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
            }
        }
        return fromLuma(luma)
    }

    /** [luma] is GRID_W x GRID_H, row-major. Each bit says whether a cell is brighter than its right neighbour. */
    fun fromLuma(luma: IntArray): FrameHash {
        require(luma.size == GRID_W * GRID_H)
        val bits = LongArray((GRID_H * (GRID_W - 1)) / 64)
        var bit = 0
        for (y in 0 until GRID_H) for (x in 0 until GRID_W - 1) {
            if (luma[y * GRID_W + x] > luma[y * GRID_W + x + 1]) {
                bits[bit / 64] = bits[bit / 64] or (1L shl (bit % 64))
            }
            bit++
        }
        return FrameHash(bits)
    }

    fun distance(a: FrameHash, b: FrameHash): Int {
        var d = 0
        for (i in a.bits.indices) d += java.lang.Long.bitCount(a.bits[i] xor b.bits[i])
        return d
    }
}
