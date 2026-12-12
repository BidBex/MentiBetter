package com.answerai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.answerai.AnswerApp
import com.answerai.MainActivity
import com.answerai.R
import com.answerai.capture.ScreenCaptureManager
import com.answerai.ocr.MlKitOcrEngine
import com.answerai.ocr.QuestionExtractor
import com.answerai.overlay.OverlayManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service (type mediaProjection) that owns the screen capture session, the overlay
 * window and the analysis pipeline. It is never restarted by the system: MediaProjection consent
 * cannot be reused after the process dies, so the user must start the assistant again.
 */
class AssistantService : Service() {

    private val handler = CoroutineExceptionHandler { _, t ->
        Log.e(TAG, "Unhandled error in assistant", t)
        runtime.update { it.copy(phase = Phase.ERROR, message = "Something went wrong. Tap refresh to retry.") }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + handler)

    private val container get() = (application as AnswerApp).container
    private val runtime get() = container.runtime

    private var capture: ScreenCaptureManager? = null
    private var overlay: OverlayManager? = null
    private var pipeline: AssistantPipeline? = null
    private var ocr: MlKitOcrEngine? = null
    private var loop: Job? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startAssistant(intent)
            ACTION_REFRESH -> pipeline?.let { scope.launch { it.refresh() } }
            ACTION_STOP -> stopAssistant()
            else -> if (!started) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAssistant(intent: Intent) {
        if (started) return

        // A foreground service must call startForeground() promptly after startForegroundService().
        try {
            startForeground(
                NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Could not enter foreground", e)
            failAndStop("Android did not allow the assistant to start. Try again.")
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            failAndStop("Allow \"Display over other apps\" first.")
            return
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        if (data == null) {
            failAndStop("Screen capture permission is missing.")
            return
        }

        val captureManager = ScreenCaptureManager(this)
        if (!captureManager.start(resultCode, data)) {
            failAndStop("Screen capture could not be started.")
            return
        }
        captureManager.onProjectionStopped = {
            scope.launch {
                runtime.update { it.copy(phase = Phase.ERROR, capture = StageStatus.ERROR, message = "Screen capture was stopped.") }
                stopAssistant()
            }
        }
        capture = captureManager

        val overlayManager = OverlayManager(
            context = this,
            runtime = runtime,
            settings = container.settings,
            onRefresh = { pipeline?.let { p -> scope.launch { p.refresh() } } },
            onClose = { stopAssistant() },
            onTypeAnswer = { typeCurrentAnswer() },
        )
        overlay = overlayManager

        val ocrEngine = MlKitOcrEngine()
        ocr = ocrEngine
        val p = AssistantPipeline(
            capture = captureManager,
            ocr = ocrEngine,
            extractor = QuestionExtractor(),
            engine = container.engine,
            cache = container.cache,
            settings = container.settings,
            runtime = runtime,
            overlay = overlayManager,
        )
        pipeline = p

        try {
            overlayManager.show()
        } catch (e: Exception) {
            Log.e(TAG, "Overlay could not be shown", e)
            failAndStop("The floating window could not be shown.")
            return
        }

        started = true
        runtime.update {
            AssistantState(running = true, phase = Phase.IDLE, capture = StageStatus.OK)
        }
        loop = scope.launch { p.runAutoDetection() }
        // Analyze right away so the user sees an answer without tapping anything.
        scope.launch { p.refresh() }
    }

    /** Type the current answer into the focused field of the app below, without submitting. */
    private fun typeCurrentAnswer() {
        val text = runtime.state.value.result?.answer?.typeableText
        if (text == null) {
            runtime.update { it.copy(typing = TypingStatus.NOTHING_TO_TYPE) }
            return
        }
        if (!TypingAccessibilityService.isConnected) {
            runtime.update { it.copy(typing = TypingStatus.SERVICE_OFF) }
            // Send the user to the accessibility settings so they can enable it.
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return
        }
        runtime.update { it.copy(typing = TypingStatus.TYPING) }
        // Hide the overlay briefly so it is not the focused window, then type into the app below.
        overlay?.setHiddenForCapture(true)
        scope.launch {
            kotlinx.coroutines.delay(TYPE_FOCUS_DELAY_MS)
            val ok = TypingAccessibilityService.type(text)
            overlay?.setHiddenForCapture(false)
            runtime.update { it.copy(typing = if (ok) TypingStatus.DONE else TypingStatus.NO_FIELD) }
        }
    }

    private fun failAndStop(message: String) {
        runtime.update { AssistantState(running = false, phase = Phase.ERROR, message = message) }
        shutdown()
        stopSelf()
    }

    private fun stopAssistant() {
        val finalState = runtime.state.value
        shutdown()
        // Keep a capture error visible on the home screen; otherwise return to the stopped state.
        if (finalState.phase == Phase.ERROR) {
            runtime.update { AssistantState(running = false, phase = Phase.ERROR, message = finalState.message) }
        } else {
            runtime.reset()
        }
        stopSelf()
    }

    private fun shutdown() {
        started = false
        loop?.cancel()
        loop = null
        overlay?.destroy()
        overlay = null
        capture?.onProjectionStopped = null
        capture?.stop()
        capture = null
        ocr?.close()
        ocr = null
        pipeline = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        capture?.onConfigurationChanged()
        overlay?.onConfigurationChanged()
    }

    override fun onDestroy() {
        if (started) shutdown()
        if (runtime.state.value.running) runtime.reset()
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW,
            ).apply { description = getString(R.string.notification_channel_description) },
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(code: Int, action: String) = PendingIntent.getService(
            this, code, Intent(this, AssistantService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notification_action_refresh), action(1, ACTION_REFRESH))
            .addAction(0, getString(R.string.notification_action_stop), action(2, ACTION_STOP))
            .build()
    }

    companion object {
        private const val TAG = "AssistantService"
        private const val CHANNEL_ID = "assistant_status"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.answerai.action.START"
        const val ACTION_STOP = "com.answerai.action.STOP"
        const val ACTION_REFRESH = "com.answerai.action.REFRESH"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val TYPE_FOCUS_DELAY_MS = 150L

        /** Call from a foreground Activity after the user accepted the MediaProjection consent dialog. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, AssistantService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, AssistantService::class.java).setAction(ACTION_STOP))
        }
    }
}
