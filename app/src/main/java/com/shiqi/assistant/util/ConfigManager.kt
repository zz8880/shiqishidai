package com.shiqi.assistant.util

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.shiqi.assistant.model.Task

class ConfigManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("shiqi_config", Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        private const val KEY_TASKS = "tasks"
        private const val KEY_MATH_ENABLED = "math_enabled"
        private const val KEY_OCR_REGION = "ocr_region"
        private const val KEY_INTERVAL = "interval"
        private const val KEY_CLICK_DELAY = "click_delay"
        private const val KEY_MATH_OFFSET_X = "math_offset_x"
        private const val KEY_MATH_OFFSET_Y = "math_offset_y"
    }

    var tasks: List<Task>
        get() {
            val json = prefs.getString(KEY_TASKS, null) ?: return emptyList()
            val type = object : TypeToken<List<Task>>() {}.type
            return gson.fromJson(json, type)
        }
        set(value) {
            prefs.edit().putString(KEY_TASKS, gson.toJson(value)).apply()
        }

    var mathEnabled: Boolean
        get() = prefs.getBoolean(KEY_MATH_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MATH_ENABLED, value).apply()

    var ocrRegion: IntArray?
        get() {
            val json = prefs.getString(KEY_OCR_REGION, null) ?: return null
            val type = object : TypeToken<IntArray>() {}.type
            return gson.fromJson(json, type)
        }
        set(value) {
            prefs.edit().putString(KEY_OCR_REGION, if (value != null) gson.toJson(value) else null)
                .apply()
        }

    var interval: Long
        get() = prefs.getLong(KEY_INTERVAL, 1000)
        set(value) = prefs.edit().putLong(KEY_INTERVAL, value).apply()

    var clickDelay: Long
        get() = prefs.getLong(KEY_CLICK_DELAY, 50)
        set(value) = prefs.edit().putLong(KEY_CLICK_DELAY, value).apply()

    var mathOffsetX: Int
        get() = prefs.getInt(KEY_MATH_OFFSET_X, 0)
        set(value) = prefs.edit().putInt(KEY_MATH_OFFSET_X, value).apply()

    var mathOffsetY: Int
        get() = prefs.getInt(KEY_MATH_OFFSET_Y, 0)
        set(value) = prefs.edit().putInt(KEY_MATH_OFFSET_Y, value).apply()

    fun addTask(task: Task) {
        tasks = tasks + task
    }

    fun updateTask(index: Int, task: Task) {
        val list = tasks.toMutableList()
        if (index in list.indices) {
            list[index] = task
            tasks = list
        }
    }

    fun removeTask(index: Int) {
        val list = tasks.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            tasks = list
        }
    }

    fun getEnabledTasks(): List<Task> = tasks.filter { it.enabled }
}
