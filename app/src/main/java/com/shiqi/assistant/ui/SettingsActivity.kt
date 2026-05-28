package com.shiqi.assistant.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.shiqi.assistant.R
import com.shiqi.assistant.engine.ScreenCapturer
import com.shiqi.assistant.model.Task
import com.shiqi.assistant.service.OverlayService
import com.shiqi.assistant.util.ConfigManager
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var config: ConfigManager
    private lateinit var taskAdapter: TaskAdapter
    private lateinit var tvLog: TextView
    private lateinit var tvRegionInfo: TextView
    private lateinit var btnStartStop: Button
    private lateinit var switchMath: SwitchMaterial
    private lateinit var etInterval: EditText
    private lateinit var etMathOffsetX: EditText
    private lateinit var etMathOffsetY: EditText
    private var logBuilder = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        config = ConfigManager(this)

        btnStartStop = findViewById(R.id.btn_start_stop)
        switchMath = findViewById(R.id.switch_math)
        etInterval = findViewById(R.id.et_interval)
        etMathOffsetX = findViewById(R.id.et_math_offset_x)
        etMathOffsetY = findViewById(R.id.et_math_offset_y)
        tvRegionInfo = findViewById(R.id.tv_region_info)
        tvLog = findViewById(R.id.tv_log)

        setupTaskList()
        setupButtons()

        findViewById<Button>(R.id.btn_close).setOnClickListener {
            finish()
        }
        loadConfig()

        // Attach log listener to running executor
        OverlayService.instance?.getTaskExecutor()?.onLog = { msg ->
            runOnUiThread { appendLog(msg) }
        }
    }

    private var taskRecyclerView: RecyclerView? = null

    private fun setupTaskList() {
        taskRecyclerView = findViewById(R.id.recycler_tasks)
        val recyclerView = taskRecyclerView!!
        taskAdapter = TaskAdapter(
            tasks = config.tasks.toMutableList(),
            onToggle = { index, enabled ->
                val task = config.tasks[index]
                config.updateTask(index, task.copy(enabled = enabled))
                refreshTaskList()
            },
            onEdit = { index -> showTaskEditDialog(index) },
            onDelete = { index ->
                config.removeTask(index)
                refreshTaskList()
            }
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = taskAdapter
    }

    private fun setupButtons() {
        btnStartStop.setOnClickListener {
            val overlay = OverlayService.instance
            if (overlay != null) {
                if (overlay.getTaskExecutor().isRunning()) {
                    overlay.stopTask()
                    btnStartStop.text = "启动"
                } else {
                    overlay.startTask()
                    btnStartStop.text = "停止"
                }
            }
        }

        findViewById<Button>(R.id.btn_add_task).setOnClickListener {
            showTaskEditDialog(-1)
        }

        findViewById<Button>(R.id.btn_set_region).setOnClickListener {
            val intent = Intent(this, RegionSelectActivity::class.java)
            startActivity(intent)
        }

        findViewById<Button>(R.id.btn_clear_region).setOnClickListener {
            config.ocrRegion = null
            updateRegionInfo()
        }

        switchMath.setOnCheckedChangeListener { _, isChecked ->
            config.mathEnabled = isChecked
        }

        etInterval.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val value = etInterval.text.toString().toLongOrNull() ?: 1000L
                config.interval = value.coerceIn(200, 10000)
            }
        }

        etMathOffsetX.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                config.mathOffsetX = etMathOffsetX.text.toString().toIntOrNull() ?: 0
            }
        }

        etMathOffsetY.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                config.mathOffsetY = etMathOffsetY.text.toString().toIntOrNull() ?: 0
            }
        }
    }

    private fun loadConfig() {
        switchMath.isChecked = config.mathEnabled
        etInterval.setText(config.interval.toString())
        etMathOffsetX.setText(config.mathOffsetX.toString())
        etMathOffsetY.setText(config.mathOffsetY.toString())
        updateRegionInfo()

        // Check if task is already running
        val overlay = OverlayService.instance
        if (overlay != null && overlay.getTaskExecutor().isRunning()) {
            btnStartStop.text = "停止"
        }
    }

    private fun updateRegionInfo() {
        val region = config.ocrRegion
        tvRegionInfo.text = if (region != null) {
            "区域: (${region[0]}, ${region[1]}) ${region[2]}x${region[3]}"
        } else {
            "未设置区域（识别全屏）"
        }
    }

    private fun refreshTaskList() {
        taskAdapter.updateTasks(config.tasks.toMutableList())
        // 强制 RecyclerView 在 ScrollView 中重新测量高度
        taskRecyclerView?.post {
            taskRecyclerView?.requestLayout()
        }
    }

    private fun showTaskEditDialog(index: Int) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_task_edit, null)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setTitle(if (index == -1) "添加任务" else "编辑任务")
            .setPositiveButton("保存") { _, _ ->
                saveTaskFromDialog(dialogView, index)
            }
            .setNegativeButton("取消", null)
            .create()

        if (index >= 0) {
            val task = config.tasks[index]
            dialogView.findViewById<EditText>(R.id.et_text).setText(task.text)
            dialogView.findViewById<EditText>(R.id.et_priority).setText(task.priority.toString())
            dialogView.findViewById<EditText>(R.id.et_timeout).setText(task.timeoutCount.toString())
            dialogView.findViewById<EditText>(R.id.et_normal_x).setText(task.normalOffsetX.toString())
            dialogView.findViewById<EditText>(R.id.et_normal_y).setText(task.normalOffsetY.toString())
            dialogView.findViewById<EditText>(R.id.et_fail_x).setText(task.failOffsetX.toString())
            dialogView.findViewById<EditText>(R.id.et_fail_y).setText(task.failOffsetY.toString())
            dialogView.findViewById<EditText>(R.id.et_fail_texts).setText(task.failTexts)
        }

        dialog.show()
    }

    private fun saveTaskFromDialog(dialogView: android.view.View, index: Int) {
        val text = dialogView.findViewById<EditText>(R.id.et_text).text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, "任务文字不能为空", Toast.LENGTH_SHORT).show()
            return
        }

        val task = Task(
            text = text,
            enabled = true,
            priority = dialogView.findViewById<EditText>(R.id.et_priority).text.toString().toIntOrNull() ?: 1,
            timeoutCount = dialogView.findViewById<EditText>(R.id.et_timeout).text.toString().toIntOrNull() ?: 3,
            normalOffsetX = dialogView.findViewById<EditText>(R.id.et_normal_x).text.toString().toIntOrNull() ?: 0,
            normalOffsetY = dialogView.findViewById<EditText>(R.id.et_normal_y).text.toString().toIntOrNull() ?: 0,
            failOffsetX = dialogView.findViewById<EditText>(R.id.et_fail_x).text.toString().toIntOrNull() ?: 50,
            failOffsetY = dialogView.findViewById<EditText>(R.id.et_fail_y).text.toString().toIntOrNull() ?: 30,
            failTexts = dialogView.findViewById<EditText>(R.id.et_fail_texts).text.toString()
        )

        if (index == -1) {
            config.addTask(task)
            android.util.Log.d("SettingsActivity", "添加任务: ${task.text}, 总数: ${config.tasks.size}")
        } else {
            config.updateTask(index, task)
        }
        android.util.Log.d("SettingsActivity", "刷新列表, 任务数: ${config.tasks.size}")
        refreshTaskList()
    }

    private fun appendLog(msg: String) {
        logBuilder.insert(0, "$msg\n")
        if (logBuilder.length > 5000) {
            logBuilder = StringBuilder(logBuilder.substring(0, 5000))
        }
        tvLog.text = logBuilder.toString()
    }

    override fun onDestroy() {
        super.onDestroy()
        OverlayService.instance?.getTaskExecutor()?.onLog = null
    }
}
