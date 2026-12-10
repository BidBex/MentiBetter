package com.answerai.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import com.answerai.utils.ScreenMetrics
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** A captured frame. [isNew] is false when the screen has not changed since the previous grab. */
class CapturedFrame(val bitmap: Bitmap, val isNew: Boolean)

/**
 * Wraps the MediaProjection -> VirtualDisplay -> ImageReader pipeline.
 *
 * Must be started from a foreground service that is already running with the
 * `mediaProjection` foreground service type (Android 14+ requirement).
 * The virtual display is created directly at a reduced resolution so frames are cheap
 * to convert and OCR without a separate resize step.
 */
class ScreenCaptureManager(private val context: Context) {

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private var cached: Bitmap? = null
    private val frameSignal = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    var captureWidth = 0
        private set

    @Volatile
    var captureHeight = 0
        private set

    @Volatile
    var screenWidth = 0
        private set

    @Volatile
    var screenHeight = 0
        private set

    /** Called once when the system or user ends the projection (e.g. via the status bar chip). */
    var onProjectionStopped: (() -> Unit)? = null

    val isActive: Boolean get() = projection != null && display != null

    /** @return false if the projection could not be created. */
    fun start(resultCode: Int, data: Intent): Boolean {
        stop()
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = try {
            manager.getMediaProjection(resultCode, data)
        } catch (e: SecurityException) {
            null
        } ?: return false

        thread = HandlerThread("answerai-capture").also { it.start() }
        handler = Handler(thread!!.looper)

        // Required on Android 14+: register before creating the VirtualDisplay.
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                // Ignore callbacks caused by our own stop().
                if (projection == null) return
                release()
                onProjectionStopped?.invoke()
            }
        }, handler)
        projection = mp

        return try {
            createDisplay()
            true
        } catch (e: Exception) {
            stop()
            false
        }
    }

    private fun computeSize() {
        val screen = ScreenMetrics.get(context)
        screenWidth = screen.width
        screenHeight = screen.height
        val longSide = max(screen.width, screen.height)
        val scale = if (longSide > MAX_LONG_SIDE) MAX_LONG_SIDE.toFloat() / longSide else 1f
        captureWidth = (screen.width * scale).roundToInt().coerceAtLeast(1)
        captureHeight = (screen.height * scale).roundToInt().coerceAtLeast(1)
    }

    private fun createDisplay() {
        computeSize()
        val densityDpi = ScreenMetrics.get(context).densityDpi
        val newReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 3)
        newReader.setOnImageAvailableListener({ frameSignal.trySend(Unit) }, handler)
        reader = newReader
        display = projection!!.createVirtualDisplay(
            "AnswerAI-capture",
            captureWidth, captureHeight, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            newReader.surface, null, handler,
        )
    }

    /** Re-sizes the capture after an orientation / display size change. Keeps the projection alive. */
    fun onConfigurationChanged() {
        val vd = display ?: return
        val oldReader = reader ?: return
        val oldW = captureWidth
        val oldH = captureHeight
        computeSize()
        if (oldW == captureWidth && oldH == captureHeight) return
        val densityDpi = ScreenMetrics.get(context).densityDpi
        val newReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 3)
        newReader.setOnImageAvailableListener({ frameSignal.trySend(Unit) }, handler)
        vd.resize(captureWidth, captureHeight, densityDpi)
        vd.surface = newReader.surface
        reader = newReader
        oldReader.setOnImageAvailableListener(null, null)
        oldReader.close()
        cached = null
    }

    /** Newest frame for change detection. [CapturedFrame.isNew] is false when nothing changed since the last call. */
    fun latest(): CapturedFrame? {
        if (reader == null) return null
        frameSignal.tryReceive()
        readLatest()?.let { return CapturedFrame(it, true) }
        return cached?.let { CapturedFrame(it, false) }
    }

    /**
     * Frame taken after the caller hid the overlay. Waits [settleMs] so the compositor has drawn
     * the screen without the overlay, then takes the newest frame (or waits briefly for one).
     */
    suspend fun grabAfterSettle(settleMs: Long = SETTLE_MS): Bitmap? {
        if (reader == null) return null
        delay(settleMs)
        frameSignal.tryReceive()
        readLatest()?.let { return it }
        withTimeoutOrNull(FRAME_TIMEOUT_MS) { frameSignal.receive() }
        return readLatest() ?: cached
    }

    private fun readLatest(): Bitmap? {
        val image = try {
            reader?.acquireLatestImage()
        } catch (e: IllegalStateException) {
            null
        } ?: return null
        return try {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowPadding = plane.rowStride - pixelStride * image.width
            val padded = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888,
            )
            padded.copyPixelsFromBuffer(plane.buffer)
            val result = if (padded.width != image.width) {
                Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
            } else padded
            cached = result
            result
        } finally {
            image.close()
        }
    }

    private fun release() {
        runCatching { display?.release() }
        display = null
        runCatching { reader?.setOnImageAvailableListener(null, null) }
        runCatching { reader?.close() }
        reader = null
        cached = null
        thread?.quitSafely()
        thread = null
        handler = null
        projection = null
    }

    fun stop() {
        val mp = projection
        release()
        runCatching { mp?.stop() }
    }

    companion object {
        /** Long edge of the capture in pixels. Large enough for OCR of normal text, small enough to be fast. */
        const val MAX_LONG_SIDE = 1600
        const val FRAME_TIMEOUT_MS = 400L
        const val SETTLE_MS = 90L

        /** FLAG_SECURE content and DRM video are delivered as solid black. */
        fun looksBlank(bitmap: Bitmap): Boolean {
            val w = bitmap.width
            val h = bitmap.height
            if (w == 0 || h == 0) return true
            val step = 16
            var checked = 0
            var dark = 0
            var y = h / (step * 2)
            while (y < h) {
                var x = w / (step * 2)
                while (x < w) {
                    val p = bitmap.getPixel(x, y)
                    if ((p and 0x00FFFFFF) == 0) dark++
                    checked++
                    x += max(1, w / step)
                }
                y += max(1, h / step)
            }
            return checked > 0 && dark == checked
        }
    }
}
