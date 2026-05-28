package com.shiqi.assistant.model

data class MatchedItem(
    val type: String,          // "task", "math", "math_retry", "refresh", "timeout_offset"
    val task: Task? = null,
    val ocrResult: OCRResult? = null,
    val priority: Int,
    val clickX: Int = 0,
    val clickY: Int = 0
)

data class MathSolveResult(
    val status: String,        // "success", "answer_not_found", "keyword_detected", "none"
    val answer: Double = 0.0,
    val answerResult: OCRResult? = null,
    val refreshResult: OCRResult? = null
)
