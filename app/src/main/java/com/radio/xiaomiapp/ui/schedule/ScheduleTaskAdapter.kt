package com.radio.xiaomiapp.ui.schedule

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.databinding.ItemScheduleTaskBinding

/**
 * 定时任务列表适配器 —— 含 enabled Switch + edit/delete 图标。
 */
class ScheduleTaskAdapter(
    private val onToggleEnabled: (ScheduleTask) -> Unit,
    private val onEdit: (ScheduleTask) -> Unit,
    private val onDelete: (ScheduleTask) -> Unit
) : ListAdapter<ScheduleTask, ScheduleTaskAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemScheduleTaskBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(private val binding: ItemScheduleTaskBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(task: ScheduleTask) {
            binding.textName.text = task.name
            binding.textTime.text = "${task.startTime} — ${task.stopTime}"
            binding.textRepeat.text = when (task.repeatMode) {
                ScheduleTask.REPEAT_ONCE -> "一次"
                ScheduleTask.REPEAT_DAILY -> "每日"
                ScheduleTask.REPEAT_WEEKDAYS -> "工作日"
                ScheduleTask.REPEAT_WEEKENDS -> "周末"
                ScheduleTask.REPEAT_CUSTOM -> "自定义"
                else -> task.repeatMode
            }
            binding.switchEnabled.setOnCheckedChangeListener(null)
            binding.switchEnabled.isChecked = task.isEnabled
            binding.switchEnabled.setOnCheckedChangeListener { _, _ ->
                onToggleEnabled(task)
            }
            binding.iconEdit.setOnClickListener { onEdit(task) }
            binding.iconDelete.setOnClickListener { onDelete(task) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ScheduleTask>() {
            override fun areItemsTheSame(a: ScheduleTask, b: ScheduleTask) = a.id == b.id
            override fun areContentsTheSame(a: ScheduleTask, b: ScheduleTask) = a == b
        }
    }
}
