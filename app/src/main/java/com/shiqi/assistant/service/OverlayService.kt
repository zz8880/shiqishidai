package com.shiqi.assistant.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import com.shiqi.assistant.App
import com.shiqi.assistant.MainActivity
import com.shiqi.assistant.R
import com.shiqi.assistant.engine.MathSolver
import com.shiqi.assistant.engine.OCREngine
import com.shiqi.assistant.engine.ScreenCapturer
import com.shiqi.assistant.engine.TaskExecutor
import com.shiqi.assistant.ui.SettingsActivity
import com.shiqi.assistant.util.AppLog
import com.shiqi.assistant.util.ConfigManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OverlayService : LifecycleService() {

    companion object {
        var isRunning = false
            private set
        var instance: OverlayService? = null
            private set

        const val ACTION_START = "com.shiqi.assistant.START"
        const val ACTION_STOP = "com.shiqi.assistant.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var windowManager: WindowManager
    private lateinit var config: ConfigManager
    private lateinit var ocrEngine: OCREngine
    private lateinit var mathSolver: MathSolver
    private lateinit var screenCapturer: ScreenCapturer
    private lateinit var taskExecutor: TaskExecutor

    private var floatView: View? = null
    private var logOverlay: View? = null
    private var logTextView: TextView? = null
    private var isTaskRunning = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        isRunning = true
        AppLog.d("OverlayService", "onCreate")
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        config = ConfigManager(this)
        ocrEngine = OCREngine()
        mathSolver = MathSolver()
        screenCapturer = ScreenCapturer()
        taskExecutor = TaskExecutor(screenCapturer, ocrEngine, mathSolver, config)
        taskExecutor.onLog = { msg -> showLog(msg) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                AppLog.d("OverlayService", "ACTION_START")
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultData != null) {
                    startForegroundWithNotification()
                    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val projection = projectionManager.getMediaProjection(resultCode, resultData)
                    if (projection != null) {
                        AppLog.d("OverlayService", "MediaProjection 获取成功")
                        screenCapturer.init(projection, windowManager)
                        showFloatingButton()
                    } else {
                        AppLog.e("OverlayService", "MediaProjection 获取失败")
                    }
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun startForegroundWithNotification() {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, App.CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_stopped))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
        startForeground(App.NOTIFICATION_ID, notification)
    }

    // ==================== 悬浮按钮 ====================

    @SuppressLint("ClickableViewAccessibility")
    private fun showFloatingButton() {
        floatView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
            floatView = null
        }
        AppLog.d("OverlayService", "showFloatingButton 创建悬浮按钮")

        val buttonSize = (48 * resources.displayMetrics.density).toInt()
        val params = WindowManager.LayoutParams(
            buttonSize,
            buttonSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 200
        }

        floatView = Button(this).apply {
            text = "助"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(getColor(R.color.float_button_normal))
            isClickable = true
            isFocusable = false
        }

        val floatButton = floatView!!
        var touchStartTime = 0L
        var touchStartX = 0f
        var touchStartY = 0f
        floatButton.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartTime = System.currentTimeMillis()
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val duration = System.currentTimeMillis() - touchStartTime
                    val dx = Math.abs(event.rawX - touchStartX)
                    val dy = Math.abs(event.rawY - touchStartY)
                    if (duration < 500 && dx < 30 && dy < 30) {
                        showControlMenu()
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(floatButton, params)
    }

    // ==================== 控制菜单 ====================

    private fun showControlMenu() {
        val options = mutableListOf<String>()
        options.add(if (isTaskRunning) "停止任务" else "启动任务")
        options.add("OCR测试")
        options.add("任务调试")
        options.add("设置")
        options.add("退出助手")

        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog)
        builder.setTitle("石器助手")
        builder.setItems(options.toTypedArray()) { _, which ->
            when (which) {
                0 -> { if (isTaskRunning) stopTask() else startTask() }
                1 -> runOcrTest()
                2 -> showTaskDebugMenu()
                3 -> {
                    val intent = Intent(this, SettingsActivity::class.java)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                }
                4 -> { if (isTaskRunning) stopTask(); stopSelf() }
            }
        }
        val dialog = builder.create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    // ==================== 任务调试菜单 ====================

    private fun showTaskDebugMenu() {
        val tasks = config.tasks
        if (tasks.isEmpty()) {
            showLog("没有配置任何任务，请在设置中添加")
            return
        }

        val taskNames = tasks.mapIndexed { i, t ->
            "${i + 1}. ${t.text} (P${t.priority})"
        }.toTypedArray()

        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog)
        builder.setTitle("选择任务调试")
        builder.setItems(taskNames) { _, which ->
            showTaskActions(which)
        }
        builder.setNegativeButton("取消", null)
        val dialog = builder.create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun showTaskActions(taskIndex: Int) {
        val task = config.tasks.getOrNull(taskIndex) ?: return
        val options = arrayOf("模拟点击（正常偏移）", "模拟偏移（失败偏移）", "取消")

        val builder = android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog)
        builder.setTitle("任务: ${task.text}")
        builder.setItems(options) { _, which ->
            when (which) {
                0 -> simulateTaskClick(task, useFailOffset = false)
                1 -> simulateTaskClick(task, useFailOffset = true)
            }
        }
        val dialog = builder.create()
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
    }

    private fun simulateTaskClick(task: com.shiqi.assistant.model.Task, useFailOffset: Boolean) {
        val label = if (useFailOffset) "偏移" else "点击"
        showLog("=== 模拟${label}: ${task.text} ===")

        serviceScope.launch {
            showLog("正在截图...")
            val bitmap = withContext(Dispatchers.IO) { screenCapturer.capture() }
            if (bitmap == null) { showLog("截图失败"); return@launch }
            showLog("截图: ${bitmap.width}x${bitmap.height}")

            val region = config.ocrRegion
            val cropBitmap = if (region != null) {
                val sx = region[0].coerceIn(0, bitmap.width - 1)
                val sy = region[1].coerceIn(0, bitmap.height - 1)
                val sw = region[2].coerceAtMost(bitmap.width - sx).coerceAtLeast(1)
                val sh = region[3].coerceAtMost(bitmap.height - sy).coerceAtLeast(1)
                showLog("裁剪: ($sx,$sy) ${sw}x${sh}")
                android.graphics.Bitmap.createBitmap(bitmap, sx, sy, sw, sh)
            } else bitmap

            val regionOffset = region?.let { intArrayOf(it[0], it[1]) }
            showLog("OCR识别中...")
            val results = withContext(Dispatchers.IO) { ocrEngine.recognize(cropBitmap, regionOffset) }
            showLog("识别到${results.size}个文字")

            // 查找匹配
            val matched = results.find { task.text in it.text || it.text in task.text }
            if (matched == null) {
                showLog("未匹配到'${task.text}'")
                results.take(5).forEach { showLog("  [${it.confidence.format(2)}] ${it.text}") }
                if (cropBitmap !== bitmap) cropBitmap.recycle()
                bitmap.recycle()
                return@launch
            }

            val offsetX = if (useFailOffset) task.failOffsetX else task.normalOffsetX
            val offsetY = if (useFailOffset) task.failOffsetY else task.normalOffsetY
            val clickX = matched.centerX + offsetX
            val clickY = matched.centerY + offsetY

            showLog("匹配: '${matched.text}' (${matched.centerX},${matched.centerY})")
            showLog("偏移: +($offsetX,$offsetY)")
            showLog("目标: ($clickX,$clickY)")

            val clickService = ClickAccessibilityService.instance
            if (clickService == null) {
                showLog("无障碍服务未开启")
            } else {
                showLog("执行点击...")
                clickService.clickAt(clickX, clickY)
                showLog("点击已发送 ($clickX,$clickY)")
            }

            if (cropBitmap !== bitmap) cropBitmap.recycle()
            bitmap.recycle()
        }
    }

    // ==================== OCR 测试 ====================

    @SuppressLint("ClickableViewAccessibility")
    private fun runOcrTest() {
        AppLog.d("OCRTest", "开始OCR测试")
        showLog("=== OCR测试开始 ===")

        serviceScope.launch {
            showLog("正在截图...")
            val bitmap = withContext(Dispatchers.IO) {
                screenCapturer.capture()
            }

            if (bitmap == null) {
                showLog("截图失败！")
                AppLog.e("OCRTest", "截图失败")
                return@launch
            }

            showLog("截图成功: ${bitmap.width}x${bitmap.height}")

            val region = config.ocrRegion
            val cropBitmap = if (region != null) {
                val safeX = region[0].coerceIn(0, bitmap.width - 1)
                val safeY = region[1].coerceIn(0, bitmap.height - 1)
                val safeW = region[2].coerceAtMost(bitmap.width - safeX).coerceAtLeast(1)
                val safeH = region[3].coerceAtMost(bitmap.height - safeY).coerceAtLeast(1)
                showLog("裁剪区域: ($safeX,$safeY) ${safeW}x${safeH}")
                android.graphics.Bitmap.createBitmap(bitmap, safeX, safeY, safeW, safeH)
            } else {
                showLog("未设置区域，识别全屏")
                bitmap
            }

            val regionOffset = if (region != null) intArrayOf(region[0], region[1]) else null

            showLog("正在OCR识别...")
            val results = withContext(Dispatchers.IO) {
                ocrEngine.recognize(cropBitmap, regionOffset)
            }

            if (results.isEmpty()) {
                showLog("OCR未识别到文字")
            } else {
                showLog("识别到 ${results.size} 个文字:")
                for ((i, r) in results.take(15).withIndex()) {
                    val line = "[${r.confidence.format(2)}] ${r.text} (${r.centerX},${r.centerY})"
                    showLog("  $line")
                    AppLog.d("OCRTest", line)
                }
                if (results.size > 15) {
                    showLog("  ...还有${results.size - 15}个结果")
                }
            }
            showLog("=== OCR测试完成 ===")

            if (cropBitmap !== bitmap) cropBitmap.recycle()
            bitmap.recycle()
        }
    }

    // ==================== 悬浮日志 ====================

    @SuppressLint("ClickableViewAccessibility")
    private fun showLog(msg: String) {
        AppLog.d("OverlayLog", msg)

        // 确保日志悬浮窗存在
        if (logOverlay == null) {
            createLogOverlay()
        }

        logTextView?.let { tv ->
            val current = tv.text.toString()
            val lines = (current + "\n" + msg).lines()
            val trimmed = lines.takeLast(20).joinToString("\n")
            tv.text = trimmed
        }

        // 自动关闭日志5秒后
        serviceScope.launch {
            kotlinx.coroutines.delay(5000)
            hideLogOverlay()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createLogOverlay() {
        val density = resources.displayMetrics.density
        val width = (280 * density).toInt()
        val height = (200 * density).toInt()

        val scrollView = ScrollView(this)
        logTextView = TextView(this).apply {
            textSize = 10f
            setTextColor(Color.parseColor("#E0E0E0"))
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
        }
        scrollView.addView(logTextView)
        scrollView.setBackgroundColor(Color.parseColor("#CC000000"))

        val params = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (60 * density).toInt()
            y = (200 * density).toInt()
        }

        // 点击关闭日志
        scrollView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                hideLogOverlay()
            }
            true
        }

        logOverlay = scrollView
        windowManager.addView(scrollView, params)
    }

    private fun hideLogOverlay() {
        logOverlay?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
            logOverlay = null
            logTextView = null
        }
    }

    // ==================== 任务控制 ====================

    private var taskGeneration = 0

    fun startTask() {
        if (isTaskRunning) return
        if (!ClickAccessibilityService.isRunning()) {
            AppLog.e("OverlayService", "无障碍服务未开启")
            showLog("无障碍服务未开启，无法启动")
            return
        }
        AppLog.d("OverlayService", "启动任务")
        isTaskRunning = true
        taskGeneration++
        val gen = taskGeneration
        updateFloatButtonColor(true)
        updateNotification(getString(R.string.notification_running))

        serviceScope.launch {
            taskExecutor.runLoop(serviceScope)
            // 只有当前代数的协程才能修改状态
            if (taskGeneration == gen) {
                isTaskRunning = false
                updateFloatButtonColor(false)
                updateNotification(getString(R.string.notification_stopped))
            }
        }
    }

    fun stopTask() {
        taskExecutor.stop()
        isTaskRunning = false
        updateFloatButtonColor(false)
        updateNotification(getString(R.string.notification_stopped))
    }

    private fun updateFloatButtonColor(running: Boolean) {
        floatView?.let { view ->
            view.setBackgroundColor(
                getColor(if (running) R.color.float_button_running else R.color.float_button_stopped)
            )
        }
    }

    private fun updateNotification(text: String) {
        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, App.CHANNEL_ID)
            .setContentTitle(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.notify(App.NOTIFICATION_ID, notification)
    }

    fun getTaskExecutor(): TaskExecutor = taskExecutor

    override fun onDestroy() {
        super.onDestroy()
        taskExecutor.stop()
        serviceScope.cancel()
        screenCapturer.release()
        ocrEngine.release()
        hideLogOverlay()
        floatView?.let {
            windowManager.removeView(it)
            floatView = null
        }
        isRunning = false
        instance = null
    }

    private fun Float.format(digits: Int) = "%.${digits}f".format(this)
}
