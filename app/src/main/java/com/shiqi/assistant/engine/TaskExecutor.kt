package com.shiqi.assistant.engine

import android.graphics.Bitmap
import android.util.Log
import com.shiqi.assistant.model.MatchedItem
import com.shiqi.assistant.model.OCRResult
import com.shiqi.assistant.model.Task
import com.shiqi.assistant.service.ClickAccessibilityService
import com.shiqi.assistant.util.AppLog
import com.shiqi.assistant.util.ConfigManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean

class TaskExecutor(
    private val screenCapturer: ScreenCapturer,
    private val ocrEngine: OCREngine,
    private val mathSolver: MathSolver,
    private val config: ConfigManager
) {
    private val running = AtomicBoolean(false)
    private val taskCounters = mutableMapOf<String, Int>()
    private var loopJob: kotlinx.coroutines.Job? = null

    var onLog: ((String) -> Unit)? = null
    var onStatusChanged: ((Boolean) -> Unit)? = null

    fun isRunning(): Boolean = running.get()

    suspend fun runLoop(scope: kotlinx.coroutines.CoroutineScope) {
        if (!running.compareAndSet(false, true)) return
        onStatusChanged?.invoke(true)
        log("=== 任务循环启动 ===")

        try {
            while (running.get() && scope.isActive) {
                try {
                    processOnce()
                } catch (e: Exception) {
                    log("执行异常: ${e.message}")
                }
                delay(config.interval)
            }
        } finally {
            running.set(false)
            onStatusChanged?.invoke(false)
            log("=== 任务循环停止 ===")
        }
    }

    fun stop() {
        running.set(false)
    }

    private suspend fun processOnce() {
        val image = screenCapturer.capture()
        if (image == null) {
            log("截图失败")
            return
        }

        val screenWidth = screenCapturer.getScreenWidth()
        val screenHeight = screenCapturer.getScreenHeight()
        val region = config.ocrRegion

        val cropImage: Bitmap
        val regionOffset: IntArray?

        if (region != null) {
            val safeX = region[0].coerceIn(0, screenWidth - 1)
            val safeY = region[1].coerceIn(0, screenHeight - 1)
            val safeW = region[2].coerceAtMost(screenWidth - safeX).coerceAtLeast(1)
            val safeH = region[3].coerceAtMost(screenHeight - safeY).coerceAtLeast(1)
            cropImage = Bitmap.createBitmap(image, safeX, safeY, safeW, safeH)
            regionOffset = intArrayOf(safeX, safeY)
        } else {
            cropImage = image
            regionOffset = null
        }

        val ocrResults = ocrEngine.recognize(cropImage, regionOffset)

        if (ocrResults.isEmpty()) {
            log("OCR 未识别到文字")
            if (region != null && cropImage !== image) cropImage.recycle()
            image.recycle()
            return
        }

        log("OCR 识别到 ${ocrResults.size} 个文字")
        ocrResults.take(5).forEach { log("  - [${it.confidence.format(2)}] ${it.text} (${it.centerX},${it.centerY})") }

        val matchedItems = mutableListOf<MatchedItem>()

        // Match normal tasks
        matchNormalTasks(ocrResults, matchedItems)

        // Check timeout offset
        checkTimeoutOffset(ocrResults, matchedItems, screenWidth, screenHeight)

        // Check math tasks
        if (config.mathEnabled) {
            checkMath(ocrResults, matchedItems)
        }

        if (matchedItems.isEmpty()) {
            if (region != null && cropImage !== image) cropImage.recycle()
            image.recycle()
            return
        }

        // Execute highest priority items
        val minPriority = matchedItems.minOf { it.priority }
        val highestItems = matchedItems.filter { it.priority == minPriority }
        log("执行 ${highestItems.size} 个最高优先级(P$minPriority)任务")

        for (item in highestItems) {
            executeTaskItem(item)
        }

        if (region != null && cropImage !== image) cropImage.recycle()
        image.recycle()
    }

    private fun matchNormalTasks(ocrResults: List<OCRResult>, matchedItems: MutableList<MatchedItem>) {
        val tasks = config.getEnabledTasks()
        for (task in tasks) {
            for (ocr in ocrResults) {
                if (task.text in ocr.text || ocr.text in task.text) {
                    matchedItems.add(
                        MatchedItem(
                            type = "task",
                            task = task,
                            ocrResult = ocr,
                            priority = task.priority,
                            clickX = ocr.centerX + task.normalOffsetX,
                            clickY = ocr.centerY + task.normalOffsetY
                        )
                    )
                    log("匹配任务: '${task.text}' ← '${ocr.text}' P${task.priority}")
                    break
                }
            }
        }
    }

    private fun checkTimeoutOffset(
        ocrResults: List<OCRResult>,
        matchedItems: MutableList<MatchedItem>,
        screenWidth: Int,
        screenHeight: Int
    ) {
        val tasks = config.getEnabledTasks().filter { it.timeoutCount > 0 }
        val region = config.ocrRegion

        for (task in tasks) {
            val failCount = taskCounters.getOrDefault(task.text, 0)
            if (failCount < task.timeoutCount) continue

            val triggerCycle = task.timeoutCount + 1
            if ((failCount - task.timeoutCount) % triggerCycle != 0) continue

            val centerX = if (region != null) region[0] + region[2] / 2 else screenWidth / 2
            val centerY = if (region != null) region[1] + region[3] / 2 else screenHeight / 2

            matchedItems.add(
                MatchedItem(
                    type = "timeout_offset",
                    task = task,
                    priority = task.priority,
                    clickX = centerX + task.failOffsetX,
                    clickY = centerY + task.failOffsetY
                )
            )
            log("超时偏移触发: '${task.text}' failCount=$failCount offset=(${task.failOffsetX},${task.failOffsetY})")
        }
    }

    private fun checkMath(ocrResults: List<OCRResult>, matchedItems: MutableList<MatchedItem>) {
        val result = mathSolver.solve(ocrResults)
        when (result.status) {
            "success" -> {
                val answerResult = result.answerResult ?: return
                val offsetX = config.mathOffsetX
                val offsetY = config.mathOffsetY
                matchedItems.add(
                    MatchedItem(
                        type = "math",
                        priority = 0,
                        ocrResult = answerResult,
                        clickX = answerResult.centerX + offsetX,
                        clickY = answerResult.centerY + offsetY
                    )
                )
                log("四则运算: ${result.answer} → (${answerResult.centerX}+${offsetX},${answerResult.centerY}+${offsetY})")
            }
            "answer_not_found" -> {
                val refresh = result.refreshResult ?: return
                matchedItems.add(
                    MatchedItem(
                        type = "refresh",
                        priority = 0,
                        ocrResult = refresh,
                        clickX = refresh.centerX,
                        clickY = refresh.centerY
                    )
                )
                log("四则运算: 答案未找到, 点击刷新")
            }
            "keyword_detected" -> {
                val refresh = result.refreshResult ?: return
                matchedItems.add(
                    MatchedItem(
                        type = "refresh",
                        priority = 0,
                        ocrResult = refresh,
                        clickX = refresh.centerX,
                        clickY = refresh.centerY
                    )
                )
                log("四则运算: 检测到关键词, 点击刷新")
            }
        }
    }

    private suspend fun executeTaskItem(item: MatchedItem) {
        val clickService = ClickAccessibilityService.instance
        if (clickService == null) {
            log("无障碍服务未启动")
            return
        }

        log("点击: (${item.clickX}, ${item.clickY}) type=${item.type}")
        clickService.clickAt(item.clickX, item.clickY)
        delay(config.clickDelay)

        // Fail detection for 'task' type
        if (item.type == "task" && item.task != null) {
            val failTexts = item.task.getFailTextList()
            if (failTexts.isNotEmpty()) {
                delay(500)
                verifyFail(failTexts, item.task.text)
            }
        }

        // Fail detection for 'timeout_offset' type
        if (item.type == "timeout_offset" && item.task != null) {
            val failTexts = item.task.getFailTextList()
            if (failTexts.isNotEmpty()) {
                delay(500)
                verifyTimeoutOffsetResult(failTexts, item.task.text)
            }
        }
    }

    private suspend fun verifyFail(failTexts: List<String>, taskText: String) {
        val image = screenCapturer.capture() ?: return
        val region = config.ocrRegion
        val regionOffset: IntArray?

        val cropImage: Bitmap
        if (region != null) {
            val safeX = region[0].coerceIn(0, screenCapturer.getScreenWidth() - 1)
            val safeY = region[1].coerceIn(0, screenCapturer.getScreenHeight() - 1)
            val safeW = region[2].coerceAtMost(screenCapturer.getScreenWidth() - safeX).coerceAtLeast(1)
            val safeH = region[3].coerceAtMost(screenCapturer.getScreenHeight() - safeY).coerceAtLeast(1)
            cropImage = Bitmap.createBitmap(image, safeX, safeY, safeW, safeH)
            regionOffset = intArrayOf(safeX, safeY)
        } else {
            cropImage = image
            regionOffset = null
        }

        val ocrResults = ocrEngine.recognize(cropImage, regionOffset)
        val failed = checkFailTexts(ocrResults, failTexts)

        if (failed) {
            val count = (taskCounters[taskText] ?: 0) + 1
            taskCounters[taskText] = count
            log("失败检测: '$taskText' failCount=$count")
        } else {
            taskCounters[taskText] = 0
            log("成功: '$taskText' failCount=0")
        }

        if (region != null && cropImage !== image) cropImage.recycle()
        image.recycle()
    }

    private suspend fun verifyTimeoutOffsetResult(failTexts: List<String>, taskText: String) {
        val image = screenCapturer.capture() ?: return
        val region = config.ocrRegion
        val regionOffset: IntArray?

        val cropImage: Bitmap
        if (region != null) {
            val safeX = region[0].coerceIn(0, screenCapturer.getScreenWidth() - 1)
            val safeY = region[1].coerceIn(0, screenCapturer.getScreenHeight() - 1)
            val safeW = region[2].coerceAtMost(screenCapturer.getScreenWidth() - safeX).coerceAtLeast(1)
            val safeH = region[3].coerceAtMost(screenCapturer.getScreenHeight() - safeY).coerceAtLeast(1)
            cropImage = Bitmap.createBitmap(image, safeX, safeY, safeW, safeH)
            regionOffset = intArrayOf(safeX, safeY)
        } else {
            cropImage = image
            regionOffset = null
        }

        val ocrResults = ocrEngine.recognize(cropImage, regionOffset)
        val failed = checkFailTexts(ocrResults, failTexts)

        if (!failed) {
            taskCounters[taskText] = 0
            log("超时偏移成功: '$taskText' failCount=0")
        }

        if (region != null && cropImage !== image) cropImage.recycle()
        image.recycle()
    }

    private fun checkFailTexts(ocrResults: List<OCRResult>, failTexts: List<String>): Boolean {
        for (ocr in ocrResults) {
            for (failText in failTexts) {
                if (failText in ocr.text || ocr.text in failText) {
                    return true
                }
            }
        }
        return false
    }

    private fun log(msg: String) {
        Log.d("TaskExecutor", msg)
        AppLog.d("TaskExecutor", msg)
        onLog?.invoke(msg)
    }

    private fun Float.format(digits: Int) = "%.${digits}f".format(this)
}
