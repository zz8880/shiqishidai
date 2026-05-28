package com.shiqi.assistant.model

data class OCRResult(
    val text: String,
    val confidence: Float,
    val boxLeft: Int,
    val boxTop: Int,
    val boxRight: Int,
    val boxBottom: Int,
    val centerX: Int,
    val centerY: Int,
    val width: Int,
    val height: Int
)
