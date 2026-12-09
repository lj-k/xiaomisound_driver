package com.radio.xiaomiapp.ui.schedule

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.ScheduleTask

/**
 * 定时任务列表 Adapter
 * version: 0.0.1
 */
class ScheduleTaskAdapter(
    private val onToggle: (ScheduleTask) -> Unit,
    private val onEdit: (ScheduleTask) -> Unit,
    private val onDelete: (ScheduleTask) -> Unit
) : ListAdapter<ScheduleTask, ScheduleTaskAdapter.TaskViewHolder>(TaskDiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_schedule_task, parent, false)
        return TaskViewHolder(view)
    }

    override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TaskViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvName: TextView = itemView.findViewById(R.id.tv_task_name)
        private val tvTimeRange: TextView = itemView.findViewById(R.id.tv_time_range)
        private val tvRepeat: TextView = itemView.findViewById(R.id.tv_repeat)
        private val tvDevice: TextView = itemView.findViewById(R.id.tv_device)
        private val switchEnabled: Switch = itemView.findViewById(R.id.switch_enabled)
        private val ivEdit: ImageView = itemView.findViewById(R.id.iv_edit)
        private val ivDelete: ImageView = itemView.findViewById(R.id.iv_delete)

        fun bind(task: ScheduleTask) {
            tvName.text = task.name
            tvTimeRange.text = "${task.startTime} - ${task.stopTime}"
            tvRepeat.text = getRepeatText(task.repeatMode)
            tvDevice.text = "音频源 #${task.sourceId} / ${if (task.speakerId != null) "音箱" else "本地"}"
            switchEnabled.isChecked = task.isEnabled

            switchEnabled.setOnCheckedChangeListener(null)
            switchEnabled.setOnCheckedChangeListener { _, _ ->
                onToggle(task)
            }

            itemView.setOnClickListener { onEdit(task) }
            ivEdit.setOnClickListener { onEdit(task) }
            ivDelete.setOnClickListener { onDelete(task) }
        }

        private fun getRepeatText(mode: String): String = when (mode) {
            ScheduleTask.REPEAT_ONCE -> "仅一次"
            ScheduleTask.REPEAT_DAILY -> "每天"
            ScheduleTask.REPEAT_WEEKDAYS -> "工作日"
            ScheduleTask.REPEAT_WEEKENDS -> "周末"
            ScheduleTask.REPEAT_CUSTOM -> "自定义"
            else -> mode
        }
    }

    companion object {
        private val TaskDiffCallback = object : DiffUtil.ItemCallback<ScheduleTask>() {
            override fun areItemsTheSame(oldItem: ScheduleTask, newItem: ScheduleTask): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: ScheduleTask, newItem: ScheduleTask): Boolean =
                oldItem == newItem
        }
    }
}
