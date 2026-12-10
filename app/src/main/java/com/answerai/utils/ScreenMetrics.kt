package com.answerai.utils

import android.content.Context
import android.graphics.Point
import android.os.Build
import android.view.WindowManager

data class ScreenSize(val width: Int, val height: Int, val densityDpi: Int)

object ScreenMetrics {
    fun get(context: Context): ScreenSize {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            ScreenSize(bounds.width(), bounds.height(), density)
        } else {
            @Suppress("DEPRECATION")
            val point = Point().also { wm.defaultDisplay.getRealSize(it) }
            ScreenSize(point.x, point.y, density)
        }
    }
}
