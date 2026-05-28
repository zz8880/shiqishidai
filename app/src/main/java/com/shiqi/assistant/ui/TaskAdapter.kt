package com.shiqi.assistant.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.shiqi.assistant.R
import com.shiqi.assistant.model.Task

class TaskAdapter(
    private var tasks: MutableList<Task>,
    private val onToggle: (Int, Boolean) -> Unit,
    private val onEdit: (Int) -> Unit,
    private val onDelete: (Int) -> Unit
) : RecyclerView.Adapter<TaskAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val cbEnabled: CheckBox = view.findViewById(R.id.cb_enabled)
        val tvTaskText: TextView = view.findViewById(R.id.tv_task_text)
        val tvTaskInfo: TextView = view.findViewById(R.id.tv_task_info)
        val btnEdit: ImageButton = view.findViewById(R.id.btn_edit)
        val btnDelete: ImageButton = view.findViewById(R.id.btn_delete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_task, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val task = tasks[position]
        holder.cbEnabled.setOnCheckedChangeListener(null)
        holder.cbEnabled.isChecked = task.enabled
        holder.tvTaskText.text = task.text
        holder.tvTaskInfo.text = buildString {
            append("P${task.priority}")
            append(" | 超时:${task.timeoutCount}")
            append(" | 偏移:(${task.normalOffsetX},${task.normalOffsetY})")
            if (task.failTexts.isNotEmpty()) {
                append(" | 失败:'${task.failTexts}'")
            }
        }

        holder.cbEnabled.setOnCheckedChangeListener { _, isChecked ->
            onToggle(holder.adapterPosition, isChecked)
        }

        holder.btnEdit.setOnClickListener { onEdit(holder.adapterPosition) }
        holder.btnDelete.setOnClickListener { onDelete(holder.adapterPosition) }
    }

    override fun getItemCount(): Int = tasks.size

    fun updateTasks(newTasks: MutableList<Task>) {
        android.util.Log.d("TaskAdapter", "updateTasks: 收到${newTasks.size}个任务")
        tasks = newTasks
        notifyDataSetChanged()
    }

    override fun getItemId(position: Int): Long = position.toLong()
    override fun setHasStableIds(hasStableIds: Boolean) {
        super.setHasStableIds(true)
    }
}
