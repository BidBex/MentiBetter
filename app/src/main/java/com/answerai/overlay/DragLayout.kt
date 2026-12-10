package com.answerai.overlay

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * Root of the overlay window. Taps go to the Compose content (buttons); once a finger moves past
 * the touch slop the gesture is taken over and reported as window drag deltas in raw screen pixels.
 * Raw coordinates are used because the window itself moves under the finger.
 */
class DragLayout(context: Context, private val onDrag: (dx: Int, dy: Int) -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX; downY = ev.rawY
                lastX = downX; lastY = downY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging && hypot(ev.rawX - downX, ev.rawY - downY) > slop) {
                dragging = true
                lastX = ev.rawX; lastY = ev.rawY
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging) {
                val dx = (ev.rawX - lastX).toInt()
                val dy = (ev.rawY - lastY).toInt()
                if (dx != 0 || dy != 0) {
                    lastX += dx; lastY += dy
                    onDrag(dx, dy)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return true
    }
}
