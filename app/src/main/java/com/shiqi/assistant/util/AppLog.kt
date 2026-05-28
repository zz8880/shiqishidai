package com.shiqi.assistant.util

import android.os.Environment
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {

    private const val TAG = "ShiqiAssistant"
    private val logFile = File(
        Environment.getExternalStorageDirectory(),
        "Download/shiqi_assistant.log"
    )
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.getDefault())
    private var writer: FileWriter? = null

    fun d(tag: String, msg: String) {
        Log.d("$TAG/$tag", msg)
        writeToFile("D", tag, msg)
    }

    fun e(tag: String, msg: String, throwable: Throwable? = null) {
        Log.e("$TAG/$tag", msg, throwable)
        writeToFile("E", tag, msg)
        throwable?.let { writeToFile("E", tag, it.stackTraceToString().take(500)) }
    }

    fun w(tag: String, msg: String) {
        Log.w("$TAG/$tag", msg)
        writeToFile("W", tag, msg)
    }

    private fun writeToFile(level: String, tag: String, msg: String) {
        try {
            if (writer == null) {
                logFile.parentFile?.mkdirs()
                writer = FileWriter(logFile, true)
            }
            val timestamp = dateFormat.format(Date())
            writer?.apply {
                write("$timestamp $level/$tag: $msg\n")
                flush()
            }
            // Keep file under 2MB
            if (logFile.length() > 2 * 1024 * 1024) {
                writer?.close()
                val lines = logFile.readLines()
                writer = FileWriter(logFile, false)
                lines.takeLast(5000).forEach { writer?.write("$it\n") }
                writer?.flush()
            }
        } catch (_: Exception) {
        }
    }
}
