package com.answerai.service

import android.os.SystemClock
import android.util.Log
import com.answerai.ai.AiConfig
import com.answerai.ai.AiException
import com.answerai.ai.AnswerEngine
import com.answerai.capture.CapturedFrame
import com.answerai.capture.ScreenCaptureManager
import com.answerai.data.AiAnswer
import com.answerai.data.AnswerCache
import com.answerai.data.AnswerResult
import com.answerai.data.Box
import com.answerai.data.ParsedQuestion
import com.answerai.ocr.Extraction
import com.answerai.ocr.OcrEngine
import com.answerai.ocr.OcrException
import com.answerai.ocr.QuestionExtractor
import com.answerai.settings.AppSettings
import com.answerai.settings.SettingsRepository
import com.answerai.utils.FrameHash
import com.answerai.utils.FrameHasher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** What the pipeline needs from the floating window. */
interface OverlayHost {
    /** Overlay rectangle in real screen pixels, or null when not shown. */
    fun boundsOnScreen(): Box?

    /** Hide / restore the overlay so it does not appear in (and get read from) a screenshot. */
    fun setHiddenForCapture(hidden: Boolean)
}

/**
 * Screen capture -> change detection -> OCR -> question extraction -> AI -> state update.
 *
 * Cheap checks run first: when no new frame arrived, or the frame fingerprint is unchanged,
 * nothing else runs. OCR only runs on a changed, stable screen, and the AI is only called
 * for a question that is not already cached.
 */
class AssistantPipeline(
    private val capture: ScreenCaptureManager,
    private val ocr: OcrEngine,
    private val extractor: QuestionExtractor,
    private val engine: AnswerEngine,
    private val cache: AnswerCache,
    private val settings: SettingsRepository,
    private val runtime: AssistantRuntime,
    private val overlay: OverlayHost,
) {
    private val mutex = Mutex()

    private var lastSeenHash: FrameHash? = null
    private var lastProcessedHash: FrameHash? = null
    private var pendingChange = false
    private var lastQuestion: ParsedQuestion? = null
    private var lastAnswerOk = false
    /** True once the current question has a settled answer (confident OR uncertain). */
    private var lastAnswered = false
    private var cooldownUntil = 0L

    /** Poll loop for automatic detection. Runs until cancelled. */
    suspend fun runAutoDetection() {
        while (coroutineContext.isActive) {
            try {
                val s = settings.current()
                if (s.autoDetect && !mutex.isLocked && SystemClock.elapsedRealtime() >= cooldownUntil) {
                    tick(s)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Auto-detection tick failed", e)
                fail("Something went wrong. Tap refresh to retry.")
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    /** User-initiated analysis (refresh button / notification action). */
    suspend fun refresh() {
        if (mutex.isLocked) return
        try {
            val s = settings.current()
            val start = SystemClock.elapsedRealtime()
            runtime.update { it.copy(phase = Phase.CAPTURING, capture = StageStatus.ACTIVE, message = null) }
            // Hide the overlay so content under it is readable and the overlay text is not OCR'd.
            overlay.setHiddenForCapture(true)
            val frame = try {
                capture.grab(fresh = true)
            } finally {
                overlay.setHiddenForCapture(false)
            }
            if (frame == null) {
                runtime.update { it.copy(capture = StageStatus.ERROR) }
                fail("Screen capture is not available. Restart the assistant.")
                return
            }
            // If no fresh frame arrived, the cached one may still contain the overlay: mask it.
            process(frame, s, start, manual = true, ignore = if (frame.isNew) null else overlayBoundsInFrame())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Manual refresh failed", e)
            fail("Something went wrong. Tap refresh to retry.")
        }
    }

    private suspend fun tick(s: AppSettings) {
        val frame = capture.grab(fresh = false) ?: return
        val ignore = overlayBoundsInFrame()

        if (frame.isNew) {
            val hash = withContext(Dispatchers.Default) { FrameHasher.hash(frame.bitmap, ignore) }
            val previous = lastSeenHash
            lastSeenHash = hash
            val processed = lastProcessedHash
            if (processed != null && hash.distanceTo(processed) <= FrameHasher.CHANGE_THRESHOLD) {
                pendingChange = false
                return
            }
            val stable = previous != null && hash.distanceTo(previous) <= FrameHasher.CHANGE_THRESHOLD
            if (!stable) {
                pendingChange = true
                return
            }
        } else if (!pendingChange) {
            return
        }
        pendingChange = false
        process(frame, s, SystemClock.elapsedRealtime(), manual = false, ignore = ignore)
    }

    private suspend fun process(frame: CapturedFrame, s: AppSettings, start: Long, manual: Boolean, ignore: Box?) {
        mutex.withLock {
            val bitmap = frame.bitmap
            lastProcessedHash = withContext(Dispatchers.Default) { FrameHasher.hash(bitmap, ignore) }
            lastSeenHash = lastProcessedHash

            if (ScreenCaptureManager.looksBlank(bitmap)) {
                runtime.update {
                    it.copy(
                        phase = Phase.ERROR, capture = StageStatus.ERROR,
                        message = "The screen is blank or protected from capture.",
                    )
                }
                return
            }
            runtime.update {
                it.copy(phase = Phase.READING, capture = StageStatus.OK, ocr = StageStatus.ACTIVE, message = null)
            }

            val ocrResult = try {
                ocr.recognize(bitmap)
            } catch (e: OcrException) {
                Log.w(TAG, "OCR failed", e)
                runtime.update { it.copy(ocr = StageStatus.ERROR) }
                fail("Could not read the screen text. Tap refresh to retry.")
                return
            }

            val parsed = when (val extraction = extractor.extract(ocrResult, ignore)) {
                is Extraction.Found -> extraction.question
                is Extraction.NotFound -> {
                    runtime.update {
                        it.copy(
                            phase = Phase.IDLE, ocr = StageStatus.OK, ai = StageStatus.IDLE,
                            message = if (manual) "No question found on screen." else null,
                        )
                    }
                    return
                }
            }

            runtime.update { it.copy(ocr = StageStatus.OK, detectedQuestion = parsed) }

            // Same question as before and already answered: nothing to do (also covers OCR jitter).
            // This now fires for a settled uncertain answer too, so the pipeline stops re-asking the
            // model every poll while the same (unanswerable) question stays on screen.
            val previous = lastQuestion
            if (!manual && lastAnswered && previous != null && previous.isSameAs(parsed)) {
                runtime.update { it.copy(phase = Phase.DONE) }
                return
            }

            // A manual refresh is an explicit "try again", so drop any cached answer for this
            // question and re-ask the model. The auto path still uses the cache.
            if (manual) {
                cache.invalidate(parsed)
            } else {
                val cached = cache.get(parsed)
                if (cached != null) {
                    finish(parsed, cached, SystemClock.elapsedRealtime() - start, fromCache = true)
                    return
                }
            }

            val config = AiConfig(s.apiKey, s.baseUrl, s.model, s.answerLanguage)
            if (!s.hasApiKey) {
                fail("Add your Gemini API key in Settings.")
                return
            }
            runtime.update { it.copy(phase = Phase.THINKING, ai = StageStatus.ACTIVE) }
            try {
                val answer = askWithRetry(parsed, config)
                cache.put(parsed, answer)
                finish(parsed, answer, SystemClock.elapsedRealtime() - start, fromCache = false)
            } catch (e: AiException) {
                Log.w(TAG, "AI request failed: ${e.message}")
                if (e is AiException.RateLimited) {
                    cooldownUntil = SystemClock.elapsedRealtime() + (e.retryAfterMs ?: DEFAULT_RATE_LIMIT_COOLDOWN_MS)
                }
                lastAnswerOk = false
                lastAnswered = false
                runtime.update { it.copy(ai = StageStatus.ERROR) }
                fail(e.message ?: "AI request failed.")
            }
        }
    }

    private suspend fun askWithRetry(question: ParsedQuestion, config: AiConfig): AiAnswer {
        var attempt = 0
        while (true) {
            try {
                return engine.answer(question, config)
            } catch (e: AiException) {
                if (e.isTransient && attempt < MAX_RETRIES) {
                    attempt++
                    delay(RETRY_DELAY_MS)
                } else {
                    throw e
                }
            }
        }
    }

    private fun finish(question: ParsedQuestion, answer: AiAnswer, elapsedMs: Long, fromCache: Boolean) {
        lastQuestion = question
        lastAnswerOk = !answer.isUncertain
        lastAnswered = true
        runtime.update {
            it.copy(
                phase = Phase.DONE,
                ai = StageStatus.OK,
                detectedQuestion = question,
                result = AnswerResult(question, answer, elapsedMs, fromCache),
                message = null,
            )
        }
    }

    private fun fail(message: String) {
        runtime.update { it.copy(phase = Phase.ERROR, message = message) }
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
        const val POLL_INTERVAL_MS = 600L
        const val MAX_RETRIES = 1
        const val RETRY_DELAY_MS = 400L
        const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 10_000L
    }
}
