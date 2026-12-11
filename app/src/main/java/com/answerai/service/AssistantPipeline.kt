package com.answerai.service

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.answerai.action.AnswerActor
import com.answerai.ai.AiConfig
import com.answerai.ai.AiException
import com.answerai.ai.AnswerEngine
import com.answerai.capture.ScreenCaptureManager
import com.answerai.data.AiAnswer
import com.answerai.data.AnswerCache
import com.answerai.data.AnswerResult
import com.answerai.data.Box
import com.answerai.data.Confidence
import com.answerai.data.ParsedQuestion
import com.answerai.ocr.Extraction
import com.answerai.ocr.OcrEngine
import com.answerai.ocr.OcrException
import com.answerai.ocr.QuestionExtractor
import com.answerai.settings.AppSettings
import com.answerai.settings.AutoAnswer
import com.answerai.settings.SettingsRepository
import com.answerai.utils.FrameHasher
import com.answerai.utils.FrameSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the pipeline needs from the floating window. */
interface OverlayHost {
    /** Overlay rectangle in real screen pixels, or null when not shown. */
    fun boundsOnScreen(): Box?

    /** Hide / restore the overlay so it is not in the screenshot and does not cover the question. */
    fun setHiddenForCapture(hidden: Boolean)
}

/**
 * Screen capture -> change detection -> OCR -> question extraction -> AI -> state update.
 *
 * All methods run on the main thread (the service scope); heavy work is moved off it with
 * withContext or suspending APIs. Only one analysis runs at a time. A manual refresh cancels
 * the running analysis (including a slow AI request) and starts over.
 *
 * Change detection works on small thumbnails with the overlay area masked, so the overlay can
 * stay visible while polling. The frame that is actually read is taken with the overlay hidden
 * for ~0.1 s, so text behind it is read too.
 */
class AssistantPipeline(
    private val scope: CoroutineScope,
    private val capture: ScreenCaptureManager,
    private val ocr: OcrEngine,
    private val extractor: QuestionExtractor,
    private val engine: AnswerEngine,
    private val cache: AnswerCache,
    private val settings: SettingsRepository,
    private val runtime: AssistantRuntime,
    private val overlay: OverlayHost,
) {
    private var loopJob: Job? = null
    private var analysisJob: Job? = null

    private var lastSample: FrameSample? = null
    private var processedSample: FrameSample? = null
    private var pendingChange = false
    private var lastQuestion: ParsedQuestion? = null
    private var lastAnswerOk = false
    private var cooldownUntil = 0L
    private var lastNetworkAt = 0L
    private var lastActedQuestion: ParsedQuestion? = null
    private var actionJob: Job? = null

    private val actor = AnswerActor(
        toScreen = ::frameToScreen,
        withOverlayHidden = { block ->
            overlay.setHiddenForCapture(true)
            try {
                delay(OVERLAY_HIDE_FOR_TAP_MS)
                block()
            } finally {
                overlay.setHiddenForCapture(false)
            }
        },
    )

    fun start() {
        loopJob?.cancel()
        loopJob = scope.launch { pollLoop() }
        scope.launch { warmUpIfIdle(force = true) }
        refresh()
    }

    fun stop() {
        loopJob?.cancel()
        analysisJob?.cancel()
        actionJob?.cancel()
        overlay.setHiddenForCapture(false)
    }

    /** Overlay fill button: fill in the current answer now. */
    fun fillNow() {
        val result = runtime.state.value.result ?: return
        scope.launch {
            val submit = settings.current().fillButtonSubmits
            act(result.question, result.answer, submit)
        }
    }

    private fun act(question: ParsedQuestion, answer: AiAnswer, submit: Boolean) {
        actionJob?.cancel()
        lastActedQuestion = question
        runtime.update { it.copy(actionBusy = true, actionMessage = null) }
        actionJob = scope.launch {
            val outcome = try {
                actor.fill(question, answer, submit).message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Auto-answer failed", e)
                "Could not fill in the answer."
            }
            runtime.update { it.copy(actionBusy = false, actionMessage = outcome) }
        }
    }

    /** Auto-answer after a fresh answer: only confident answers, once per question. */
    private fun maybeAutoAct(s: AppSettings, question: ParsedQuestion, answer: AiAnswer) {
        if (s.autoAnswer == AutoAnswer.OFF) return
        if (answer.confidence != Confidence.HIGH && answer.confidence != Confidence.MEDIUM) return
        val acted = lastActedQuestion
        if (acted != null && acted.isSameAs(question)) return
        act(question, answer, submit = s.autoAnswer == AutoAnswer.SUBMIT)
    }

    /** User-initiated analysis. Always restarts, even if an analysis is in progress. */
    fun refresh() {
        analysisJob?.cancel()
        cooldownUntil = 0L
        runtime.update { it.copy(phase = Phase.CAPTURING, capture = StageStatus.ACTIVE, message = null, actionMessage = null) }
        analysisJob = scope.launch { guarded { analyze(manual = true) } }
    }

    private suspend fun pollLoop() {
        while (scope.isActive) {
            delay(POLL_INTERVAL_MS)
            try {
                if (analysisJob?.isActive == true) continue
                val s = settings.current()
                if (!s.autoDetect || SystemClock.elapsedRealtime() < cooldownUntil) continue
                if (screenChangedAndSettled()) {
                    analysisJob = scope.launch { guarded { analyze(manual = false) } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Change detection failed", e)
            }
        }
    }

    /** True once the screen differs from the last analyzed frame and has stopped changing. */
    private suspend fun screenChangedAndSettled(): Boolean {
        val frame = capture.latest() ?: return false
        if (!frame.isNew) {
            // No new frames means the screen is static.
            if (pendingChange) {
                pendingChange = false
                return true
            }
            return false
        }
        val mask = overlayBoundsInFrame()
        val sample = withContext(Dispatchers.Default) { FrameHasher.sample(frame.bitmap, mask) }
        val previous = lastSample
        lastSample = sample
        val processed = processedSample
        if (processed != null && sample.distanceTo(processed) <= FrameHasher.CHANGE_THRESHOLD) {
            pendingChange = false
            return false
        }
        if (previous == null || sample.distanceTo(previous) > FrameHasher.CHANGE_THRESHOLD) {
            // Still changing (transition / scrolling). Open the network connection meanwhile.
            if (!pendingChange) scope.launch { warmUpIfIdle(force = false) }
            pendingChange = true
            return false
        }
        pendingChange = false
        return true
    }

    private suspend fun analyze(manual: Boolean) {
        val s = settings.current()
        val start = SystemClock.elapsedRealtime()
        runtime.update { it.copy(phase = Phase.CAPTURING, capture = StageStatus.ACTIVE, message = null) }

        val bitmap = captureWithoutOverlay()
        if (bitmap == null) {
            runtime.update { it.copy(capture = StageStatus.ERROR) }
            fail("Screen capture is not available. Restart the assistant.")
            return
        }
        val captureMs = SystemClock.elapsedRealtime() - start
        val sample = withContext(Dispatchers.Default) { FrameHasher.sample(bitmap, null) }
        processedSample = sample
        lastSample = sample
        pendingChange = false

        if (ScreenCaptureManager.looksBlank(bitmap)) {
            runtime.update {
                it.copy(phase = Phase.ERROR, capture = StageStatus.ERROR, message = "The screen is blank or protected from capture.")
            }
            return
        }
        runtime.update { it.copy(phase = Phase.READING, capture = StageStatus.OK, ocr = StageStatus.ACTIVE) }

        val ocrStart = SystemClock.elapsedRealtime()
        val ocrResult = try {
            ocr.recognize(bitmap)
        } catch (e: OcrException) {
            Log.e(TAG, "OCR failed", e)
            runtime.update { it.copy(ocr = StageStatus.ERROR) }
            fail("Could not read the screen text (${e.cause?.javaClass?.simpleName ?: e.message}). Tap refresh to retry.")
            return
        }
        val ocrMs = SystemClock.elapsedRealtime() - ocrStart

        val parsed = when (val extraction = extractor.extract(ocrResult)) {
            is Extraction.Found -> extraction.question
            is Extraction.NotFound -> {
                runtime.update {
                    it.copy(
                        phase = if (manual) Phase.ERROR else Phase.IDLE, ocr = StageStatus.OK, ai = StageStatus.IDLE,
                        message = if (manual) "No question found on screen." else null,
                    )
                }
                return
            }
        }
        runtime.update { it.copy(ocr = StageStatus.OK, detectedQuestion = parsed) }

        // Same question already answered: keep the answer (also absorbs OCR jitter).
        val previous = lastQuestion
        if (!manual && lastAnswerOk && previous != null && previous.isSameAs(parsed)) {
            runtime.update { it.copy(phase = Phase.DONE) }
            return
        }

        cache.get(parsed)?.let { cached ->
            finish(parsed, cached, start, fromCache = true, captureMs = captureMs, ocrMs = ocrMs, aiMs = 0)
            maybeAutoAct(s, parsed, cached)
            return
        }

        if (!s.hasApiKey) {
            fail("Add your Gemini API key in Settings.")
            return
        }
        runtime.update { it.copy(phase = Phase.THINKING, ai = StageStatus.ACTIVE) }
        val aiStart = SystemClock.elapsedRealtime()
        try {
            val answer = askWithRetry(parsed, AiConfig(s.apiKey, s.baseUrl, s.model, s.answerLanguage))
            lastNetworkAt = SystemClock.elapsedRealtime()
            cache.put(parsed, answer)
            finish(parsed, answer, start, fromCache = false, captureMs = captureMs, ocrMs = ocrMs,
                aiMs = SystemClock.elapsedRealtime() - aiStart)
            maybeAutoAct(s, parsed, answer)
        } catch (e: AiException) {
            Log.w(TAG, "AI request failed: ${e.message}")
            if (e is AiException.RateLimited) {
                cooldownUntil = SystemClock.elapsedRealtime() + (e.retryAfterMs ?: DEFAULT_RATE_LIMIT_COOLDOWN_MS)
            }
            lastAnswerOk = false
            runtime.update { it.copy(ai = StageStatus.ERROR) }
            fail(e.message ?: "AI request failed.")
        }
    }

    private suspend fun captureWithoutOverlay(): Bitmap? {
        overlay.setHiddenForCapture(true)
        return try {
            capture.grabAfterSettle()
        } finally {
            overlay.setHiddenForCapture(false)
        }
    }

    private suspend fun askWithRetry(question: ParsedQuestion, config: AiConfig): AiAnswer {
        try {
            return engine.answer(question, config)
        } catch (e: AiException) {
            if (!e.isTransient) throw e
            delay(RETRY_DELAY_MS)
            return engine.answer(question, config)
        }
    }

    private suspend fun warmUpIfIdle(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastNetworkAt < WARM_CONNECTION_MS) return
        val s = settings.current()
        if (!s.hasApiKey) return
        lastNetworkAt = now
        engine.warmUp(AiConfig(s.apiKey, s.baseUrl, s.model, s.answerLanguage))
    }

    private fun finish(
        question: ParsedQuestion, answer: AiAnswer, start: Long, fromCache: Boolean,
        captureMs: Long, ocrMs: Long, aiMs: Long,
    ) {
        lastQuestion = question
        lastAnswerOk = !answer.isUncertain
        val total = SystemClock.elapsedRealtime() - start
        runtime.update {
            it.copy(
                phase = Phase.DONE,
                ai = StageStatus.OK,
                detectedQuestion = question,
                result = AnswerResult(question, answer, total, fromCache, captureMs, ocrMs, aiMs),
                message = null,
            )
        }
    }

    private fun fail(message: String) {
        runtime.update { it.copy(phase = Phase.ERROR, message = message) }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Analysis failed", e)
            fail("Something went wrong. Tap refresh to retry.")
        }
    }

    /** Captured-frame pixels to real screen pixels (the capture is downscaled). */
    private fun frameToScreen(b: Box): Box {
        val cw = capture.captureWidth
        val ch = capture.captureHeight
        if (cw == 0 || ch == 0) return b
        val fx = capture.screenWidth.toFloat() / cw
        val fy = capture.screenHeight.toFloat() / ch
        return Box((b.left * fx).toInt(), (b.top * fy).toInt(), (b.right * fx).toInt(), (b.bottom * fy).toInt())
    }

    private fun overlayBoundsInFrame(): Box? {
        val b = overlay.boundsOnScreen() ?: return null
        val sw = capture.screenWidth
        val sh = capture.screenHeight
        if (sw == 0 || sh == 0) return null
        val fx = capture.captureWidth.toFloat() / sw
        val fy = capture.captureHeight.toFloat() / sh
        return Box((b.left * fx).toInt(), (b.top * fy).toInt(), (b.right * fx).toInt(), (b.bottom * fy).toInt())
    }

    private companion object {
        const val TAG = "AssistantPipeline"
        const val POLL_INTERVAL_MS = 300L
        const val RETRY_DELAY_MS = 300L
        const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 10_000L
        /** Re-open the connection if it has been idle longer than this (servers drop idle connections). */
        const val WARM_CONNECTION_MS = 45_000L
        const val OVERLAY_HIDE_FOR_TAP_MS = 30L
    }
}
