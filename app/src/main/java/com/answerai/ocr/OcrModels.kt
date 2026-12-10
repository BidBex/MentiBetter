package com.answerai.ocr

import com.answerai.data.Box

data class OcrLine(val text: String, val box: Box)

data class OcrResult(val lines: List<OcrLine>, val width: Int, val height: Int)
