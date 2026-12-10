package com.answerai.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import com.answerai.data.Box
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

class OcrException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface OcrEngine {
    /** @throws OcrException if recognition fails. */
    suspend fun recognize(bitmap: Bitmap): OcrResult
    fun close()
}

/** On-device ML Kit text recognition (bundled Latin-script model). Runs off the main thread internally. */
class MlKitOcrEngine : OcrEngine {
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun recognize(bitmap: Bitmap): OcrResult = suspendCancellableCoroutine { cont ->
        val task = try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
        } catch (e: Exception) {
            cont.resumeWithException(OcrException("Text recognition could not start", e))
            return@suspendCancellableCoroutine
        }
        task.addOnSuccessListener { text ->
            val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                val rect: Rect = line.boundingBox ?: return@mapNotNull null
                val value = line.text.trim()
                if (value.isEmpty()) null else OcrLine(value, Box(rect.left, rect.top, rect.right, rect.bottom))
            }
            if (cont.isActive) cont.resume(OcrResult(lines, bitmap.width, bitmap.height))
        }.addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(OcrException("Text recognition failed", e))
        }
    }

    override fun close() {
        runCatching { recognizer.close() }
    }
}
