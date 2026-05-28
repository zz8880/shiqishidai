package com.shiqi.assistant.model

import com.google.gson.annotations.SerializedName

data class Task(
    @SerializedName("text")
    val text: String,

    @SerializedName("enabled")
    val enabled: Boolean = true,

    @SerializedName("priority")
    val priority: Int = 1,

    @SerializedName("timeout_count")
    val timeoutCount: Int = 3,

    @SerializedName("normal_offset_x")
    val normalOffsetX: Int = 0,

    @SerializedName("normal_offset_y")
    val normalOffsetY: Int = 0,

    @SerializedName("fail_offset_x")
    val failOffsetX: Int = 50,

    @SerializedName("fail_offset_y")
    val failOffsetY: Int = 30,

    @SerializedName("fail_texts")
    val failTexts: String = ""
) {
    fun getFailTextList(): List<String> {
        if (failTexts.isBlank()) return emptyList()
        return failTexts.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
    }
}
