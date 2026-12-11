package com.answerai.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.answerai.data.Box
import com.answerai.service.AssistantRuntime
import com.answerai.service.OverlayHost
import com.answerai.settings.AppSettings
import com.answerai.settings.SettingsRepository
import com.answerai.utils.ScreenMetrics
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Owns the floating window: a draggable Compose UI that is either a small bubble or an
 * expanded panel. The window wraps its content and is not focusable, so touches outside it
 * always reach the app underneath.
 */
class OverlayManager(
    private val context: Context,
    private val runtime: AssistantRuntime,
    private val settings: SettingsRepository,
    private val onRefresh: () -> Unit,
    private val onFill: () -> Unit,
    private val onClose: () -> Unit,
) : OverlayHost {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val expanded = MutableStateFlow(true)
    private val owner = OverlayLifecycleOwner()

    private var root: DragLayout? = null
    private var params: WindowManager.LayoutParams? = null

    val isShown: Boolean get() = root != null

    fun show() {
        if (root != null) return
        val density = context.resources.displayMetrics.density
        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * density).toInt()
            y = (96 * density).toInt()
        }

        val layout = DragLayout(context) { dx, dy -> moveBy(dx, dy) }
        owner.start()
        layout.setViewTreeLifecycleOwner(owner)
        layout.setViewTreeViewModelStoreOwner(owner)
        layout.setViewTreeSavedStateRegistryOwner(owner)

        val compose = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                val state = runtime.state.collectAsStateCompat()
                val prefs = settings.settings.collectAsStateCompat(AppSettings())
                val isExpanded = expanded.collectAsStateCompat()
                OverlayRoot(
                    state = state.value,
                    settings = prefs.value,
                    expanded = isExpanded.value,
                    actions = OverlayActions(
                        onExpand = { expanded.value = true },
                        onMinimize = { expanded.value = false },
                        onRefresh = onRefresh,
                        onFill = onFill,
                        onClose = onClose,
                    ),
                )
            }
        }
        layout.addView(compose, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // Keep the window on screen whenever its size changes (expand / minimize / rotation).
        layout.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clampToScreen() }

        windowManager.addView(layout, layoutParams)
        root = layout
        params = layoutParams
    }

    fun destroy() {
        root?.let { runCatching { windowManager.removeViewImmediate(it) } }
        root = null
        params = null
        owner.stop()
    }

    /** Call after orientation / display size changes. */
    fun onConfigurationChanged() {
        root?.post { clampToScreen() }
    }

    override fun setHiddenForCapture(hidden: Boolean) {
        val view = root ?: return
        val p = params ?: return
        // Window-level alpha is applied by the compositor, so the very next frame is overlay-free.
        p.alpha = if (hidden) 0f else 1f
        p.flags = if (hidden) p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        else p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        runCatching { windowManager.updateViewLayout(view, p) }
    }

    override fun boundsOnScreen(): Box? {
        val view = root ?: return null
        if (view.width == 0 || view.height == 0) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return Box(location[0], location[1], location[0] + view.width, location[1] + view.height)
    }

    private fun moveBy(dx: Int, dy: Int) {
        val p = params ?: return
        p.x += dx
        p.y += dy
        clampToScreen()
    }

    private fun clampToScreen() {
        val view = root ?: return
        val p = params ?: return
        val screen = ScreenMetrics.get(context)
        val maxX = (screen.width - view.width).coerceAtLeast(0)
        val maxY = (screen.height - view.height).coerceAtLeast(0)
        p.x = p.x.coerceIn(0, maxX)
        p.y = p.y.coerceIn(0, maxY)
        runCatching { windowManager.updateViewLayout(view, p) }
    }
}
